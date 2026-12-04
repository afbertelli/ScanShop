package com.example.data.remote

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object SignatureUtils {

    fun sha256HexLower(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hmacSha256HexUpper(secret: String, payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val raw = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
        return raw.joinToString("") { "%02X".format(it) }
    }

    /**
     * Builds the AliExpress IOP /sync signature (HMAC-SHA256 uppercase hex)
     * by sorting all request parameters alphabetically and concatenating key + value.
     */
    fun signAliExpressParams(params: Map<String, String>, appSecret: String): String {
        val sortedPayload = buildString {
            params.toSortedMap().forEach { (key, value) ->
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    append(key).append(value)
                }
            }
        }
        return hmacSha256HexUpper(appSecret, sortedPayload)
    }

    /**
     * Builds the Shopee Affiliate Open API Authorization header:
     * SHA256 Credential=<appId>, Timestamp=<epochSec>, Signature=<sha256(appId + ts + payload + secret)>
     */
    fun buildShopeeAuthHeader(
        appId: String,
        appSecret: String,
        timestampSeconds: Long,
        jsonPayload: String,
    ): String {
        val raw = "$appId$timestampSeconds$jsonPayload$appSecret"
        val signature = sha256HexLower(raw)
        return "SHA256 Credential=$appId, Timestamp=$timestampSeconds, Signature=$signature"
    }
}
