package com.example.ui.screens.coupons

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.model.CouponOffer
import com.example.domain.model.CouponStoreFeedState
import com.example.domain.model.CouponStoreFilter
import com.example.domain.model.StoreError
import com.example.domain.model.StoreType
import com.example.ui.components.AutoResizeSingleLineText
import com.example.ui.components.LocalResponsiveMetrics
import com.example.ui.theme.LocalStoreColors

@Composable
fun CouponsScreen(
    uiState: CouponsUiState,
    onQueryChanged: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSelectStoreFilter: (CouponStoreFilter) -> Unit,
    onToggleCodeOnly: () -> Unit,
    onClearFilters: () -> Unit,
    onRefreshAll: () -> Unit,
    onRetryStore: (StoreType) -> Unit,
    onMarkCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val metrics = LocalResponsiveMetrics.current
    val horizontalPadding = metrics.screenHorizontalPadding

    val visibleCoupons = remember(
        uiState.storeFeeds,
        uiState.selectedStoreFilter,
        uiState.codeOnly,
        uiState.searchQuery,
        uiState.submittedQuery,
    ) {
        uiState.visibleCoupons
    }

    val handlePrimaryAction = remember(context, onMarkCopied) {
        { coupon: CouponOffer ->
            val code = coupon.code?.trim()
            if (!code.isNullOrBlank()) {
                copyCodeToClipboard(context, code)
                onMarkCopied(coupon.id)
                Toast.makeText(
                    context,
                    context.getString(R.string.coupons_copied_toast, code, coupon.store.displayName),
                    Toast.LENGTH_LONG,
                ).show()
            }
            val opened = AffiliateLinkBuilder.openInStore(
                context = context,
                store = coupon.store,
                affiliateUrl = coupon.affiliateUrl,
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

    val handleCopyOnly = remember(context, onMarkCopied) {
        { coupon: CouponOffer ->
            val code = coupon.code?.trim()
            if (!code.isNullOrBlank()) {
                copyCodeToClipboard(context, code)
                onMarkCopied(coupon.id)
                Toast.makeText(
                    context,
                    context.getString(R.string.coupons_code_copied_only_toast, code),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val handleShare = remember(context) {
        { coupon: CouponOffer ->
            AffiliateLinkBuilder.shareCoupon(
                context = context,
                title = coupon.title,
                code = coupon.code,
                discountLabel = coupon.discountLabel,
                store = coupon.store,
                affiliateUrl = coupon.affiliateUrl,
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
    ) {
        // Editorial Cobalt-to-Emerald Coupons Hero Banner
        item(key = "coupons_hero_banner") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 2.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF081A3D),
                                    Color(0xFF0E3E8C),
                                    Color(0xFF0D7A5F),
                                ),
                            ),
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (metrics.isCompactSmall) 12.dp else 16.dp,
                                vertical = 14.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ConfirmationNumber,
                                    contentDescription = null,
                                    tint = Color(0xFF4ADE80),
                                    modifier = Modifier.size(20.dp),
                                )
                                AutoResizeSingleLineText(
                                    text = stringResource(R.string.coupons_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    minFontSize = 14.sp,
                                )
                            }
                            Text(
                                text = stringResource(R.string.coupons_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = if (metrics.isCompactSmall) 11.sp else 12.sp,
                                    lineHeight = 16.sp,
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
                                containerColor = Color.White.copy(alpha = 0.20f),
                                contentColor = Color.White,
                                disabledContainerColor = Color.White.copy(alpha = 0.14f),
                                disabledContentColor = Color.White.copy(alpha = 0.8f),
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("coupons_refresh_button"),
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
                                    contentDescription = stringResource(R.string.cd_refresh_coupons),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            AutoResizeSingleLineText(
                                text = if (uiState.isRefreshing) {
                                    stringResource(R.string.coupons_refreshing)
                                } else {
                                    stringResource(R.string.coupons_refresh)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                minFontSize = 9.5.sp,
                            )
                        }
                    }
                }
            }
        }

        // Search Bar
        item(key = "coupons_search_bar") {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onQueryChanged,
                placeholder = {
                    Text(
                        text = stringResource(R.string.coupons_search_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!uiState.searchQuery.trim().equals(uiState.submittedQuery.trim(), ignoreCase = true)) {
                                IconButton(
                                    onClick = {
                                        keyboardController?.hide()
                                        onSubmitSearch(uiState.searchQuery)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("coupons_search_submit"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = stringResource(R.string.cd_search_coupons),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    keyboardController?.hide()
                                    onClearSearch()
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("coupons_search_clear"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                )
                            }
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        onSubmitSearch(uiState.searchQuery)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .testTag("coupons_search_input"),
            )
        }

        // Store & Code-only Filter Chips
        item(key = "coupons_filter_chips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CouponStoreFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = uiState.selectedStoreFilter == filter,
                        onClick = { onSelectStoreFilter(filter) },
                        label = {
                            Text(
                                text = filter.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        modifier = Modifier.testTag("coupons_filter_${filter.id}"),
                    )
                }

                FilterChip(
                    selected = uiState.codeOnly,
                    onClick = onToggleCodeOnly,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.ConfirmationNumber,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.coupons_filter_code_only),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    modifier = Modifier.testTag("coupons_filter_code_only"),
                )
            }
        }

        // Compact How-it-works helper strip
        item(key = "coupons_how_it_works") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.coupons_how_it_works_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Per-store error retry banners (only shown if a store failed with 0 items)
        if (uiState.storeErrors.isNotEmpty()) {
            items(
                items = uiState.storeErrors,
                key = { "error_${it.store.id}" },
            ) { failedFeed ->
                CouponStoreErrorCard(
                    feedState = failedFeed,
                    onRetry = { onRetryStore(failedFeed.store) },
                    modifier = Modifier.padding(horizontal = horizontalPadding),
                )
            }
        }

        // Initial Loading State
        if (uiState.isAnyLoading && visibleCoupons.isEmpty()) {
            item(key = "coupons_loading") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    Text(
                        text = stringResource(R.string.coupons_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else if (visibleCoupons.isNotEmpty()) {
            // Live results count header
            item(key = "coupons_count_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.coupons_count_label, visibleCoupons.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (uiState.isAnyLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }

            // Coupon cards
            items(
                items = visibleCoupons,
                key = { it.id },
                contentType = { "coupon_card" },
            ) { coupon ->
                CouponCard(
                    coupon = coupon,
                    isCopied = uiState.lastCopiedCouponId == coupon.id,
                    onPrimaryAction = { handlePrimaryAction(coupon) },
                    onCopyCodeOnly = { handleCopyOnly(coupon) },
                    onShare = { handleShare(coupon) },
                    modifier = Modifier.padding(horizontal = horizontalPadding),
                )
            }
        } else {
            // Empty state
            item(key = "coupons_empty") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 8.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ConfirmationNumber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = stringResource(R.string.coupons_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.coupons_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (uiState.hasActiveFilters) {
                            OutlinedButton(
                                onClick = onClearFilters,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("coupons_clear_filters_button"),
                            ) {
                                Text(text = stringResource(R.string.coupons_clear_filters))
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onRefreshAll,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("coupons_empty_refresh_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.coupons_refresh))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CouponStoreErrorCard(
    feedState: CouponStoreFeedState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val storeColors = LocalStoreColors.current
    val errorDetail = when (val err = feedState.error) {
        is StoreError.Network -> err.message
        StoreError.MissingCredentials -> stringResource(R.string.store_missing_credentials_body)
        StoreError.Empty -> stringResource(R.string.store_empty_results)
        is StoreError.FilteredOut -> stringResource(R.string.store_empty_results)
        null -> ""
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = storeColors.badgeContainer(feedState.store),
                        contentColor = storeColors.badgeContent(feedState.store),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = feedState.store.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.coupons_store_error_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (errorDetail.isNotBlank()) {
                    Text(
                        text = errorDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OutlinedButton(
                onClick = onRetry,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("coupon_retry_${feedState.store.id}"),
            ) {
                Text(
                    text = stringResource(R.string.store_retry),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun copyCodeToClipboard(context: Context, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Cupom ScanShop", code))
}
