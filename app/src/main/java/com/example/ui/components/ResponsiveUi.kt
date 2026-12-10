package com.example.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

enum class ScreenWidthClass {
    COMPACT_SMALL,
    COMPACT,
    MEDIUM,
    EXPANDED,
}

/**
 * Container-based responsive layout metrics derived from [androidx.compose.foundation.layout.BoxWithConstraints].
 * Automatically scales spacing, card widths, thumbnails, and typography proportionally across
 * small phones, standard phones, large phones, foldables, and tablets.
 */
@Immutable
data class ResponsiveMetrics(
    val widthClass: ScreenWidthClass,
    val availableWidth: Dp,
    val screenHorizontalPadding: Dp,
    val sectionSpacing: Dp,
    val cardSpacing: Dp,
    val offerCardWidth: Dp,
    val offerCardImageHeight: Dp,
    val searchHeroImageSize: Dp,
    val thumbnailSize: Dp,
    val topBarEmblemSize: Dp,
    val fontScaleFactor: Float,
) {
    val isCompactSmall: Boolean get() = widthClass == ScreenWidthClass.COMPACT_SMALL
    val useNavRail: Boolean get() = widthClass == ScreenWidthClass.EXPANDED

    companion object {
        fun fromWidth(availableWidth: Dp): ResponsiveMetrics {
            val widthClass = when {
                availableWidth < 365.dp -> ScreenWidthClass.COMPACT_SMALL
                availableWidth < 420.dp -> ScreenWidthClass.COMPACT
                availableWidth < 680.dp -> ScreenWidthClass.MEDIUM
                else -> ScreenWidthClass.EXPANDED
            }
            val horizontalPadding = when (widthClass) {
                ScreenWidthClass.COMPACT_SMALL -> 10.dp
                ScreenWidthClass.COMPACT -> 12.dp
                ScreenWidthClass.MEDIUM -> 14.dp
                ScreenWidthClass.EXPANDED -> 16.dp
            }
            val sectionSpacing = when (widthClass) {
                ScreenWidthClass.COMPACT_SMALL -> 8.dp
                else -> 10.dp
            }
            val cardSpacing = when (widthClass) {
                ScreenWidthClass.EXPANDED -> 10.dp
                else -> 8.dp
            }
            val offerCardWidth = if (widthClass == ScreenWidthClass.EXPANDED) {
                196.dp
            } else {
                (availableWidth * 0.455f).coerceIn(154.dp, 196.dp)
            }
            val offerCardImageHeight = (offerCardWidth * 0.58f).coerceIn(92.dp, 114.dp)
            val searchHeroImageSize = when (widthClass) {
                ScreenWidthClass.COMPACT_SMALL -> 66.dp
                ScreenWidthClass.COMPACT -> 74.dp
                ScreenWidthClass.MEDIUM -> 84.dp
                ScreenWidthClass.EXPANDED -> 90.dp
            }
            val thumbnailSize = when (widthClass) {
                ScreenWidthClass.COMPACT_SMALL -> 62.dp
                ScreenWidthClass.COMPACT -> 68.dp
                ScreenWidthClass.MEDIUM -> 74.dp
                ScreenWidthClass.EXPANDED -> 78.dp
            }
            val topBarEmblemSize = when (widthClass) {
                ScreenWidthClass.COMPACT_SMALL -> 30.dp
                else -> 34.dp
            }
            val fontScaleFactor = when {
                availableWidth < 350.dp -> 0.88f
                availableWidth < 375.dp -> 0.91f
                availableWidth < 400.dp -> 0.95f
                else -> 1.0f
            }

            return ResponsiveMetrics(
                widthClass = widthClass,
                availableWidth = availableWidth,
                screenHorizontalPadding = horizontalPadding,
                sectionSpacing = sectionSpacing,
                cardSpacing = cardSpacing,
                offerCardWidth = offerCardWidth,
                offerCardImageHeight = offerCardImageHeight,
                searchHeroImageSize = searchHeroImageSize,
                thumbnailSize = thumbnailSize,
                topBarEmblemSize = topBarEmblemSize,
                fontScaleFactor = fontScaleFactor,
            )
        }
    }
}

val LocalResponsiveMetrics = compositionLocalOf {
    ResponsiveMetrics.fromWidth(390.dp)
}

/**
 * Scales all typography tokens proportionally while keeping [TextUnit] in sp so Android
 * system accessibility font scaling continues to work naturally.
 */
fun scaledTypography(base: Typography, scale: Float): Typography {
    if (scale >= 0.995f) return base
    fun TextStyle.scale(): TextStyle = copy(
        fontSize = if (fontSize.isSpecified) fontSize * scale else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * scale else lineHeight,
    )
    return Typography(
        displayLarge = base.displayLarge.scale(),
        displayMedium = base.displayMedium.scale(),
        displaySmall = base.displaySmall.scale(),
        headlineLarge = base.headlineLarge.scale(),
        headlineMedium = base.headlineMedium.scale(),
        headlineSmall = base.headlineSmall.scale(),
        titleLarge = base.titleLarge.scale(),
        titleMedium = base.titleMedium.scale(),
        titleSmall = base.titleSmall.scale(),
        bodyLarge = base.bodyLarge.scale(),
        bodyMedium = base.bodyMedium.scale(),
        bodySmall = base.bodySmall.scale(),
        labelLarge = base.labelLarge.scale(),
        labelMedium = base.labelMedium.scale(),
        labelSmall = base.labelSmall.scale(),
    )
}

/**
 * Single-line text that automatically reduces its font size down to [minFontSize] when the
 * available horizontal space is tight, guaranteeing that single-line placeholders, prices,
 * badges, and button labels never wrap onto a second line on compact phones.
 */
@Composable
fun AutoResizeSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    maxFontSize: TextUnit = style.fontSize,
    minFontSize: TextUnit = 9.5.sp,
) {
    val startSize = if (maxFontSize.isSpecified) maxFontSize else 13.sp
    val floorSize = if (minFontSize.isSpecified && minFontSize < startSize) minFontSize else startSize
    var currentSize by remember(text, startSize, floorSize) { mutableStateOf(startSize) }

    val adjustedLineHeight = if (style.lineHeight.isSpecified && style.fontSize.isSpecified && style.fontSize.value > 0f) {
        val ratio = style.lineHeight.value / style.fontSize.value
        (currentSize.value * ratio).sp
    } else {
        TextUnit.Unspecified
    }

    Text(
        text = text,
        modifier = modifier,
        color = color,
        style = style.copy(
            fontSize = currentSize,
            lineHeight = adjustedLineHeight,
        ),
        fontWeight = fontWeight,
        textDecoration = textDecoration,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result ->
            if (result.didOverflowWidth && currentSize.value > floorSize.value) {
                val shrunk = (currentSize.value * 0.92f).coerceAtLeast(floorSize.value)
                if (shrunk < currentSize.value) {
                    currentSize = shrunk.sp
                }
            }
        },
    )
}
