package com.example.ui.screens.search

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.model.ProductOffer
import com.example.domain.model.SortOption
import com.example.domain.model.StoreType
import com.example.ui.components.AutoResizeSingleLineText
import com.example.ui.components.AutocompleteSuggestionsCard
import com.example.ui.components.BestDealHighlightCard
import com.example.ui.components.LocalResponsiveMetrics
import com.example.ui.components.PriceFilterSheet
import com.example.ui.components.RecentSearchesSection
import com.example.ui.components.SearchQuickFilterRow
import com.example.ui.components.StoreCarouselSection

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    uiState: SearchUiState,
    favoriteIds: Set<String>,
    onQueryChanged: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSortChanged: (SortOption) -> Unit,
    onApplyFilters: (SortOption, com.example.domain.model.PriceRangeFilter) -> Unit,
    onToggleSmartFilter: () -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onToggleStoreFilter: (StoreType) -> Unit,
    onToggleFreeShippingOnly: () -> Unit,
    onRetryStore: (StoreType) -> Unit,
    onLoadMoreStore: (StoreType) -> Unit,
    onToggleFavorite: (ProductOffer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val metrics = LocalResponsiveMetrics.current
    var showFilterSheet by remember { mutableStateOf(false) }

    val orderedStores = remember(
        uiState.storeFeeds,
        uiState.enabledStores,
        uiState.freeShippingOnly,
    ) {
        uiState.orderedStores
    }
    val bestDeal = remember(orderedStores, uiState.hasSearched) {
        uiState.computeBestDeal(orderedStores)
    }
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

    val voicePromptText = stringResource(R.string.voice_prompt)
    val voiceUnavailableText = stringResource(R.string.voice_unavailable)
    val voiceDeniedText = stringResource(R.string.voice_permission_denied)

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                onQueryChanged(spoken)
                onSubmitSearch(spoken)
            }
        }
    }

    fun launchPortugueseVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePromptText)
        }
        if (intent.resolveActivity(context.packageManager) != null) {
            try {
                speechLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, voiceUnavailableText, Toast.LENGTH_SHORT).show()
            } catch (_: SecurityException) {
                Toast.makeText(context, voiceUnavailableText, Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, voiceUnavailableText, Toast.LENGTH_SHORT).show()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchPortugueseVoiceInput()
        } else {
            Toast.makeText(context, voiceDeniedText, Toast.LENGTH_SHORT).show()
        }
    }

    fun requestVoiceSearch() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            launchPortugueseVoiceInput()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
    ) {
        // Search Bar Header
        item(key = "search_bar") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = metrics.screenHorizontalPadding, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = uiState.queryInput,
                    onValueChange = onQueryChanged,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = if (metrics.isCompactSmall) 12.5.sp else 13.5.sp,
                    ),
                    placeholder = {
                        AutoResizeSingleLineText(
                            text = stringResource(R.string.search_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            maxFontSize = if (metrics.isCompactSmall) 11.5.sp else 12.5.sp,
                            minFontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    singleLine = true,
                    maxLines = 1,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    leadingIcon = {
                        IconButton(
                            onClick = {
                                keyboardController?.hide()
                                onSubmitSearch(uiState.queryInput)
                            },
                            modifier = Modifier.testTag("search_submit_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = stringResource(R.string.cd_search_submit),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (uiState.queryInput.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearSearch,
                                    modifier = Modifier.testTag("search_clear_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = { requestVoiceSearch() },
                                modifier = Modifier.testTag("voice_search_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = stringResource(R.string.cd_voice_search),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            onSubmitSearch(uiState.queryInput)
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_input_field"),
                )

                // Instant local autocomplete suggestions while typing
                AnimatedVisibility(
                    visible = uiState.showAutocomplete && uiState.autocompleteSuggestions.isNotEmpty(),
                ) {
                    AutocompleteSuggestionsCard(
                        suggestions = uiState.autocompleteSuggestions,
                        onSelectSuggestion = { suggested ->
                            keyboardController?.hide()
                            onQueryChanged(suggested)
                            onSubmitSearch(suggested)
                        },
                        onFillSuggestion = { suggested ->
                            onQueryChanged(suggested)
                        },
                    )
                }

                // Compact Intent Summary + Sort/Price + Quick Filter Controls (shown once searched)
                AnimatedVisibility(visible = uiState.hasSearched) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        uiState.activeIntent?.let { intent ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    val summaryParts = buildList {
                                        if (!intent.searchQuery.equals(intent.rawQuery, ignoreCase = true)) {
                                            add("\"${intent.searchQuery}\"")
                                        }
                                        intent.detectedBrand?.let { add(it) }
                                        intent.detectedCategory?.let { add(it) }
                                        if (isEmpty()) add("\"${intent.rawQuery}\"")
                                    }.joinToString(" • ")
                                    Text(
                                        text = "${stringResource(R.string.intent_detected_prefix)} $summaryParts",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // Sort + Custom Price Range Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = uiState.priceRange.isActive,
                                onClick = { showFilterSheet = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                },
                                label = {
                                    val rangeLabel = if (uiState.priceRange.isActive) {
                                        val minS = uiState.priceRange.minBrl?.let { CurrencyFormatter.formatBrl(it) } ?: "R$ 0"
                                        val maxS = uiState.priceRange.maxBrl?.let { CurrencyFormatter.formatBrl(it) } ?: "∞"
                                        "$minS – $maxS"
                                    } else {
                                        stringResource(R.string.filter_price_range)
                                    }
                                    Text(
                                        text = rangeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.testTag("open_price_filter_button"),
                            )

                            SortOption.entries.forEach { option ->
                                FilterChip(
                                    selected = uiState.sortOption == option,
                                    onClick = { onSortChanged(option) },
                                    label = {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.testTag("sort_chip_${option.name.lowercase()}"),
                                )
                            }
                        }

                        // Instant Smart Filter + Free Shipping + Store quick filters
                        SearchQuickFilterRow(
                            smartFilterEnabled = uiState.smartFilterEnabled,
                            enabledStores = uiState.enabledStores,
                            freeShippingOnly = uiState.freeShippingOnly,
                            onToggleSmartFilter = onToggleSmartFilter,
                            onToggleStoreFilter = onToggleStoreFilter,
                            onToggleFreeShippingOnly = onToggleFreeShippingOnly,
                        )
                    }
                }
            }
        }

        if (!uiState.hasSearched) {
            // Compact Horizontal Hero + Recent Searches + Quick Suggestions
            item(key = "hero_empty_state") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = metrics.screenHorizontalPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 600.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(if (metrics.isCompactSmall) 10.dp else 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(
                                    if (metrics.isCompactSmall) 10.dp else 12.dp,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_empty_search_1796402476089),
                                    contentDescription = stringResource(R.string.search_hero_title),
                                    modifier = Modifier
                                        .size(metrics.searchHeroImageSize)
                                        .clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.search_hero_title),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = if (metrics.isCompactSmall) 13.sp else 14.sp,
                                            lineHeight = if (metrics.isCompactSmall) 17.sp else 18.sp,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.search_hero_subtitle),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = if (metrics.isCompactSmall) 10.5.sp else 11.2.sp,
                                            lineHeight = if (metrics.isCompactSmall) 14.sp else 15.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        RecentSearchesSection(
                            recentSearches = uiState.recentSearches,
                            onSelectQuery = { query ->
                                keyboardController?.hide()
                                onQueryChanged(query)
                                onSubmitSearch(query)
                            },
                            onRemoveQuery = onRemoveRecentSearch,
                            onClearAll = onClearRecentSearches,
                        )

                        if (uiState.quickSuggestions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.quick_suggestions_title),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    uiState.quickSuggestions.forEachIndexed { idx, suggestion ->
                                        AssistChip(
                                            onClick = {
                                                keyboardController?.hide()
                                                onQueryChanged(suggestion)
                                                onSubmitSearch(suggestion)
                                            },
                                            label = {
                                                Text(
                                                    text = suggestion,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            modifier = Modifier.testTag("quick_suggestion_$idx"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (bestDeal != null) {
                item(key = "best_deal_highlight", contentType = "best_deal") {
                    BestDealHighlightCard(
                        summary = bestDeal,
                        isFavorite = bestDeal.bestOffer.id in favoriteIds,
                        onOpenOffer = { handleOfferClick(bestDeal.bestOffer) },
                        onToggleFavorite = { onToggleFavorite(bestDeal.bestOffer) },
                        onShareOffer = { handleShareOffer(bestDeal.bestOffer) },
                    )
                }
            }

            // Progressive 3-store carousels
            items(
                items = orderedStores,
                key = { it.store.id },
                contentType = { "store_carousel" },
            ) { feedState ->
                StoreCarouselSection(
                    feedState = feedState,
                    favoriteIds = favoriteIds,
                    showMatchBadge = true,
                    onOfferClick = handleOfferClick,
                    onToggleFavorite = onToggleFavorite,
                    onShareOffer = handleShareOffer,
                    onRetry = { onRetryStore(feedState.store) },
                    onLoadMore = { onLoadMoreStore(feedState.store) },
                )
            }
        }
    }

    if (showFilterSheet) {
        PriceFilterSheet(
            currentSort = uiState.sortOption,
            currentRange = uiState.priceRange,
            onDismiss = { showFilterSheet = false },
            onApply = { newSort, newRange ->
                onApplyFilters(newSort, newRange)
            },
        )
    }
}
