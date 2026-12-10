package com.example.data.config

import com.example.BuildConfig

object ApiCredentials {

    private fun String.isConfigured(): Boolean {
        val trimmed = trim()
        return trimmed.isNotEmpty() && !trimmed.startsWith("YOUR_", ignoreCase = true)
    }

    val aliExpressAppKey: String
        get() = BuildConfig.ALIEXPRESS_APP_KEY.trim()

    val aliExpressAppSecret: String
        get() = BuildConfig.ALIEXPRESS_APP_SECRET.trim()

    val aliExpressTrackingId: String
        get() = BuildConfig.ALIEXPRESS_TRACKING_ID.trim().ifEmpty { "ScanShop" }

    val shopeeAppId: String
        get() = BuildConfig.SHOPEE_APP_ID.trim()

    val shopeeAppSecret: String
        get() = BuildConfig.SHOPEE_APP_SECRET.trim()

    val mercadoLivreAppId: String
        get() = BuildConfig.ML_APP_ID.trim()

    val mercadoLivreClientSecret: String
        get() = BuildConfig.ML_CLIENT_SECRET.trim()

    val mercadoLivreMattTool: String
        get() = BuildConfig.ML_MATT_TOOL.trim()

    val mercadoLivreMattWord: String
        get() = BuildConfig.ML_MATT_WORD.trim()

    val hasAliExpressCredentials: Boolean
        get() = aliExpressAppKey.isConfigured() && aliExpressAppSecret.isConfigured()

    val hasShopeeCredentials: Boolean
        get() = shopeeAppId.isConfigured() && shopeeAppSecret.isConfigured()

    val hasMercadoLivreCredentials: Boolean
        get() = mercadoLivreAppId.isConfigured() && mercadoLivreClientSecret.isConfigured()

    val hasMercadoLivreAffiliateConfig: Boolean
        get() = mercadoLivreMattTool.isConfigured() && mercadoLivreMattWord.isConfigured()
}
