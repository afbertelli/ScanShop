package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.ui.ScanShopApp
import com.example.ui.theme.ScanShopTheme
import com.example.worker.PriceDropNotifier
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as ScanShopApplication
        handleOAuthIntentIfPresent(intent, app)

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as ScanShopApplication
        handleOAuthIntentIfPresent(intent, app)
    }

    private fun handleOAuthIntentIfPresent(intent: Intent?, app: ScanShopApplication) {
        val data = intent?.data ?: return
        lifecycleScope.launch {
            app.container.mercadoLivreAuthManager.handleCallbackUri(data)
        }
    }
}
