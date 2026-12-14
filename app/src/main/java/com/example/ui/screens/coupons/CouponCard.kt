package com.example.ui.screens.coupons

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.logic.CurrencyFormatter
import com.example.domain.model.CouponOffer
import com.example.ui.components.LocalResponsiveMetrics
import com.example.ui.theme.LocalStoreColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CouponCard(
    coupon: CouponOffer,
    isCopied: Boolean,
    onPrimaryAction: () -> Unit,
    onCopyCodeOnly: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val storeColors = LocalStoreColors.current
    val metrics = LocalResponsiveMetrics.current
    val storeBadgeBg = storeColors.badgeContainer(coupon.store)
    val storeBadgeFg = storeColors.badgeContent(coupon.store)
    val cardPadding = if (metrics.isCompactSmall) 12.dp else 14.dp

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("coupon_card_${coupon.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isCopied) {
                storeColors.priceDropAccent.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(cardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top section: Thumbnail + Badges + Title + Metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                CouponThumbnail(
                    imageUrl = coupon.imageUrl,
                    contentDescription = coupon.title,
                    storeBadgeBg = storeBadgeBg,
                    storeBadgeFg = storeBadgeFg,
                    sizeDp = if (metrics.isCompactSmall) 58.dp else 66.dp,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // Store pill
                        Surface(
                            color = storeBadgeBg,
                            contentColor = storeBadgeFg,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = coupon.store.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }

                        // Discount or voucher-type badge
                        val highlightLabel = coupon.discountLabel?.takeIf { it.isNotBlank() }
                        if (highlightLabel != null) {
                            Surface(
                                color = storeColors.priceDropSurface,
                                contentColor = storeColors.priceDropAccent,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = highlightLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = if (coupon.hasCopyableCode) {
                                        stringResource(R.string.coupons_official_code_badge)
                                    } else {
                                        stringResource(R.string.coupons_direct_claim_badge)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    Text(
                        text = coupon.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // Metadata chips: linked product price (+ crossed-out original), min spend, expiry, seller
                    val hasPrice = coupon.productPriceBrl != null && coupon.productPriceBrl > 0.0
                    val hasMeta = !coupon.minSpendLabel.isNullOrBlank() ||
                        !coupon.expiresAtLabel.isNullOrBlank() ||
                        hasPrice
                    if (hasMeta) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            coupon.productPriceBrl?.takeIf { it > 0.0 }?.let { price ->
                                Text(
                                    text = CurrencyFormatter.formatBrl(price),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                            coupon.originalPriceBrl?.takeIf { orig ->
                                val cur = coupon.productPriceBrl ?: 0.0
                                orig > cur && cur > 0.0
                            }?.let { origPrice ->
                                Text(
                                    text = CurrencyFormatter.formatBrl(origPrice),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        textDecoration = TextDecoration.LineThrough,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                            coupon.minSpendLabel?.takeIf { it.isNotBlank() }?.let { minSpend ->
                                Text(
                                    text = stringResource(R.string.coupons_min_spend, minSpend),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            coupon.expiresAtLabel?.takeIf { it.isNotBlank() }?.let { expires ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.coupons_valid_until, expires),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (hasPrice && !coupon.subtitle.isNullOrBlank()) {
                                Text(
                                    text = coupon.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Middle ticket strip: Dashed code ticket (AliExpress) OR Direct-claim banner (Shopee)
            if (coupon.hasCopyableCode) {
                val borderColor = if (isCopied) {
                    storeColors.priceDropAccent
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                }
                val bgColor = if (isCopied) {
                    storeColors.priceDropSurface.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .drawBehind {
                            val stroke = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f),
                            )
                            drawRoundRect(
                                color = borderColor,
                                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                                style = stroke,
                            )
                        }
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ConfirmationNumber,
                            contentDescription = null,
                            tint = if (isCopied) storeColors.priceDropAccent else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = coupon.code.orEmpty(),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp,
                            ),
                            color = if (isCopied) storeColors.priceDropAccent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    IconButton(
                        onClick = onCopyCodeOnly,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("coupon_copy_${coupon.id}"),
                    ) {
                        Icon(
                            imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_coupon_code),
                            tint = if (isCopied) storeColors.priceDropAccent else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                val isListingCoupon = coupon.hasListingCoupon
                val isProductDiscount = coupon.productPriceBrl != null && coupon.productPriceBrl > 0.0
                Surface(
                    color = if (isListingCoupon || isProductDiscount) {
                        storeColors.priceDropSurface.copy(alpha = if (isListingCoupon) 0.65f else 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                isListingCoupon -> Icons.Rounded.ConfirmationNumber
                                isProductDiscount -> Icons.Rounded.LocalOffer
                                else -> Icons.Rounded.Bolt
                            },
                            contentDescription = null,
                            tint = if (isListingCoupon || isProductDiscount) {
                                storeColors.priceDropAccent
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = when {
                                isListingCoupon -> stringResource(
                                    R.string.coupons_listing_coupon_hint,
                                    coupon.store.displayName,
                                )
                                isProductDiscount -> stringResource(R.string.coupons_discount_applied_hint)
                                else -> coupon.subtitle?.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.coupons_direct_claim_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isListingCoupon) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Bottom action row: 1-tap Primary CTA + Share
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isListingCoupon = !coupon.hasCopyableCode && coupon.hasListingCoupon
                val isProductDiscount = !coupon.hasCopyableCode &&
                    coupon.productPriceBrl != null &&
                    coupon.productPriceBrl > 0.0
                val primaryContainerColor = when {
                    coupon.hasCopyableCode && isCopied -> storeColors.priceDropAccent
                    coupon.hasCopyableCode -> MaterialTheme.colorScheme.primary
                    else -> storeBadgeBg
                }
                val primaryContentColor = when {
                    coupon.hasCopyableCode -> MaterialTheme.colorScheme.onPrimary
                    else -> storeBadgeFg
                }

                Button(
                    onClick = onPrimaryAction,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryContainerColor,
                        contentColor = primaryContentColor,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("coupon_cta_${coupon.id}"),
                ) {
                    Icon(
                        imageVector = when {
                            coupon.hasCopyableCode && isCopied -> Icons.Rounded.Check
                            coupon.hasCopyableCode -> Icons.Rounded.ContentCopy
                            isListingCoupon -> Icons.Rounded.ConfirmationNumber
                            else -> Icons.AutoMirrored.Rounded.OpenInNew
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            coupon.hasCopyableCode && isCopied -> stringResource(R.string.coupons_copied_and_open)
                            coupon.hasCopyableCode -> stringResource(R.string.coupons_copy_and_open)
                            isListingCoupon -> stringResource(R.string.coupons_activate_listing_coupon)
                            isProductDiscount -> stringResource(R.string.coupons_open_discount_offer)
                            else -> stringResource(R.string.coupons_claim_direct, coupon.store.displayName)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FilledTonalIconButton(
                    onClick = onShare,
                    shape = RoundedCornerShape(12.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("coupon_share_${coupon.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.cd_share_coupon),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CouponThumbnail(
    imageUrl: String,
    contentDescription: String,
    storeBadgeBg: androidx.compose.ui.graphics.Color,
    storeBadgeFg: androidx.compose.ui.graphics.Color,
    sizeDp: androidx.compose.ui.unit.Dp,
) {
    if (imageUrl.isNotBlank()) {
        AsyncImage(
            model = imageUrl,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(sizeDp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp)
                .clip(RoundedCornerShape(12.dp))
                .background(storeBadgeBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ConfirmationNumber,
                contentDescription = contentDescription,
                tint = storeBadgeFg,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
