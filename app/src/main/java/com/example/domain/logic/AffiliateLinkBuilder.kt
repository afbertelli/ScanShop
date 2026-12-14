package com.example.domain.logic

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.config.ApiCredentials
import com.example.domain.model.StoreType

object AffiliateLinkBuilder {

    private val allowedHostSuffixes = setOf(
        "mercadolivre.com.br",
        "mercadolibre.com",
        "mercadolibre.com.br",
        "meli.la",
        "shopee.com.br",
        "shope.ee",
        "s.shopee.com.br",
        "aliexpress.com",
        "aliexpress.us",
        "s.click.aliexpress.com",
    )

    fun isSafeStoreUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = parsed.host?.lowercase() ?: return false
        return allowedHostSuffixes.any { suffix ->
            host == suffix || host.endsWith(".$suffix")
        }
    }

    fun normalizeHttpsUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") -> trimmed.replaceFirst("http://", "https://")
            else -> trimmed
        }
    }

    /**
     * Ensures every outbound store link carries ScanShop affiliate attribution
     * while validating URI scheme and allowlisted marketplace domains.
     */
    fun buildAffiliateUrl(
        store: StoreType,
        rawUrl: String,
        apiGeneratedAffiliateUrl: String? = null,
    ): String {
        val preferred = apiGeneratedAffiliateUrl?.takeIf { it.isNotBlank() } ?: rawUrl
        val httpsUrl = normalizeHttpsUrl(preferred)
        if (!isSafeStoreUrl(httpsUrl)) {
            return fallbackStoreHome(store)
        }

        val parsed = Uri.parse(httpsUrl)
        val builder = parsed.buildUpon()
        val existingParams = parsed.queryParameterNames

        when (store) {
            StoreType.MERCADO_LIVRE -> {
                val host = parsed.host?.lowercase().orEmpty()
                if (!host.startsWith("click1.")) {
                    val mattWord = ApiCredentials.mercadoLivreMattWord
                        .takeIf { it.isNotBlank() && !it.startsWith("YOUR_", ignoreCase = true) }
                        ?: "ScanShop"
                    val mattTool = ApiCredentials.mercadoLivreMattTool
                        .takeIf { it.isNotBlank() && !it.startsWith("YOUR_", ignoreCase = true) }
                        ?: ApiCredentials.mercadoLivreAppId
                            .takeIf { it.isNotBlank() && !it.startsWith("YOUR_", ignoreCase = true) }

                    if ("matt_word" !in existingParams) {
                        builder.appendQueryParameter("matt_word", mattWord)
                    }
                    if ("matt_tool" !in existingParams && !mattTool.isNullOrBlank()) {
                        builder.appendQueryParameter("matt_tool", mattTool)
                    }
                    if ("utm_source" !in existingParams) {
                        builder.appendQueryParameter("utm_source", mattWord)
                    }
                }
            }

            StoreType.SHOPEE -> {
                // If Shopee Affiliate API already returned a signed s.shopee.com.br / shope.ee offerLink,
                // keep its signed parameters intact.
                val host = parsed.host?.lowercase().orEmpty()
                val isAlreadySignedOffer = host.contains("s.shopee.com.br") || host.contains("shope.ee")
                if (!isAlreadySignedOffer) {
                    if ("af_siteid" !in existingParams && ApiCredentials.shopeeAppId.isNotBlank() &&
                        !ApiCredentials.shopeeAppId.startsWith("YOUR_")
                    ) {
                        builder.appendQueryParameter("af_siteid", ApiCredentials.shopeeAppId)
                    }
                    if ("sub_id" !in existingParams) {
                        builder.appendQueryParameter("sub_id", "ScanShop")
                    }
                    if ("utm_source" !in existingParams) {
                        builder.appendQueryParameter("utm_source", "ScanShop")
                    }
                }
            }

            StoreType.ALIEXPRESS -> {
                // If AliExpress Portals API returned s.click.aliexpress.com promotion_link, keep it intact.
                val host = parsed.host?.lowercase().orEmpty()
                val isAlreadyPromotionLink = host.contains("s.click.aliexpress.com")
                if (!isAlreadyPromotionLink) {
                    if ("aff_trace_key" !in existingParams) {
                        builder.appendQueryParameter("aff_trace_key", ApiCredentials.aliExpressTrackingId)
                    }
                    if ("utm_source" !in existingParams) {
                        builder.appendQueryParameter("utm_source", ApiCredentials.aliExpressTrackingId)
                    }
                }
            }
        }

        return builder.build().toString()
    }

    private fun fallbackStoreHome(store: StoreType): String = when (store) {
        StoreType.MERCADO_LIVRE -> "https://www.mercadolivre.com.br/?utm_source=ScanShop"
        StoreType.SHOPEE -> "https://shopee.com.br/?utm_source=ScanShop"
        StoreType.ALIEXPRESS -> "https://pt.aliexpress.com/?utm_source=ScanShop"
    }

    fun buildMercadoLivreBrowseUrl(query: String): String {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return "https://www.mercadolivre.com.br/ofertas"
        }
        val slug = java.text.Normalizer.normalize(trimmed.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
            .replace(Regex("\\s+"), "-")
        return if (slug.isBlank()) {
            "https://www.mercadolivre.com.br/ofertas"
        } else {
            "https://lista.mercadolivre.com.br/${Uri.encode(slug)}"
        }
    }

    fun buildDirectSearchUrl(store: StoreType, query: String): String {
        val trimmed = query.trim()
        val rawUrl = when (store) {
            StoreType.MERCADO_LIVRE -> buildMercadoLivreBrowseUrl(trimmed)
            StoreType.SHOPEE -> if (trimmed.isBlank()) {
                "https://shopee.com.br/flash_sale"
            } else {
                "https://shopee.com.br/search?keyword=${Uri.encode(trimmed)}"
            }
            StoreType.ALIEXPRESS -> if (trimmed.isBlank()) {
                "https://pt.aliexpress.com/"
            } else {
                "https://pt.aliexpress.com/wholesale?SearchText=${Uri.encode(trimmed)}"
            }
        }
        return buildAffiliateUrl(store, rawUrl)
    }

    /**
     * Opens the offer directly in the official marketplace app if installed,
     * otherwise falls back cleanly to the default browser.
     */
    fun openInStore(context: Context, store: StoreType, affiliateUrl: String): Boolean {
        val safeUrl = normalizeHttpsUrl(affiliateUrl)
        if (!isSafeStoreUrl(safeUrl)) return false
        val uri = Uri.parse(safeUrl)

        // Try official marketplace app first
        val appIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(store.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canOpenApp = appIntent.resolveActivity(context.packageManager) != null
        if (canOpenApp) {
            return try {
                context.startActivity(appIntent)
                true
            } catch (_: ActivityNotFoundException) {
                openInBrowser(context, uri)
            } catch (_: SecurityException) {
                openInBrowser(context, uri)
            }
        }
        return openInBrowser(context, uri)
    }

    private fun openInBrowser(context: Context, uri: Uri): Boolean {
        val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(browserIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun shareOffer(
        context: Context,
        title: String,
        priceBrl: Double,
        store: StoreType,
        affiliateUrl: String,
    ) {
        val safeUrl = if (isSafeStoreUrl(affiliateUrl)) affiliateUrl else fallbackStoreHome(store)
        val shareText = buildString {
            append(title)
            append("\n")
            if (priceBrl > 0.0) {
                append("Preço no ${store.displayName}: ${CurrencyFormatter.formatBrl(priceBrl)}")
                append("\n")
            }
            append("Confira no ${store.displayName} via ScanShop: $safeUrl")
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, "Compartilhar oferta via").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            // No share target available on device
        } catch (_: SecurityException) {
            // Restricted profile or permission denial
        }
    }

    fun shareCoupon(
        context: Context,
        title: String,
        code: String?,
        discountLabel: String?,
        store: StoreType,
        affiliateUrl: String,
    ) {
        val safeUrl = if (isSafeStoreUrl(affiliateUrl)) affiliateUrl else fallbackStoreHome(store)
        val shareText = buildString {
            append(title)
            if (!discountLabel.isNullOrBlank()) {
                append(" (")
                append(discountLabel)
                append(")")
            }
            append("\n")
            if (!code.isNullOrBlank()) {
                append("Cupom ${store.displayName}: $code\n")
            }
            append("Acesse via ScanShop: $safeUrl")
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, "Compartilhar cupom via").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            // No share target available on device
        } catch (_: SecurityException) {
            // Restricted profile or permission denial
        }
    }
}
