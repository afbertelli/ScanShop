package com.example.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.example.data.config.ApiCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

data class MlAuthState(
    val isConnected: Boolean = false,
    val userId: String? = null,
    val redirectUri: String = MercadoLivreAuthManager.DEFAULT_REDIRECT_URI,
    val isExchanging: Boolean = false,
    val statusMessage: String? = null,
)

/**
 * Official Mercado Livre Brasil OAuth 2.0 Authorization Code + PKCE (S256) manager.
 * Stores user tokens locally in private app preferences and refreshes them automatically.
 * Never logs credentials, authorization codes, or tokens.
 */
class MercadoLivreAuthManager(
    context: Context,
    private val httpClient: OkHttpClient,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val secureRandom = SecureRandom()

    private val _authState = MutableStateFlow(loadInitialState())
    val authState: StateFlow<MlAuthState> = _authState.asStateFlow()

    private fun loadInitialState(): MlAuthState {
        val hasToken = !prefs.getString(KEY_ACCESS_TOKEN, null).isNullOrBlank() ||
            !prefs.getString(KEY_REFRESH_TOKEN, null).isNullOrBlank()
        return MlAuthState(
            isConnected = hasToken,
            userId = prefs.getString(KEY_USER_ID, null),
            redirectUri = prefs.getString(KEY_REDIRECT_URI, null)?.takeIf { it.isNotBlank() }
                ?: DEFAULT_REDIRECT_URI,
        )
    }

    fun updateRedirectUri(uri: String) {
        val cleaned = uri.trim().ifBlank { DEFAULT_REDIRECT_URI }
        if (!isSafeRedirectUri(cleaned)) return
        prefs.edit().putString(KEY_REDIRECT_URI, cleaned).apply()
        _authState.update { it.copy(redirectUri = cleaned) }
    }

    fun consumeStatusMessage() {
        _authState.update { it.copy(statusMessage = null) }
    }

    /**
     * Generates PKCE (S256) verifier/challenge + cryptographic CSRF state and launches the
     * official Mercado Livre Brasil authorization page in the external browser.
     */
    fun launchAuthorization(context: Context, customRedirectUri: String? = null): Boolean {
        if (!ApiCredentials.hasMercadoLivreCredentials) {
            _authState.update {
                it.copy(statusMessage = "Configure ML_APP_ID e ML_CLIENT_SECRET nos Secrets.")
            }
            return false
        }

        val redirectUri = (customRedirectUri?.trim()?.takeIf { it.isNotBlank() }
            ?: _authState.value.redirectUri)
        if (!isSafeRedirectUri(redirectUri)) {
            _authState.update {
                it.copy(statusMessage = "Redirect URI inválida. Use scanshop://ml-oauth ou uma URL https://.")
            }
            return false
        }
        prefs.edit().putString(KEY_REDIRECT_URI, redirectUri).apply()

        val codeVerifier = generateRandomBase64Url(48)
        val codeChallenge = sha256Base64Url(codeVerifier)
        val state = generateRandomBase64Url(24)

        prefs.edit()
            .putString(KEY_PENDING_VERIFIER, codeVerifier)
            .putString(KEY_PENDING_STATE, state)
            .putString(KEY_PENDING_REDIRECT, redirectUri)
            .apply()

        val authUrl = AUTH_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", ApiCredentials.mercadoLivreAppId)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("code_challenge", codeChallenge)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("state", state)
            .build()
            .toString()

        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            _authState.update { it.copy(redirectUri = redirectUri, statusMessage = null) }
            true
        } catch (_: Exception) {
            _authState.update { it.copy(statusMessage = "Não foi possível abrir o navegador para login no Mercado Livre.") }
            false
        }
    }

    /**
     * Handles the deep link callback scanshop://ml-oauth?code=TG-...&state=...
     * Strictly validates the cryptographic CSRF state before exchanging the authorization code.
     */
    suspend fun handleCallbackUri(uri: Uri): Boolean {
        if (!uri.scheme.equals(CALLBACK_SCHEME, ignoreCase = true) ||
            !uri.host.equals(CALLBACK_HOST, ignoreCase = true)
        ) {
            return false
        }

        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            clearPendingAuth()
            _authState.update {
                it.copy(
                    isExchanging = false,
                    statusMessage = "Autorização no Mercado Livre cancelada ($error).",
                )
            }
            return false
        }

        val code = uri.getQueryParameter("code")?.trim().orEmpty()
        val returnedState = uri.getQueryParameter("state")?.trim().orEmpty()
        val expectedState = prefs.getString(KEY_PENDING_STATE, null).orEmpty()

        if (code.isBlank() || expectedState.isBlank() || !constantTimeEquals(returnedState, expectedState)) {
            clearPendingAuth()
            _authState.update {
                it.copy(
                    isExchanging = false,
                    statusMessage = "Validação de segurança OAuth falhou. Inicie a conexão novamente.",
                )
            }
            return false
        }

        return exchangeCodeForTokens(code)
    }

    /**
     * Fallback helper when the developer registered an HTTPS Redirect URI in Mercado Livre Developers:
     * accepts either the full redirected URL (?code=TG-...&state=...) or the raw TG-... code.
     */
    suspend fun exchangeManualCodeOrUrl(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return false

        val code = if (trimmed.contains("code=", ignoreCase = true)) {
            val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
            val urlState = parsed?.getQueryParameter("state")?.trim()
            val expectedState = prefs.getString(KEY_PENDING_STATE, null)
            if (!urlState.isNullOrBlank() && !expectedState.isNullOrBlank() &&
                !constantTimeEquals(urlState, expectedState)
            ) {
                _authState.update {
                    it.copy(statusMessage = "O parâmetro state da URL não confere. Gere um novo login.")
                }
                return false
            }
            parsed?.getQueryParameter("code")?.trim().orEmpty()
        } else {
            trimmed
        }

        if (code.length < 8) {
            _authState.update { it.copy(statusMessage = "Código de autorização inválido.") }
            return false
        }

        return exchangeCodeForTokens(code)
    }

    private suspend fun exchangeCodeForTokens(code: String): Boolean = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasMercadoLivreCredentials) return@withContext false

        _authState.update { it.copy(isExchanging = true, statusMessage = null) }

        val verifier = prefs.getString(KEY_PENDING_VERIFIER, null)
        val redirectUri = prefs.getString(KEY_PENDING_REDIRECT, null)
            ?: prefs.getString(KEY_REDIRECT_URI, null)
            ?: DEFAULT_REDIRECT_URI

        val formBuilder = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", ApiCredentials.mercadoLivreAppId)
            .add("client_secret", ApiCredentials.mercadoLivreClientSecret)
            .add("code", code)
            .add("redirect_uri", redirectUri)
        if (!verifier.isNullOrBlank()) {
            formBuilder.add("code_verifier", verifier)
        }

        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .post(formBuilder.build())
            .header("Accept", "application/json")
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = runCatching { JSONObject(body).optString("message") }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "HTTP ${response.code}"
                    clearPendingAuth()
                    _authState.update {
                        it.copy(
                            isExchanging = false,
                            statusMessage = "Não foi possível conectar ao Mercado Livre ($errMsg).",
                        )
                    }
                    return@withContext false
                }

                val json = JSONObject(body)
                val accessToken = json.optString("access_token").takeIf { it.isNotBlank() }
                    ?: return@withContext false
                val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() }
                val expiresIn = json.optLong("expires_in", 21600L).coerceAtLeast(300L)
                val userId = json.optString("user_id").takeIf { it.isNotBlank() }

                saveTokens(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                    userId = userId,
                )
                clearPendingAuth()
                _authState.update {
                    it.copy(
                        isConnected = true,
                        userId = userId,
                        isExchanging = false,
                        statusMessage = "Conta Mercado Livre conectada! Atualizando preços em R$.",
                    )
                }
                true
            }
        } catch (_: Exception) {
            _authState.update {
                it.copy(
                    isExchanging = false,
                    statusMessage = "Erro de rede ao finalizar login no Mercado Livre.",
                )
            }
            false
        }
    }

    /**
     * Returns a valid user OAuth Bearer token if connected, refreshing automatically when near expiry.
     */
    suspend fun getValidUserAccessToken(): String? = mutex.withLock {
        val token = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        val now = System.currentTimeMillis()
        if (!token.isNullOrBlank() && now < expiresAt - 120_000L) {
            return@withLock token
        }

        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)
        if (refreshToken.isNullOrBlank() || !ApiCredentials.hasMercadoLivreCredentials) {
            return@withLock token?.takeIf { it.isNotBlank() }
        }

        return@withLock withContext(Dispatchers.IO) {
            try {
                val formBody = FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("client_id", ApiCredentials.mercadoLivreAppId)
                    .add("client_secret", ApiCredentials.mercadoLivreClientSecret)
                    .add("refresh_token", refreshToken)
                    .build()
                val req = Request.Builder()
                    .url(TOKEN_ENDPOINT)
                    .post(formBody)
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 400 || resp.code == 401) {
                            clearAllTokensLocked()
                        }
                        return@withContext null
                    }
                    val body = resp.body?.string() ?: return@withContext null
                    val json = JSONObject(body)
                    val newAccess = json.optString("access_token").takeIf { it.isNotBlank() }
                        ?: return@withContext null
                    val newRefresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
                        ?: refreshToken
                    val expiresIn = json.optLong("expires_in", 21600L).coerceAtLeast(300L)
                    val userId = json.optString("user_id").takeIf { it.isNotBlank() }
                        ?: prefs.getString(KEY_USER_ID, null)
                    saveTokens(
                        accessToken = newAccess,
                        refreshToken = newRefresh,
                        expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                        userId = userId,
                    )
                    newAccess
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun disconnect() {
        clearAllTokensLocked()
        clearPendingAuth()
        _authState.update {
            it.copy(
                isConnected = false,
                userId = null,
                isExchanging = false,
                statusMessage = "Conta Mercado Livre desconectada.",
            )
        }
    }

    private fun saveTokens(
        accessToken: String,
        refreshToken: String?,
        expiresAtMs: Long,
        userId: String?,
    ) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putLong(KEY_EXPIRES_AT, expiresAtMs)
            .putString(KEY_USER_ID, userId)
            .apply()
    }

    private fun clearAllTokensLocked() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_USER_ID)
            .apply()
    }

    private fun clearPendingAuth() {
        prefs.edit()
            .remove(KEY_PENDING_VERIFIER)
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_REDIRECT)
            .apply()
    }

    private fun generateRandomBase64Url(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256Base64Url(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    private fun isSafeRedirectUri(uri: String): Boolean {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        return scheme == CALLBACK_SCHEME || scheme == "https"
    }

    companion object {
        const val CALLBACK_SCHEME = "scanshop"
        const val CALLBACK_HOST = "ml-oauth"
        const val DEFAULT_REDIRECT_URI = "$CALLBACK_SCHEME://$CALLBACK_HOST"

        private const val AUTH_ENDPOINT = "https://auth.mercadolivre.com.br/authorization"
        private const val TOKEN_ENDPOINT = "https://api.mercadolibre.com/oauth/token"

        private const val PREFS_NAME = "scanshop_ml_oauth_prefs"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at_ms"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_REDIRECT_URI = "redirect_uri"
        private const val KEY_PENDING_VERIFIER = "pending_verifier"
        private const val KEY_PENDING_STATE = "pending_state"
        private const val KEY_PENDING_REDIRECT = "pending_redirect"
    }
}
