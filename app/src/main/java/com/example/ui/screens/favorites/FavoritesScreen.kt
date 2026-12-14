package com.example.ui.screens.favorites

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.model.FavoriteOffer
import com.example.ui.components.AutoResizeSingleLineText
import com.example.ui.components.LocalResponsiveMetrics
import com.example.ui.theme.LocalStoreColors
import com.example.worker.PriceDropNotifier

@Composable
fun FavoritesScreen(
    favorites: List<FavoriteOffer>,
    uiState: FavoritesUiState,
    onCheckPricesNow: () -> Unit,
    onUpdateTargetPrice: (String, Double?) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onClearAllFavorites: () -> Unit,
    onConsumeStatusMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val metrics = LocalResponsiveMetrics.current
    var editingTargetFor by remember { mutableStateOf<FavoriteOffer?>(null) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationsGranted by remember {
        mutableStateOf(PriceDropNotifier.hasNotificationPermission(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsGranted = PriceDropNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsGranted = granted
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onConsumeStatusMessage()
        }
    }

    if (favorites.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                modifier = Modifier.widthIn(max = 460.dp),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_empty_favorites_1796402469450),
                        contentDescription = stringResource(R.string.favorites_empty_title),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Text(
                        text = stringResource(R.string.favorites_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.favorites_empty_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = metrics.screenHorizontalPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Action Bar: Check Prices Now + Clear All
        item(key = "favorites_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onCheckPricesNow,
                    enabled = !uiState.isCheckingPrices,
                    contentPadding = PaddingValues(
                        horizontal = if (metrics.isCompactSmall) 10.dp else 14.dp,
                        vertical = 8.dp,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("favorites_refresh_prices_button"),
                ) {
                    if (uiState.isCheckingPrices) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    AutoResizeSingleLineText(
                        text = if (uiState.isCheckingPrices) {
                            "Verificando…"
                        } else {
                            stringResource(R.string.favorites_refresh_prices)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        minFontSize = 10.sp,
                    )
                }

                OutlinedButton(
                    onClick = { showClearConfirmDialog = true },
                    contentPadding = PaddingValues(
                        horizontal = if (metrics.isCompactSmall) 10.dp else 14.dp,
                        vertical = 8.dp,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("favorites_clear_all_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    AutoResizeSingleLineText(
                        text = stringResource(R.string.favorites_clear_all),
                        style = MaterialTheme.typography.labelLarge,
                        minFontSize = 10.sp,
                    )
                }
            }
        }

        // Notification permission banner on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsGranted) {
            item(key = "notification_permission_banner") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.notification_enable_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            modifier = Modifier.testTag("enable_notifications_button"),
                        ) {
                            Text(stringResource(R.string.notification_enable_action))
                        }
                    }
                }
            }
        }

        // Saved Favorite Cards
        items(
            items = favorites,
            key = { it.id },
        ) { fav ->
            FavoriteItemCard(
                favorite = fav,
                onOpenStore = {
                    val opened = AffiliateLinkBuilder.openInStore(
                        context = context,
                        store = fav.store,
                        affiliateUrl = fav.affiliateUrl,
                    )
                    if (!opened) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.open_store_error),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                onEditTargetPrice = { editingTargetFor = fav },
                onShare = {
                    AffiliateLinkBuilder.shareOffer(
                        context = context,
                        title = fav.title,
                        priceBrl = fav.currentPriceBrl,
                        store = fav.store,
                        affiliateUrl = fav.affiliateUrl,
                    )
                },
                onDelete = { onRemoveFavorite(fav.id) },
            )
        }
    }

    // Target Price Editor Dialog
    editingTargetFor?.let { targetItem ->
        TargetPriceDialog(
            favorite = targetItem,
            onDismiss = { editingTargetFor = null },
            onSave = { parsedTarget ->
                onUpdateTargetPrice(targetItem.id, parsedTarget)
                editingTargetFor = null
            },
            onRemoveAlert = {
                onUpdateTargetPrice(targetItem.id, null)
                editingTargetFor = null
            },
        )
    }

    // Confirm Clear All Dialog
    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text(stringResource(R.string.favorites_clear_confirm_title)) },
            text = { Text(stringResource(R.string.favorites_clear_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllFavorites()
                        showClearConfirmDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_favorites_button"),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun FavoriteItemCard(
    favorite: FavoriteOffer,
    onOpenStore: () -> Unit,
    onEditTargetPrice: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val storeColors = LocalStoreColors.current
    val metrics = LocalResponsiveMetrics.current
    val reached = favorite.isTargetReached || favorite.priceDropped

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("favorite_card_${favorite.id}")
            .clickable(onClick = onOpenStore),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (reached) {
                storeColors.priceDropSurface
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = if (reached) 1.5.dp else 1.dp,
            color = if (reached) {
                storeColors.priceDropAccent
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.thumbnailSize)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White),
                ) {
                    val context = LocalContext.current
                    val thumbRequest = remember(favorite.imageUrl, context) {
                        ImageRequest.Builder(context)
                            .data(favorite.imageUrl)
                            .size(220, 220)
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = favorite.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp),
                        contentScale = ContentScale.Fit,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = storeColors.badgeContainer(favorite.store),
                        ) {
                            Text(
                                text = favorite.store.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = storeColors.badgeContent(favorite.store),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }

                        if (reached) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = storeColors.priceDropAccent,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.TrendingDown,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.target_price_reached_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = favorite.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AutoResizeSingleLineText(
                            text = if (favorite.currentPriceBrl > 0.0) {
                                CurrencyFormatter.formatBrl(favorite.currentPriceBrl)
                            } else {
                                "Atualizar preço"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (reached) storeColors.priceDropAccent else MaterialTheme.colorScheme.primary,
                            minFontSize = 13.sp,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = CurrencyFormatter.formatTimestamp(favorite.lastCheckedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Target Price Pill + Actions (preserves 48dp accessible touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledTonalButton(
                    onClick = onEditTargetPrice,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(min = 48.dp)
                        .testTag("set_target_price_btn_${favorite.id}"),
                ) {
                    Icon(
                        imageVector = if (favorite.targetPriceBrl != null) {
                            Icons.Rounded.NotificationsActive
                        } else {
                            Icons.Outlined.NotificationsNone
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    AutoResizeSingleLineText(
                        text = favorite.targetPriceBrl?.let {
                            "Meta: ${CurrencyFormatter.formatBrl(it)}"
                        } ?: stringResource(R.string.target_price_set),
                        style = MaterialTheme.typography.labelSmall,
                        minFontSize = 9.5.sp,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("fav_share_btn_${favorite.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.cd_share_offer),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("fav_delete_btn_${favorite.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.cd_favorite_remove),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetPriceDialog(
    favorite: FavoriteOffer,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit,
    onRemoveAlert: () -> Unit,
) {
    var inputText by remember(favorite.id) {
        mutableStateOf(
            favorite.targetPriceBrl?.let { String.format(Locale.US, "%.2f", it).replace(".", ",") }.orEmpty(),
        )
    }
    var errorMessage by remember(favorite.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.target_price_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Preço atual: ${CurrencyFormatter.formatBrl(favorite.currentPriceBrl)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        errorMessage = null
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.target_price_label),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.target_price_dialog_hint),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    maxLines = 1,
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { msg -> { Text(msg) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("target_price_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = CurrencyFormatter.parseBrlInput(inputText)
                    if (parsed == null) {
                        errorMessage = "Informe um valor válido em R$."
                    } else {
                        onSave(parsed)
                    }
                },
                modifier = Modifier.testTag("save_target_price_button"),
            ) {
                Text(stringResource(R.string.target_price_save))
            }
        },
        dismissButton = {
            Row {
                if (favorite.targetPriceBrl != null) {
                    TextButton(
                        onClick = onRemoveAlert,
                        modifier = Modifier.testTag("remove_target_price_button"),
                    ) {
                        Text(stringResource(R.string.target_price_remove))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
