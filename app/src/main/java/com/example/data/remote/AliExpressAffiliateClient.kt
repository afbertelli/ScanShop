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
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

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

        val params = mutableMapOf(
            "method" to "aliexpress.affiliate.hotproduct.query",
            "target_currency" to "BRL",
            "target_language" to "PT",
            "ship_to_country" to "BR",
            "tracking_id" to ApiCredentials.aliExpressTrackingId,
            "page_no" to page.toString(),
            "page_size" to "20",
            "sort" to "LAST_VOLUME_DESC",
        )

        if (category != PromoCategory.ALL) {
            val kw = category.queryKeywords[(page - 1) % category.queryKeywords.size]
            params["keywords"] = kw
        }

        executeProductListCall(
            methodParams = params,
            responseRootKey = "aliexpress_affiliate_hotproduct_query_response",
            page = page,
            priceRange = PriceRangeFilter(),
        )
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
}
