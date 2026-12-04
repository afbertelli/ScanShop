package com.example.ui.screens.promos

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.model.ProductOffer
import com.example.domain.model.PromoCategory
import com.example.domain.model.StoreType
import com.example.ui.components.StoreCarouselSection

@Composable
fun PromosScreen(
    uiState: PromosUiState,
    favoriteIds: Set<String>,
    onSelectCategory: (PromoCategory) -> Unit,
    onRefreshAll: () -> Unit,
    onRetryStore: (StoreType) -> Unit,
    onLoadMoreStore: (StoreType) -> Unit,
    onToggleFavorite: (ProductOffer) -> Unit,
    onConnectMercadoLivre: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Editorial Weekly Deals Hero Banner
        item(key = "promos_hero_banner") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(22.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(166.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_promo_banner_1796402468805),
                        contentDescription = stringResource(R.string.promos_title),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color(0xE6081A3D),
                                        Color(0xB30B2E6E),
                                        Color(0x330B2E6E),
                                    ),
                                ),
                            ),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = Color(0xFF4ADE80),
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.promos_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = stringResource(R.string.promos_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.fillMaxWidth(0.75f),
                            )
                        }

                        FilledTonalButton(
                            onClick = onRefreshAll,
                            enabled = !uiState.isRefreshing,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.2f),
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("promos_refresh_button"),
                        ) {
                            if (uiState.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh_promos),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (uiState.isRefreshing) "Atualizando…" else "Atualizar ofertas",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }

        // Category Filter Strip
        item(key = "promos_category_chips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PromoCategory.entries.forEach { category ->
                    FilterChip(
                        selected = uiState.selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = { Text(category.label) },
                        modifier = Modifier.testTag("promo_cat_${category.id}"),
                    )
                }
            }
        }

        // Store Carousels (Mercado Livre with 20+ diversified initial offers, Shopee, AliExpress)
        items(
            items = uiState.orderedStores,
            key = { it.store.id },
        ) { feedState ->
            StoreCarouselSection(
                feedState = feedState,
                favoriteIds = favoriteIds,
                showMatchBadge = false,
                onOfferClick = { offer ->
                    val opened = AffiliateLinkBuilder.openInStore(
                        context = context,
                        store = offer.store,
                        affiliateUrl = offer.affiliateUrl,
                    )
                    if (!opened) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.open_store_error),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onToggleFavorite = onToggleFavorite,
                onShareOffer = { offer ->
                    AffiliateLinkBuilder.shareOffer(
                        context = context,
                        title = offer.title,
                        priceBrl = offer.priceBrl,
                        store = offer.store,
                        affiliateUrl = offer.affiliateUrl,
                    )
                },
                onRetry = { onRetryStore(feedState.store) },
                onLoadMore = { onLoadMoreStore(feedState.store) },
                onConnectMercadoLivre = onConnectMercadoLivre,
            )
        }
    }
}
