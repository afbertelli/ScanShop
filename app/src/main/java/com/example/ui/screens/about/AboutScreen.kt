package com.example.ui.screens.about

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.config.ApiCredentials
import com.example.domain.model.StoreType
import com.example.ui.theme.LocalStoreColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    mlOAuthConnected: Boolean = false,
    onConnectMercadoLivre: (() -> Unit)? = null,
) {
    val storeColors = LocalStoreColors.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("about_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Brand Identity Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_scanshop_emblem),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(16.dp)),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.app_tagline),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = "${stringResource(R.string.about_version_label)} ${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }

                // Ownership & Developer Card
                InfoSectionCard(
                    icon = Icons.Outlined.Person,
                    title = stringResource(R.string.about_developer_label),
                    body = stringResource(R.string.about_developer_name),
                )

                // How it works
                InfoSectionCard(
                    icon = Icons.Outlined.Radar,
                    title = stringResource(R.string.about_how_it_works_title),
                    body = stringResource(R.string.about_how_it_works_body),
                )

                // Affiliate Transparency
                InfoSectionCard(
                    icon = Icons.Outlined.Handshake,
                    title = stringResource(R.string.about_transparency_title),
                    body = stringResource(R.string.about_transparency_body),
                )

                // Integrated Stores Status
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.about_stores_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        StoreApiStatusRow(
                            store = StoreType.MERCADO_LIVRE,
                            isConfigured = mlOAuthConnected || ApiCredentials.hasMercadoLivreCredentials,
                            statusText = when {
                                mlOAuthConnected -> "Conta conectada (OAuth 2.0 oficial ativo)"
                                ApiCredentials.hasMercadoLivreCredentials -> "App configurado — conecte sua conta ML para liberar preços"
                                else -> "Configure ML_APP_ID e ML_CLIENT_SECRET nos Secrets"
                            },
                            badgeBg = storeColors.badgeContainer(StoreType.MERCADO_LIVRE),
                            badgeFg = storeColors.badgeContent(StoreType.MERCADO_LIVRE),
                        )
                        if (onConnectMercadoLivre != null && ApiCredentials.hasMercadoLivreCredentials) {
                            androidx.compose.material3.FilledTonalButton(
                                onClick = onConnectMercadoLivre,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("about_connect_ml_button"),
                            ) {
                                Text(
                                    text = if (mlOAuthConnected) {
                                        "Gerenciar conexão Mercado Livre"
                                    } else {
                                        "Conectar conta Mercado Livre (OAuth 2.0)"
                                    },
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StoreApiStatusRow(
                            store = StoreType.SHOPEE,
                            isConfigured = ApiCredentials.hasShopeeCredentials,
                            statusText = if (ApiCredentials.hasShopeeCredentials) {
                                "Affiliate Open API conectada"
                            } else {
                                "Configure SHOPEE_APP_ID e SHOPEE_APP_SECRET nos Secrets"
                            },
                            badgeBg = storeColors.badgeContainer(StoreType.SHOPEE),
                            badgeFg = storeColors.badgeContent(StoreType.SHOPEE),
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StoreApiStatusRow(
                            store = StoreType.ALIEXPRESS,
                            isConfigured = ApiCredentials.hasAliExpressCredentials,
                            statusText = if (ApiCredentials.hasAliExpressCredentials) {
                                "Portals API conectada (TrackID: ${ApiCredentials.aliExpressTrackingId})"
                            } else {
                                "Configure ALIEXPRESS_APP_KEY e SECRET nos Secrets"
                            },
                            badgeBg = storeColors.badgeContainer(StoreType.ALIEXPRESS),
                            badgeFg = storeColors.badgeContent(StoreType.ALIEXPRESS),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun InfoSectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StoreApiStatusRow(
    store: StoreType,
    isConfigured: Boolean,
    statusText: String,
    badgeBg: androidx.compose.ui.graphics.Color,
    badgeFg: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = badgeBg,
        ) {
            Text(
                text = store.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (isConfigured) Icons.Outlined.CheckCircle else Icons.Outlined.Pending,
            contentDescription = null,
            tint = if (isConfigured) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
