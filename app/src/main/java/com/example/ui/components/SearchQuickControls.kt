package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.logic.AutocompleteSource
import com.example.domain.logic.AutocompleteSuggestion
import com.example.domain.model.StoreType
import com.example.ui.theme.LocalStoreColors

@Composable
fun AutocompleteSuggestionsCard(
    suggestions: List<AutocompleteSuggestion>,
    onSelectSuggestion: (String) -> Unit,
    onFillSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (suggestions.isEmpty()) return

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("autocomplete_dropdown"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            suggestions.forEachIndexed { idx, item ->
                val icon = when (item.source) {
                    AutocompleteSource.CORRECTION -> Icons.Outlined.AutoAwesome
                    AutocompleteSource.RECENT -> Icons.Outlined.History
                    AutocompleteSource.TRENDING -> Icons.AutoMirrored.Outlined.TrendingUp
                    AutocompleteSource.CATALOG -> Icons.Outlined.Search
                }
                val iconTint = when (item.source) {
                    AutocompleteSource.CORRECTION -> MaterialTheme.colorScheme.primary
                    AutocompleteSource.TRENDING -> MaterialTheme.colorScheme.secondary
                    AutocompleteSource.RECENT,
                    AutocompleteSource.CATALOG,
                    -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onSelectSuggestion(item.query) }
                        .padding(start = 12.dp, end = 2.dp)
                        .testTag("autocomplete_item_$idx"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = item.query,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (item.source == AutocompleteSource.CORRECTION) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = if (item.source == AutocompleteSource.CORRECTION) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onFillSuggestion(item.query) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("autocomplete_fill_$idx"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NorthWest,
                            contentDescription = stringResource(R.string.cd_autocomplete_fill),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }

                if (idx < suggestions.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SearchQuickFilterRow(
    smartFilterEnabled: Boolean,
    enabledStores: Set<StoreType>,
    freeShippingOnly: Boolean,
    onToggleSmartFilter: () -> Unit,
    onToggleStoreFilter: (StoreType) -> Unit,
    onToggleFreeShippingOnly: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val storeColors = LocalStoreColors.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = smartFilterEnabled,
            onClick = onToggleSmartFilter,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            },
            label = {
                Text(
                    text = if (smartFilterEnabled) {
                        stringResource(R.string.smart_filter_active)
                    } else {
                        stringResource(R.string.smart_filter_off)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            modifier = Modifier.testTag("smart_filter_toggle_chip"),
        )

        FilterChip(
            selected = freeShippingOnly,
            onClick = onToggleFreeShippingOnly,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.LocalShipping,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.filter_free_shipping),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            modifier = Modifier.testTag("filter_free_shipping_chip"),
        )

        StoreType.entries.forEach { store ->
            val isEnabled = store in enabledStores
            FilterChip(
                selected = isEnabled,
                onClick = { onToggleStoreFilter(store) },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                storeColors.badgeContainer(store)
                                    .copy(alpha = if (isEnabled) 1f else 0.35f),
                            ),
                    )
                },
                label = {
                    Text(
                        text = store.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.testTag("filter_store_${store.id}"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecentSearchesSection(
    recentSearches: List<String>,
    onSelectQuery: (String) -> Unit,
    onRemoveQuery: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (recentSearches.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.recent_searches_title),
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            TextButton(
                onClick = onClearAll,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.testTag("clear_recent_searches_button"),
            ) {
                Text(
                    text = stringResource(R.string.recent_searches_clear),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            recentSearches.forEachIndexed { idx, query ->
                InputChip(
                    selected = false,
                    onClick = { onSelectQuery(query) },
                    label = {
                        Text(
                            text = query,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { onRemoveQuery(query) }
                                .padding(3.dp)
                                .testTag("remove_recent_search_$idx"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.cd_remove_recent_search),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    },
                    modifier = Modifier.testTag("recent_search_$idx"),
                )
            }
        }
    }
}
