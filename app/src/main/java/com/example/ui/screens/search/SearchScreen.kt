package com.example.ui.screens.search

import android.Manifest
import android.app.Activity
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
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.model.ProductOffer
import com.example.domain.model.SortOption
import com.example.ui.components.PriceFilterSheet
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
    onPriceRangeChanged: (com.example.domain.model.PriceRangeFilter) -> Unit,
    onToggleSmartFilter: () -> Unit,
    onRetryStore: (com.example.domain.model.StoreType) -> Unit,
    onLoadMoreStore: (com.example.domain.model.StoreType) -> Unit,
    onToggleFavorite: (ProductOffer) -> Unit,
    onConnectMercadoLivre: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var showFilterSheet by remember { mutableStateOf(false) }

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
            speechLauncher.launch(intent)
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
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Search Bar Header
        item(key = "search_bar") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = uiState.queryInput,
                    onValueChange = onQueryChanged,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    singleLine = true,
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

                // Intent & Smart Filter Summary + Sort/Price Controls (shown once searched)
                AnimatedVisibility(visible = uiState.hasSearched) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        uiState.activeIntent?.let { intent ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                ),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        val summaryParts = buildList {
                                            intent.detectedBrand?.let { add("Marca: $it") }
                                            intent.detectedCategory?.let { add("Categoria: $it") }
                                            if (isEmpty()) add("\"${intent.rawQuery}\"")
                                        }.joinToString(" • ")
                                        Text(
                                            text = "${stringResource(R.string.intent_detected_prefix)} $summaryParts",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }

                                    FilterChip(
                                        selected = uiState.smartFilterEnabled,
                                        onClick = onToggleSmartFilter,
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Shield,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = if (uiState.smartFilterEnabled) {
                                                    stringResource(R.string.smart_filter_active)
                                                } else {
                                                    stringResource(R.string.smart_filter_off)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        ),
                                        modifier = Modifier.testTag("smart_filter_toggle_chip"),
                                    )
                                }
                            }
                        }

                        // Sort + Custom Price Range Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = uiState.priceRange.isActive,
                                onClick = { showFilterSheet = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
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
                                    Text(rangeLabel)
                                },
                                modifier = Modifier.testTag("open_price_filter_button"),
                            )

                            SortOption.entries.forEach { option ->
                                FilterChip(
                                    selected = uiState.sortOption == option,
                                    onClick = { onSortChanged(option) },
                                    label = { Text(option.label) },
                                    modifier = Modifier.testTag("sort_chip_${option.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!uiState.hasSearched) {
            // Initial Hero & Quick Suggestions
            item(key = "hero_empty_state") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 600.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_empty_search_1796402476089),
                                    contentDescription = stringResource(R.string.search_hero_title),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Text(
                                    text = stringResource(R.string.search_hero_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.search_hero_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (uiState.quickSuggestions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.quick_suggestions_title),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    uiState.quickSuggestions.forEachIndexed { idx, suggestion ->
                                        AssistChip(
                                            onClick = {
                                                keyboardController?.hide()
                                                onQueryChanged(suggestion)
                                                onSubmitSearch(suggestion)
                                            },
                                            label = { Text(suggestion) },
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
            // Progressive 3-store carousels
            items(
                items = uiState.orderedStores,
                key = { it.store.id },
            ) { feedState ->
                StoreCarouselSection(
                    feedState = feedState,
                    favoriteIds = favoriteIds,
                    showMatchBadge = true,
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

    if (showFilterSheet) {
        PriceFilterSheet(
            currentSort = uiState.sortOption,
            currentRange = uiState.priceRange,
            onDismiss = { showFilterSheet = false },
            onApply = { newSort, newRange ->
                onSortChanged(newSort)
                onPriceRangeChanged(newRange)
            },
        )
    }
}
