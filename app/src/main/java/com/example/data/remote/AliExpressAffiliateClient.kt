package com.example.data.remote

import com.example.data.config.ApiCredentials
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.ProductOffer
import com.example.domain.model.PromoCategory
import com.example.domain.model.SortOption
import com.example.domain.model.StoreError
import com.example.domain.model.StorePageResult
import com.example.domain.model.StoreType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.Normalizer
import java.util.Locale

class AliExpressAffiliateClient(
    private val httpClient: OkHttpClient,
) {
    private val endpoint = "https://api-sg.aliexpress.com/sync"

    suspend fun search(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int = 40,
        effectiveMinPriceBrl: Double? = null,
    ): StorePageResult = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasAliExpressCredentials) {
            return@withContext StorePageResult(
                store = StoreType.ALIEXPRESS,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.MissingCredentials,
            )
        }

        val aliSort = when (sort) {
            SortOption.RELEVANCE -> "LAST_VOLUME_DESC"
            SortOption.BEST_SELLERS -> "LAST_VOLUME_DESC"
            SortOption.PRICE_ASC -> "SALE_PRICE_ASC"
            SortOption.PRICE_DESC -> "SALE_PRICE_DESC"
        }

        val params = mutableMapOf(
            "method" to "aliexpress.affiliate.product.query",
            "keywords" to query,
            "target_currency" to "BRL",
            "target_language" to "PT",
            "ship_to_country" to "BR",
            "tracking_id" to ApiCredentials.aliExpressTrackingId,
            "page_no" to page.toString(),
            "page_size" to pageSize.toString(),
            "sort" to aliSort,
        )

        val userMin = priceRange.minBrl
        val softServerMin = if (userMin != null) {
            userMin
        } else {
            // AliExpress min_sale_price may be interpreted in USD cents on some gateways;
            // scale smart floors conservatively (~25%) to skip R$ 5-40 cables/cases without hiding real electronics.
            effectiveMinPriceBrl?.let { (it * 0.25).coerceAtLeast(25.0) }
        }
        softServerMin?.let { min ->
            params["min_sale_price"] = (min * 100).toLong().toString()
        }
        priceRange.maxBrl?.let { max ->
            params["max_sale_price"] = (max * 100).toLong().toString()
        }

        val firstAttempt = executeProductListCall(
            methodParams = params,
            responseRootKey = "aliexpress_affiliate_product_query_response",
            page = page,
            priceRange = priceRange,
        )

        // If the soft server min_sale_price yielded 0 items, retry cleanly without min_sale_price
        // and let local BRL filtering evaluate exact target_sale_price values.
        if (firstAttempt.items.isEmpty() && userMin == null && softServerMin != null && page == 1) {
            val unrestrictedParams = HashMap(params).apply { remove("min_sale_price") }
            val fallback = executeProductListCall(
                methodParams = unrestrictedParams,
                responseRootKey = "aliexpress_affiliate_product_query_response",
                page = page,
                priceRange = priceRange,
            )
            if (fallback.items.isNotEmpty()) {
                return@withContext fallback
            }
        }

        firstAttempt
    }

    suspend fun searchHighValueRecovery(
        query: String,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int = 40,
        effectiveMinPriceBrl: Double? = null,
    ): StorePageResult = search(
        query = query,
        sort = SortOption.PRICE_DESC,
        priceRange = priceRange,
        page = page,
        pageSize = pageSize,
        effectiveMinPriceBrl = effectiveMinPriceBrl,
    )

    suspend fun fetchWeeklyPromotions(
        category: PromoCategory,
        page: Int,
    ): StorePageResult = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasAliExpressCredentials) {
            return@withContext StorePageResult(
                store = StoreType.ALIEXPRESS,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.MissingCredentials,
            )
        }

        val keywordPool = promoKeywordsFor(category)
        val batchQueries: List<Pair<String, Int>> = if (category == PromoCategory.ALL) {
            // Pick 3 distinct product niches per page in parallel so the carousel is rich & varied
            val start = ((page - 1) * 3) % keywordPool.size
            val apiPage = ((page - 1) * 3) / keywordPool.size + 1
            List(3) { offset -> keywordPool[(start + offset) % keywordPool.size] to apiPage }
        } else if (page == 1 && keywordPool.size >= 2) {
            listOf(keywordPool[0] to 1, keywordPool[1] to 1)
        } else {
            val idx = (page - 1) % keywordPool.size
            val apiPage = ((page - 1) / keywordPool.size) + 1
            listOf(keywordPool[idx] to apiPage)
        }

        val perQuerySize = if (batchQueries.size >= 3) 18 else 26
        val batches = coroutineScope {
            batchQueries.map { (kw, apiPage) ->
                async { fetchCuratedPromoBatch(keyword = kw, apiPage = apiPage, pageSize = perQuerySize) }
            }.awaitAll()
        }

        val filteredBatches = batches.map { batch ->
            val nonAccessories = batch.items.filter { !isPromoCaseOrTrivialAccessory(it.title) }
            val solidValue = nonAccessories.filter { it.priceBrl >= MIN_PREFERRED_PROMO_PRICE_BRL }
            if (solidValue.size >= 4) solidValue else nonAccessories
        }

        // Round-robin interleave so every slot shows a different product type
        val merged = LinkedHashMap<String, ProductOffer>()
        val maxLen = filteredBatches.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxLen) {
            for (batch in filteredBatches) {
                batch.getOrNull(idx)?.let { offer ->
                    merged.putIfAbsent(offer.id, offer)
                }
            }
        }

        val items = merged.values.toList()
        val firstError = batches.firstNotNullOfOrNull { it.error }
        StorePageResult(
            store = StoreType.ALIEXPRESS,
            items = items,
            page = page,
            hasNextPage = items.isNotEmpty() && page < 10,
            error = if (items.isEmpty() && page == 1) firstError ?: StoreError.Empty else null,
        )
    }

    private fun fetchCuratedPromoBatch(
        keyword: String,
        apiPage: Int,
        pageSize: Int,
    ): StorePageResult {
        val hotParams = mutableMapOf(
            "method" to "aliexpress.affiliate.hotproduct.query",
            "keywords" to keyword,
            "target_currency" to "BRL",
            "target_language" to "PT",
            "ship_to_country" to "BR",
            "tracking_id" to ApiCredentials.aliExpressTrackingId,
            "page_no" to apiPage.toString(),
            "page_size" to pageSize.toString(),
            "sort" to "LAST_VOLUME_DESC",
        )
        val hotResult = executeProductListCall(
            methodParams = hotParams,
            responseRootKey = "aliexpress_affiliate_hotproduct_query_response",
            page = apiPage,
            priceRange = PriceRangeFilter(),
        )
        val goodHotCount = hotResult.items.count { !isPromoCaseOrTrivialAccessory(it.title) }
        if (goodHotCount >= 5) return hotResult

        // Fallback to product.query if hotproduct.query returned few non-accessory matches
        val prodParams = mutableMapOf(
            "method" to "aliexpress.affiliate.product.query",
            "keywords" to keyword,
            "target_currency" to "BRL",
            "target_language" to "PT",
            "ship_to_country" to "BR",
            "tracking_id" to ApiCredentials.aliExpressTrackingId,
            "page_no" to apiPage.toString(),
            "page_size" to pageSize.toString(),
            "sort" to "LAST_VOLUME_DESC",
        )
        val prodResult = executeProductListCall(
            methodParams = prodParams,
            responseRootKey = "aliexpress_affiliate_product_query_response",
            page = apiPage,
            priceRange = PriceRangeFilter(),
        )
        return if (prodResult.items.size > hotResult.items.size) prodResult else hotResult
    }

    suspend fun fetchCurrentPrice(externalId: String): Double? = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasAliExpressCredentials) return@withContext null
        val params = mutableMapOf(
            "method" to "aliexpress.affiliate.productdetail.get",
            "product_ids" to externalId,
            "target_currency" to "BRL",
            "target_language" to "PT",
            "country" to "BR",
            "tracking_id" to ApiCredentials.aliExpressTrackingId,
        )
        val result = executeProductListCall(
            methodParams = params,
            responseRootKey = "aliexpress_affiliate_productdetail_get_response",
            page = 1,
            priceRange = PriceRangeFilter(),
        )
        result.items.firstOrNull()?.priceBrl
    }

    private fun executeProductListCall(
        methodParams: Map<String, String>,
        responseRootKey: String,
        page: Int,
        priceRange: PriceRangeFilter,
    ): StorePageResult {
        return try {
            val allParams = LinkedHashMap<String, String>()
            allParams["app_key"] = ApiCredentials.aliExpressAppKey
            allParams["timestamp"] = System.currentTimeMillis().toString()
            allParams["sign_method"] = "sha256"
            allParams["v"] = "2.0"
            allParams["format"] = "json"
            allParams.putAll(methodParams)

            val signature = SignatureUtils.signAliExpressParams(allParams, ApiCredentials.aliExpressAppSecret)
            allParams["sign"] = signature

            val formBuilder = FormBody.Builder()
            allParams.forEach { (k, v) -> formBuilder.add(k, v) }

            val request = Request.Builder()
                .url(endpoint)
                .post(formBuilder.build())
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return StorePageResult(
                        store = StoreType.ALIEXPRESS,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network("AliExpress retornou HTTP ${response.code}."),
                    )
                }

                val body = response.body?.string() ?: return StorePageResult(
                    store = StoreType.ALIEXPRESS,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network("Resposta vazia do AliExpress."),
                )

                val root = JSONObject(body)
                if (root.has("error_response")) {
                    val errMsg = root.optJSONObject("error_response")?.optString("msg")
                        ?: "Erro de autenticação na API AliExpress."
                    return StorePageResult(
                        store = StoreType.ALIEXPRESS,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(errMsg),
                    )
                }

                val respObj = root.optJSONObject(responseRootKey)
                    ?.optJSONObject("resp_result")
                val resultObj = respObj?.optJSONObject("result")
                val productsArray = resultObj
                    ?.optJSONObject("products")
                    ?.optJSONArray("product")
                    ?: JSONArray()

                val offers = mutableListOf<ProductOffer>()
                for (i in 0 until productsArray.length()) {
                    val item = productsArray.optJSONObject(i) ?: continue
                    parseProduct(item)?.let { offer ->
                        val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
                        val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
                        if (minOk && maxOk) {
                            offers.add(offer)
                        }
                    }
                }

                val totalRecords = resultObj?.optInt("total_record_count", 0) ?: 0
                val hasNext = offers.isNotEmpty() && (totalRecords == 0 || page * 20 < totalRecords)

                StorePageResult(
                    store = StoreType.ALIEXPRESS,
                    items = offers,
                    page = page,
                    hasNextPage = hasNext,
                    error = if (offers.isEmpty() && page == 1) StoreError.Empty else null,
                )
            }
        } catch (_: IOException) {
            StorePageResult(
                store = StoreType.ALIEXPRESS,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com o AliExpress."),
            )
        } catch (_: Exception) {
            StorePageResult(
                store = StoreType.ALIEXPRESS,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Falha ao consultar o AliExpress."),
            )
        }
    }

    private fun parseProduct(json: JSONObject): ProductOffer? {
        val productId = json.optString("product_id").ifBlank { return null }
        val title = json.optString("product_title").trim().ifBlank { return null }
        val salePrice = json.optString("target_sale_price").toDoubleOrNull()
            ?: json.optString("app_sale_price").toDoubleOrNull()
            ?: return null
        if (salePrice <= 0.0) return null

        val origPrice = json.optString("target_original_price").toDoubleOrNull()
            ?.takeIf { it > salePrice }
        val imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(json.optString("product_main_image_url"))
        val rawUrl = json.optString("product_detail_url").ifBlank {
            "https://pt.aliexpress.com/item/$productId.html"
        }
        val promoLink = json.optString("promotion_link").takeIf { it.isNotBlank() }
        val affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(
            store = StoreType.ALIEXPRESS,
            rawUrl = rawUrl,
            apiGeneratedAffiliateUrl = promoLink,
        )
        val sold = json.optInt("lastest_volume", -1).takeIf { it >= 0 }
        val evalStr = json.optString("evaluate_rate").replace("%", "").trim()
        val rating = evalStr.toDoubleOrNull()?.let { (it / 20.0).coerceIn(0.0, 5.0) }

        return ProductOffer(
            id = "${StoreType.ALIEXPRESS.id}_$productId",
            externalId = productId,
            store = StoreType.ALIEXPRESS,
            title = title,
            priceBrl = salePrice,
            originalPriceBrl = origPrice,
            imageUrl = imageUrl,
            rawUrl = rawUrl,
            affiliateUrl = affiliateUrl,
            sellerName = json.optString("shop_name").takeIf { it.isNotBlank() },
            freeShipping = false,
            soldCount = sold,
            rating = rating,
        )
    }

    companion object {
        private const val MIN_PREFERRED_PROMO_PRICE_BRL = 30.0

        private val ACCESSORY_PHRASES = listOf(
            "phone case", "silicone case", "tpu case", "leather case", "clear case",
            "shockproof case", "magnetic case", "magsafe case", "bumper case",
            "back cover", "flip cover", "protective cover", "protective case",
            "capa de celular", "capa para celular", "capa para iphone", "capa iphone",
            "capa para samsung", "capa para xiaomi", "capa para redmi", "capa para motorola",
            "capa silicone", "capa transparente", "capa magnetica", "capa anti impacto",
            "capa anti-impacto", "capa protetora", "capa tpu", "capinha",
            "screen protector", "tempered glass", "hydrogel film", "lens protector",
            "camera lens", "vidro temperado", "pelicula de vidro", "pelicula hidrogel",
            "pelicula 3d", "protetor de tela", "protetor de lente", "protetor de camera",
            "watch band", "watch strap", "pulseira para", "pulseira de reposicao",
            "usb cable", "charging cable", "data cable", "cabo usb", "cabo tipo c",
            "cabo carregador", "cabo lightning", "phone holder", "suporte para celular",
            "suporte de celular", "earpads", "ear cushions", "almofada de reposicao",
            "adesivo", "sticker", "chaveiro", "keychain", "lanyard", "cordao para celular",
        )

        private val ACCESSORY_WORD_REGEX = Regex(
            """\b(?:capinhas?|peliculas?|bumper|magsafe\s+case|popsocket|temperado|hidrogel|hydrogel)\b""",
        )

        private val LEADING_ACCESSORY_REGEX = Regex(
            """^(?:capa|capinha|case|cover|pelicula|vidro|protetor|pulseira|correia|strap|band|cabo|cable|adesivo|chaveiro|suporte\s+para\s+celular)\b""",
        )

        private val PHONE_COMPAT_CASE_REGEX = Regex(
            """\b(?:capa|case|cover|shell|silicone|tpu|bumper)\b.*\b(?:iphone|samsung|galaxy|xiaomi|redmi|poco|motorola|realme|huawei|honor|pixel|oneplus)\b""",
        )

        private val MAIN_PRODUCT_OVERRIDE_REGEX = Regex(
            """^(?:smartwatch|relogio|fone|headset|mouse|teclado|projetor|parafusadeira|furadeira|ssd|caixa\s+de\s+som|aspirador|tablet|microfone|camera|power\s+bank|lanterna|multimetro|nivel\s+laser)\b""",
        )

        internal fun promoKeywordsFor(category: PromoCategory): List<String> = when (category) {
            PromoCategory.ALL -> listOf(
                "fone bluetooth",
                "smartwatch",
                "mouse gamer",
                "projetor portatil",
                "parafusadeira",
                "caixa de som bluetooth",
                "teclado mecanico",
                "ssd nvme",
                "aspirador portatil",
            )
            PromoCategory.ELECTRONICS -> listOf(
                "smartwatch",
                "projetor portatil",
                "power bank",
                "camera seguranca wifi",
            )
            PromoCategory.HOME -> listOf(
                "aspirador portatil",
                "umidificador",
                "luminaria led",
                "cafeteira portatil",
            )
            PromoCategory.COMPUTING -> listOf(
                "mouse gamer",
                "teclado mecanico",
                "ssd nvme",
                "hub usb c",
            )
            PromoCategory.AUDIO -> listOf(
                "fone bluetooth",
                "caixa de som bluetooth",
                "headset gamer",
                "microfone condensador",
            )
            PromoCategory.TOOLS -> listOf(
                "parafusadeira",
                "multimetro digital",
                "nivel laser",
                "kit chaves precisao",
            )
            PromoCategory.SPORTS -> listOf(
                "relogio esportivo",
                "lanterna led recarregavel",
                "bomba pneu portatil",
                "oculos ciclismo",
            )
        }

        internal fun isPromoCaseOrTrivialAccessory(title: String): Boolean {
            val normalized = Normalizer.normalize(title.lowercase(Locale.forLanguageTag("pt-BR")), Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .replace(Regex("[^a-z0-9\\s-]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normalized.isBlank()) return true

            // Real main devices (e.g. "Smartwatch Amazfit com Pulseira Silicone") are allowed
            // unless explicitly titled as a case/cover/protector
            if (LEADING_ACCESSORY_REGEX.containsMatchIn(normalized)) return true
            if (ACCESSORY_WORD_REGEX.containsMatchIn(normalized)) return true
            if (PHONE_COMPAT_CASE_REGEX.containsMatchIn(normalized)) return true

            if (MAIN_PRODUCT_OVERRIDE_REGEX.containsMatchIn(normalized)) {
                return false
            }

            return ACCESSORY_PHRASES.any { phrase -> normalized.contains(phrase) }
        }
    }
}
