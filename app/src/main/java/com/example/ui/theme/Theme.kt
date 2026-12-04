package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.domain.model.StoreType

@Immutable
data class StoreBrandColors(
    val mlContainer: Color = MlYellow,
    val mlOnContainer: Color = MlNavy,
    val shopeeContainer: Color = ShopeeOrange,
    val shopeeOnContainer: Color = Color.White,
    val aliExpressContainer: Color = AliExpressRed,
    val aliExpressOnContainer: Color = Color.White,
    val priceDropSurface: Color = Emerald90,
    val priceDropAccent: Color = Emerald40,
) {
    fun badgeContainer(store: StoreType): Color = when (store) {
        StoreType.MERCADO_LIVRE -> mlContainer
        StoreType.SHOPEE -> shopeeContainer
        StoreType.ALIEXPRESS -> aliExpressContainer
    }

    fun badgeContent(store: StoreType): Color = when (store) {
        StoreType.MERCADO_LIVRE -> mlOnContainer
        StoreType.SHOPEE -> shopeeOnContainer
        StoreType.ALIEXPRESS -> aliExpressOnContainer
    }
}

val LocalStoreColors = staticCompositionLocalOf { StoreBrandColors() }

private val LightColorScheme = lightColorScheme(
    primary = Cobalt40,
    onPrimary = Color.White,
    primaryContainer = Cobalt90,
    onPrimaryContainer = Cobalt10,
    secondary = Emerald40,
    onSecondary = Color.White,
    secondaryContainer = Emerald90,
    onSecondaryContainer = Emerald10,
    tertiary = Coral40,
    onTertiary = Color.White,
    tertiaryContainer = Coral90,
    onTertiaryContainer = Coral10,
    background = AlabasterBg,
    onBackground = InkPrimary,
    surface = PureWhite,
    onSurface = InkPrimary,
    surfaceVariant = SoftSlateSurface,
    onSurfaceVariant = InkSecondary,
    outline = HairlineLight,
    outlineVariant = Color(0xFFE4EAF2),
)

private val DarkColorScheme = darkColorScheme(
    primary = Cobalt80,
    onPrimary = Cobalt10,
    primaryContainer = Cobalt30,
    onPrimaryContainer = Cobalt90,
    secondary = Emerald80,
    onSecondary = Emerald10,
    secondaryContainer = Emerald30,
    onSecondaryContainer = Emerald90,
    tertiary = Coral80,
    onTertiary = Coral10,
    tertiaryContainer = Coral30,
    onTertiaryContainer = Coral90,
    background = ObsidianBg,
    onBackground = DarkTextPrimary,
    surface = CharcoalSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = SlateContainer,
    onSurfaceVariant = DarkTextSecondary,
    outline = HairlineDark,
    outlineVariant = Color(0xFF262C36),
)

@Composable
fun ScanShopTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val storeColors = if (darkTheme) {
        StoreBrandColors(
            priceDropSurface = Color(0xFF0D2E20),
            priceDropAccent = Emerald80,
        )
    } else {
        StoreBrandColors()
    }

    CompositionLocalProvider(LocalStoreColors provides storeColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScanShopTypography,
            content = content,
        )
    }
}
