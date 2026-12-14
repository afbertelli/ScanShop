package com.example.ui.screens.promos

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.model.ProductOffer
import com.example.domain.model.PromoCategory
import com.example.domain.model.StoreType
import com.example.ui.components.AutoResizeSingleLineText
import com.example.ui.components.LocalResponsiveMetrics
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
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val metrics = LocalResponsiveMetrics.current
    val orderedStores = remember(uiState.storeFeeds) { uiState.orderedStores }
    val handleOfferClick = remember(context) {
        { offer: ProductOffer ->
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
        }
    }
    val handleShareOffer = remember(context) {
        { offer: ProductOffer ->
            AffiliateLinkBuilder.shareOffer(
                context = context,
                title = offer.title,
                priceBrl = offer.priceBrl,
                store = offer.store,
                affiliateUrl = offer.affiliateUrl,
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
    ) {
        // Compact Editorial Weekly Deals Hero Banner
        item(key = "promos_hero_banner") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.screenHorizontalPadding, vertical = 2.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .heightIn(min = 96.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_promo_banner_1796402468805),
                        contentDescription = stringResource(R.string.promos_title),
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color(0xEB081A3D),
                                        Color(0xC20B2E6E),
                                        Color(0x550B2E6E),
                                    ),
                                ),
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (metrics.isCompactSmall) 11.dp else 14.dp,
                                vertical = 12.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = Color(0xFF4ADE80),
                                    modifier = Modifier.size(18.dp),
                                )
                                AutoResizeSingleLineText(
                                    text = stringResource(R.string.promos_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    minFontSize = 14.sp,
                                )
                            }
                            Text(
                                text = stringResource(R.string.promos_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = if (metrics.isCompactSmall) 10.5.sp else 11.5.sp,
                                    lineHeight = if (metrics.isCompactSmall) 14.sp else 15.sp,
                                ),
                                color = Color.White.copy(alpha = 0.90f),
                            )
                        }

                        FilledTonalButton(
                            onClick = onRefreshAll,
                            enabled = !uiState.isRefreshing,
                            contentPadding = PaddingValues(
                                horizontal = if (metrics.isCompactSmall) 10.dp else 12.dp,
                                vertical = 8.dp,
                            ),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.22f),
                                contentColor = Color.White,
                                disabledContainerColor = Color.White.copy(alpha = 0.14f),
                                disabledContentColor = Color.White.copy(alpha = 0.8f),
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("promos_refresh_button"),
                        ) {
                            if (uiState.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh_promos),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            AutoResizeSingleLineText(
                                text = if (uiState.isRefreshing) "Atualizando…" else "Atualizar",
                                style = MaterialTheme.typography.labelSmall,
                                minFontSize = 9.5.sp,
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
                    .padding(horizontal = metrics.screenHorizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PromoCategory.entries.forEach { category ->
                    FilterChip(
                        selected = uiState.selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.testTag("promo_cat_${category.id}"),
                    )
                }
            }
        }

        // Store Carousels (Mercado Livre with 20+ diversified initial offers, Shopee, AliExpress)
        items(
            items = orderedStores,
            key = { it.store.id },
            contentType = { "store_carousel" },
        ) { feedState ->
            StoreCarouselSection(
                feedState = feedState,
                favoriteIds = favoriteIds,
                showMatchBadge = false,
                onOfferClick = handleOfferClick,
                onToggleFavorite = onToggleFavorite,
                onShareOffer = handleShareOffer,
                onRetry = { onRetryStore(feedState.store) },
                onLoadMore = { onLoadMoreStore(feedState.store) },
            )
        }
    }
}
