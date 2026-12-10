package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.ProductOffer
import com.example.domain.model.StoreError
import com.example.domain.model.StoreFeedState
import com.example.ui.theme.LocalStoreColors

@Composable
fun StoreCarouselSection(
    feedState: StoreFeedState,
    favoriteIds: Set<String>,
    showMatchBadge: Boolean,
    onOfferClick: (ProductOffer) -> Unit,
    onToggleFavorite: (ProductOffer) -> Unit,
    onShareOffer: (ProductOffer) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val storeColors = LocalStoreColors.current
    val metrics = LocalResponsiveMetrics.current
    val listState = rememberLazyListState()

    val shouldLoadMore by remember(feedState.items.size, feedState.hasNextPage, feedState.isLoadingMore) {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4 && feedState.hasNextPage && !feedState.isLoadingMore
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("store_section_${feedState.store.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Store Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.screenHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = storeColors.badgeContainer(feedState.store),
                ) {
                    Text(
                        text = feedState.store.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = storeColors.badgeContent(feedState.store),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }

                when {
                    feedState.isLoadingInitial -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = stringResource(R.string.store_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    feedState.items.isNotEmpty() -> {
                        Text(
                            text = stringResource(R.string.store_results_count, feedState.items.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Body States
        when {
            feedState.isLoadingInitial -> {
                LoadingSkeletonRow()
            }

            feedState.items.isNotEmpty() -> {
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = metrics.screenHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("store_carousel_${feedState.store.id}"),
                ) {
                    items(
                        items = feedState.items,
                        key = { it.id },
                        contentType = { "product_offer" },
                    ) { offer ->
                        ProductOfferCard(
                            offer = offer,
                            isFavorite = offer.id in favoriteIds,
                            showMatchBadge = showMatchBadge,
                            onCardClick = { onOfferClick(offer) },
                            onToggleFavorite = { onToggleFavorite(offer) },
                            onShareClick = { onShareOffer(offer) },
                        )
                    }

                    if (feedState.isLoadingMore) {
                        item(
                            key = "loading_more_${feedState.store.id}",
                            contentType = "loading_more",
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(108.dp)
                                    .height(228.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.5.dp,
                                    )
                                    Text(
                                        text = stringResource(R.string.loading_more),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            feedState.error is StoreError.MissingCredentials -> {
                StoreStatusBanner(
                    icon = Icons.Outlined.Key,
                    title = stringResource(R.string.store_missing_credentials_title),
                    body = stringResource(R.string.store_missing_credentials_body),
                    showRetry = true,
                    onRetry = onRetry,
                    testTag = "retry_btn_${feedState.store.id}",
                )
            }

            feedState.error is StoreError.Network -> {
                StoreStatusBanner(
                    icon = Icons.Outlined.CloudOff,
                    title = feedState.error.message,
                    body = stringResource(R.string.store_error_generic),
                    showRetry = true,
                    onRetry = onRetry,
                    testTag = "retry_btn_${feedState.store.id}",
                )
            }

            feedState.error is StoreError.FilteredOut -> {
                StoreStatusBanner(
                    icon = Icons.Outlined.SearchOff,
                    title = "Nenhum anúncio do produto principal nesta loja",
                    body = "O filtro inteligente ocultou ${feedState.error.filteredCount} itens (acessórios ou fora do tema). Toque em \"Filtro anti-acessórios\" acima se quiser ver tudo.",
                    showRetry = false,
                    onRetry = onRetry,
                    testTag = "retry_btn_${feedState.store.id}",
                )
            }

            else -> {
                StoreStatusBanner(
                    icon = Icons.Outlined.SearchOff,
                    title = stringResource(R.string.store_empty_results),
                    body = "Tente ajustar os termos ou ampliar a faixa de preço.",
                    showRetry = true,
                    onRetry = onRetry,
                    testTag = "retry_btn_${feedState.store.id}",
                )
            }
        }
    }
}

@Composable
private fun LoadingSkeletonRow() {
    val metrics = LocalResponsiveMetrics.current
    val transition = rememberInfiniteTransition(label = "skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton_alpha",
    )

    LazyRow(
        contentPadding = PaddingValues(horizontal = metrics.screenHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing),
        userScrollEnabled = false,
    ) {
        items(3) {
            Card(
                modifier = Modifier
                    .width(metrics.offerCardWidth)
                    .height(metrics.offerCardImageHeight + 116.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(metrics.offerCardImageHeight - 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(20.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = alpha)),
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreStatusBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    showRetry: Boolean,
    onRetry: () -> Unit,
    testTag: String,
) {
    val metrics = LocalResponsiveMetrics.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = metrics.screenHorizontalPadding),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stackActionBelow = showRetry && maxWidth < 360.dp
            if (stackActionBelow) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 48.dp)
                            .testTag(testTag),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        AutoResizeSingleLineText(
                            text = stringResource(R.string.store_retry),
                            style = MaterialTheme.typography.labelMedium,
                            minFontSize = 10.sp,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (showRetry) {
                        FilledTonalButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(testTag),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            AutoResizeSingleLineText(
                                text = stringResource(R.string.store_retry),
                                style = MaterialTheme.typography.labelMedium,
                                minFontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
