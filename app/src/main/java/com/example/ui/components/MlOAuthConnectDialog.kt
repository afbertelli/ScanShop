package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.remote.MlAuthState

@Composable
fun MlOAuthConnectDialog(
    authState: MlAuthState,
    onDismiss: () -> Unit,
    onLaunchBrowserAuth: (redirectUri: String) -> Unit,
    onSubmitManualCode: (codeOrUrl: String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var redirectUriInput by remember(authState.redirectUri) { mutableStateOf(authState.redirectUri) }
    var manualCodeInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = if (authState.isConnected) {
                    "Conta Mercado Livre conectada"
                } else {
                    "Conectar conta Mercado Livre"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (authState.isConnected) {
                    Text(
                        text = buildString {
                            append("Sua conta está conectada via OAuth 2.0 oficial (PKCE).")
                            authState.userId?.let { append(" Usuário #$it.") }
                            append(" Os tokens são renovados automaticamente para liberar buscas e preços em R$.")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "Conecte sua conta Mercado Livre (OAuth 2.0 oficial) para liberar buscas e preços em R$ direto da API, mesmo em redes bloqueadas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = redirectUriInput,
                        onValueChange = { redirectUriInput = it },
                        label = { Text("Redirect URI cadastrada no ML") },
                        supportingText = {
                            Text("Cadastre scanshop://ml-oauth no portal de desenvolvedores do ML ou informe a URL HTTPS já cadastrada lá.")
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ml_oauth_redirect_input"),
                    )

                    Button(
                        onClick = { onLaunchBrowserAuth(redirectUriInput) },
                        enabled = !authState.isExchanging,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ml_oauth_open_browser_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Abrir login do Mercado Livre")
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "Usou uma URL HTTPS no portal? Cole abaixo a URL de retorno (ou o código TG-...):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = manualCodeInput,
                        onValueChange = { manualCodeInput = it },
                        label = { Text("URL de retorno ou código TG-...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ml_oauth_manual_code_input"),
                    )

                    OutlinedButton(
                        onClick = { onSubmitManualCode(manualCodeInput) },
                        enabled = manualCodeInput.isNotBlank() && !authState.isExchanging,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ml_oauth_submit_code_button"),
                    ) {
                        if (authState.isExchanging) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Validando…")
                        } else {
                            Text("Validar código e conectar")
                        }
                    }
                }

                authState.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        },
        confirmButton = {
            if (authState.isConnected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onDisconnect,
                        modifier = Modifier.testTag("ml_oauth_disconnect_button"),
                    ) {
                        Text("Desconectar", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Fechar")
                    }
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Fechar")
                }
            }
        },
    )
}
