package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ui.ScanShopApp
import com.example.ui.theme.ScanShopTheme
import com.example.worker.PriceDropNotifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScanShopApplication
        val openFavorites = intent?.getStringExtra(PriceDropNotifier.EXTRA_OPEN_TAB) ==
            PriceDropNotifier.TAB_FAVORITES

        setContent {
            ScanShopTheme {
                ScanShopApp(
                    container = app.container,
                    openFavoritesOnLaunch = openFavorites,
                )
            }
        }
    }
}
