package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.ui.ScanShopApp
import com.example.ui.theme.ScanShopTheme
import com.example.worker.PriceDropNotifier

class MainActivity : ComponentActivity() {

    private var openFavoritesSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScanShopApplication
        if (isOpenFavoritesIntent(intent)) {
            openFavoritesSignal = 1
        }

        setContent {
            ScanShopTheme {
                ScanShopApp(
                    container = app.container,
                    openFavoritesOnLaunch = openFavoritesSignal > 0,
                    openFavoritesSignal = openFavoritesSignal,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isOpenFavoritesIntent(intent)) {
            openFavoritesSignal += 1
        }
    }

    private fun isOpenFavoritesIntent(intent: Intent?): Boolean =
        intent?.getStringExtra(PriceDropNotifier.EXTRA_OPEN_TAB) == PriceDropNotifier.TAB_FAVORITES
}
