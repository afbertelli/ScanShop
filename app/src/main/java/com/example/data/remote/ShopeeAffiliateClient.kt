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
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.Normalizer
import java.util.Locale

@JsonClass(generateAdapter = true)
data class ShopeeGraphQlRequest(
    @Json(name = "query") val query: String,
    @Json(name = "variables") val variables: Map<String, Any?> = emptyMap(),
)

@JsonClass(generateAdapter = true)
data class ShopeeGraphQlResponse(
    @Json(name = "data") val data: ShopeeOfferData? = null,
    @Json(name = "errors") val errors: List<ShopeeGraphQlError>? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeGraphQlError(
    @Json(name = "message") val message: String? = null,
    @Json(name = "extensions") val extensions: ShopeeGraphQlErrorExtensions? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeGraphQlErrorExtensions(
    @Json(name = "code") val code: Int? = null,
    @Json(name = "message") val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeOfferData(
    @Json(name = "productOfferV2") val productOfferV2: ShopeeOfferConnection? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeOfferConnection(
    @Json(name = "nodes") val nodes: List<ShopeeProductNode> = emptyList(),
    @Json(name = "pageInfo") val pageInfo: ShopeePageInfo? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeePageInfo(
    @Json(name = "page") val page: Int = 1,
    @Json(name = "limit") val limit: Int = 20,
    @Json(name = "hasNextPage") val hasNextPage: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ShopeeProductNode(
    @Json(name = "itemId") val itemId: Long? = null,
    @Json(name = "productName") val productName: String? = null,
    @Json(name = "priceMin") val priceMin: String? = null,
    @Json(name = "priceMax") val priceMax: String? = null,
    @Json(name = "priceDiscountRate") val priceDiscountRate: Int? = null,
    @Json(name = "sales") val sales: Int? = null,
    @Json(name = "ratingStar") val ratingStar: String? = null,
    @Json(name = "imageUrl") val imageUrl: String? = null,
    @Json(name = "productLink") val productLink: String? = null,
    @Json(name = "offerLink") val offerLink: String? = null,
    @Json(name = "shopName") val shopName: String? = null,
)

private data class ShopeeCallOutcome(
    val pageResult: StorePageResult,
    val isTransientError: Boolean,
)

private data class CachedShopeePage(
    val offers: List<ProductOffer>,
    val hasNextPage: Boolean,
    val cachedAtMs: Long,
)

class ShopeeAffiliateClient(
    private val httpClient: OkHttpClient,
    private val moshi: Moshi,
) {
    private val endpoint = "https://open-api.affiliate.shopee.com.br/graphql"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestAdapter = moshi.adapter(ShopeeGraphQlRequest::class.java)
    private val responseAdapter = moshi.adapter(ShopeeGraphQlResponse::class.java)

    // Serialize & pace requests so rapid bursts (Search + Promos + Recovery + Page 2) never trigger [10000]
    private val requestMutex = Mutex()
    private var lastRequestAtMs = 0L

    // Short-TTL in-memory cache to avoid hitting Shopee repeatedly for the same query within 90 seconds
    private val cacheLock = Any()
    private val responseCache = object : LinkedHashMap<String, CachedShopeePage>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedShopeePage>?): Boolean {
            return size > 48
        }
    }

    private val searchGqlQuery = """
        query ProductSearch(${'$'}keyword: String, ${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          productOfferV2(keyword: ${'$'}keyword, sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              itemId
              productName
              priceMin
              priceMax
              priceDiscountRate
              sales
              ratingStar
              imageUrl
              productLink
              offerLink
              shopName
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val promoWithListTypeQuery = """
        query WeeklyPromos(${'$'}listType: Int, ${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          productOfferV2(listType: ${'$'}listType, sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              itemId
              productName
              priceMin
              priceMax
              priceDiscountRate
              sales
              ratingStar
              imageUrl
              productLink
              offerLink
              shopName
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val promoNoListTypeQuery = """
        query WeeklyPromosSimple(${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          productOfferV2(sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              itemId
              productName
              priceMin
              priceMax
              priceDiscountRate
              sales
              ratingStar
              imageUrl
              productLink
              offerLink
              shopName
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    suspend fun search(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int = 20,
    ): StorePageResult = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasShopeeCredentials) {
            return@withContext StorePageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.MissingCredentials,
            )
        }

        val cleanQuery = sanitizeKeyword(query)
        if (cleanQuery.isBlank()) {
            return@withContext StorePageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Empty,
            )
        }

        val safeLimit = pageSize.coerceIn(10, 20)
        // Shopee productOfferV2 sortTypes: 1=Relevance, 2=Sales(most stable), 3=PriceDesc, 4=PriceAsc, 5=CommissionDesc
        val primarySortType = when (sort) {
            SortOption.RELEVANCE -> 1
            SortOption.BEST_SELLERS -> 2
            SortOption.PRICE_DESC -> 3
            SortOption.PRICE_ASC -> 4
        }

        // Build progressive fallback plans to survive Shopee's intermittent [10000]: System Error
        val tokens = cleanQuery.split(" ").filter { it.length >= 2 }
        val twoWordQuery = if (tokens.size >= 3) tokens.take(2).joinToString(" ") else null
        val singleWordQuery = if (tokens.size >= 2) {
            tokens.firstOrNull { it != "smart" && it.length >= 3 } ?: tokens.last()
        } else {
            null
        }

        data class AttemptSpec(
            val keyword: String,
            val sortType: Int,
            val limit: Int,
            val delayBeforeMs: Long,
        )

        val attempts = buildList {
            add(AttemptSpec(cleanQuery, primarySortType, safeLimit, 0L))
            // Fallback 1: switch to the most stable sortType (5 for PRICE_DESC to preserve high-value items; 2 otherwise)
            val stableSort = when (primarySortType) {
                3 -> 5
                2 -> 5
                else -> 2
            }
            add(AttemptSpec(cleanQuery, stableSort, safeLimit.coerceAtMost(15), 450L))
            // Fallback 2: if still failing, try sales sort (2) with smaller limit (12) and/or shorter keyword
            val secondKeyword = twoWordQuery ?: cleanQuery
            add(AttemptSpec(secondKeyword, 2, 12, 750L))
            // Fallback 3: core single token with sortType=2 & limit=12 (recovers 2-word phrases that trigger [10000])
            if (singleWordQuery != null && singleWordQuery != secondKeyword) {
                add(AttemptSpec(singleWordQuery, 2, 12, 900L))
            }
        }

        var lastOutcome: ShopeeCallOutcome? = null
        for (attempt in attempts) {
            if (attempt.delayBeforeMs > 0L) {
                delay(attempt.delayBeforeMs)
            }
            val cacheKey = "search|${attempt.keyword}|${attempt.sortType}|$page|${attempt.limit}"
            getCachedPage(cacheKey, page, priceRange)?.let { cached ->
                return@withContext cached
            }

            val outcome = executeOfferQuery(
                gqlQuery = searchGqlQuery,
                variables = mapOf(
                    "keyword" to attempt.keyword,
                    "sortType" to attempt.sortType,
                    "page" to page,
                    "limit" to attempt.limit,
                ),
                page = page,
                priceRange = priceRange,
                cacheKey = cacheKey,
            )
            lastOutcome = outcome
            if (!outcome.isTransientError) {
                return@withContext outcome.pageResult
            }
        }

        lastOutcome?.pageResult ?: StorePageResult(
            store = StoreType.SHOPEE,
            items = emptyList(),
            page = page,
            hasNextPage = false,
            error = StoreError.Network(UNSTABLE_MESSAGE),
        )
    }

    /**
     * When page 1 of a keyword search is saturated with cheap accessories (e.g., R$ 15 cases for "Galaxy S24"),
     * queries with PRICE_DESC (falling back to COMMISSION_DESC on [10000]) to surface full-priced main products.
     */
    suspend fun searchHighValueRecovery(
        query: String,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int = 15,
    ): StorePageResult = search(
        query = query,
        sort = SortOption.PRICE_DESC,
        priceRange = priceRange,
        page = page,
        pageSize = pageSize.coerceIn(10, 15),
    )

    suspend fun fetchWeeklyPromotions(
        category: PromoCategory,
        page: Int,
    ): StorePageResult = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasShopeeCredentials) {
            return@withContext StorePageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.MissingCredentials,
            )
        }

        val keyword = if (category == PromoCategory.ALL) {
            null
        } else {
            val list = category.queryKeywords
            list[(page - 1) % list.size]
        }

        if (keyword == null) {
            val promoAttempts = listOf(
                Triple(promoWithListTypeQuery, mapOf("listType" to 1, "sortType" to 5, "page" to page, "limit" to 20), "promo|lt1|s5|$page"),
                Triple(promoWithListTypeQuery, mapOf("listType" to 0, "sortType" to 2, "page" to page, "limit" to 15), "promo|lt0|s2|$page"),
                Triple(promoNoListTypeQuery, mapOf("sortType" to 2, "page" to page, "limit" to 15), "promo|nolt|s2|$page"),
            )

            var lastOutcome: ShopeeCallOutcome? = null
            for ((index, spec) in promoAttempts.withIndex()) {
                if (index > 0) delay(500L * index)
                val (gql, vars, cacheKey) = spec
                getCachedPage(cacheKey, page, PriceRangeFilter())?.let { return@withContext it }

                val outcome = executeOfferQuery(
                    gqlQuery = gql,
                    variables = vars,
                    page = page,
                    priceRange = PriceRangeFilter(),
                    cacheKey = cacheKey,
                )
                lastOutcome = outcome
                if (outcome.pageResult.items.isNotEmpty()) {
                    return@withContext outcome.pageResult
                }
                if (!outcome.isTransientError && outcome.pageResult.error !is StoreError.Empty) {
                    break
                }
            }

            // Final fallback for ALL promos: query a broad popular keyword so the carousel never stays empty on [10000]
            val fallbackKeyword = PromoCategory.ALL.queryKeywords[(page - 1) % PromoCategory.ALL.queryKeywords.size]
            val kwResult = search(
                query = fallbackKeyword,
                sort = SortOption.BEST_SELLERS,
                priceRange = PriceRangeFilter(),
                page = page,
                pageSize = 15,
            )
            if (kwResult.items.isNotEmpty()) {
                return@withContext kwResult
            }
            return@withContext lastOutcome?.pageResult ?: kwResult
        } else {
            return@withContext search(
                query = keyword,
                sort = SortOption.BEST_SELLERS,
                priceRange = PriceRangeFilter(),
                page = page,
                pageSize = 18,
            )
        }
    }

    suspend fun fetchCurrentPrice(externalId: String): Double? = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasShopeeCredentials) return@withContext null
        val numericId = externalId.toLongOrNull() ?: return@withContext null
        val gqlQuery = """
            query ItemLookup(${'$'}itemId: Int64) {
              productOfferV2(itemId: ${'$'}itemId, limit: 1) {
                nodes {
                  itemId
                  priceMin
                }
              }
            }
        """.trimIndent()

        val first = executeOfferQuery(
            gqlQuery = gqlQuery,
            variables = mapOf("itemId" to numericId),
            page = 1,
            priceRange = PriceRangeFilter(),
            cacheKey = null,
        )
        if (first.pageResult.items.isNotEmpty()) {
            return@withContext first.pageResult.items.firstOrNull()?.priceBrl
        }
        if (first.isTransientError) {
            delay(650L)
            val retry = executeOfferQuery(
                gqlQuery = gqlQuery,
                variables = mapOf("itemId" to numericId),
                page = 1,
                priceRange = PriceRangeFilter(),
                cacheKey = null,
            )
            return@withContext retry.pageResult.items.firstOrNull()?.priceBrl
        }
        null
    }

    private suspend fun executeOfferQuery(
        gqlQuery: String,
        variables: Map<String, Any?>,
        page: Int,
        priceRange: PriceRangeFilter,
        cacheKey: String?,
    ): ShopeeCallOutcome = requestMutex.withLock {
        val elapsed = System.currentTimeMillis() - lastRequestAtMs
        if (lastRequestAtMs > 0L && elapsed < MIN_REQUEST_INTERVAL_MS) {
            delay(MIN_REQUEST_INTERVAL_MS - elapsed)
        }
        lastRequestAtMs = System.currentTimeMillis()

        try {
            val payload = requestAdapter.toJson(ShopeeGraphQlRequest(query = gqlQuery, variables = variables))
            val timestampSec = System.currentTimeMillis() / 1000L
            val authHeader = SignatureUtils.buildShopeeAuthHeader(
                appId = ApiCredentials.shopeeAppId,
                appSecret = ApiCredentials.shopeeAppSecret,
                timestampSeconds = timestampSec,
                jsonPayload = payload,
            )

            val request = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody(jsonMediaType))
                .header("Authorization", authHeader)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                if (!response.isSuccessful) {
                    val isTransientHttp = code == 429 || code in 500..599
                    return@withLock ShopeeCallOutcome(
                        pageResult = StorePageResult(
                            store = StoreType.SHOPEE,
                            items = emptyList(),
                            page = page,
                            hasNextPage = false,
                            error = StoreError.Network(
                                if (isTransientHttp) UNSTABLE_MESSAGE else "Shopee retornou erro HTTP $code.",
                            ),
                        ),
                        isTransientError = isTransientHttp,
                    )
                }

                val body = response.body?.string() ?: return@withLock ShopeeCallOutcome(
                    pageResult = StorePageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(UNSTABLE_MESSAGE),
                    ),
                    isTransientError = true,
                )

                val parsed = responseAdapter.fromJson(body)
                val connection = parsed?.data?.productOfferV2
                val rawOffers = connection?.nodes.orEmpty().mapNotNull { it.toProductOffer() }
                val firstError = parsed?.errors?.firstOrNull()
                val errMsg = firstError?.message ?: firstError?.extensions?.message
                val errCode = firstError?.extensions?.code

                // Detect Shopee GraphQL [10000] System Error / rate limit even when data.productOfferV2 is an empty node list
                if (rawOffers.isEmpty() && (errMsg != null || errCode != null)) {
                    val transient = isShopeeTransientGraphQlError(errCode, errMsg)
                    return@withLock ShopeeCallOutcome(
                        pageResult = StorePageResult(
                            store = StoreType.SHOPEE,
                            items = emptyList(),
                            page = page,
                            hasNextPage = false,
                            error = StoreError.Network(
                                if (transient) UNSTABLE_MESSAGE else "Não foi possível consultar a Shopee agora. Tente novamente.",
                            ),
                        ),
                        isTransientError = transient,
                    )
                }

                val hasNext = connection?.pageInfo?.hasNextPage == true && rawOffers.isNotEmpty()
                if (cacheKey != null && rawOffers.isNotEmpty()) {
                    putCachedPage(cacheKey, rawOffers, hasNext)
                }

                val filtered = applyPriceRange(rawOffers, priceRange)
                ShopeeCallOutcome(
                    pageResult = StorePageResult(
                        store = StoreType.SHOPEE,
                        items = filtered,
                        page = page,
                        hasNextPage = hasNext && filtered.isNotEmpty(),
                        error = if (filtered.isEmpty() && page == 1) StoreError.Empty else null,
                    ),
                    isTransientError = false,
                )
            }
        } catch (_: IOException) {
            ShopeeCallOutcome(
                pageResult = StorePageResult(
                    store = StoreType.SHOPEE,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network("Erro de conexão com a Shopee."),
                ),
                isTransientError = true,
            )
        } catch (_: Exception) {
            ShopeeCallOutcome(
                pageResult = StorePageResult(
                    store = StoreType.SHOPEE,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network(UNSTABLE_MESSAGE),
                ),
                isTransientError = true,
            )
        }
    }

    private fun isShopeeTransientGraphQlError(code: Int?, message: String?): Boolean {
        if (code in setOf(10000, 10030, 10035, 11001)) return true
        val msg = message.orEmpty()
        return msg.contains("10000") ||
            msg.contains("10030") ||
            msg.contains("System Error", ignoreCase = true) ||
            msg.contains("Too Many Requests", ignoreCase = true) ||
            msg.contains("Rate limit", ignoreCase = true) ||
            msg.contains("timeout", ignoreCase = true) ||
            msg.contains("busy", ignoreCase = true)
    }

    private fun sanitizeKeyword(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(Locale.forLanguageTag("pt-BR")), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(48)
    }

    private fun getCachedPage(
        cacheKey: String,
        page: Int,
        priceRange: PriceRangeFilter,
    ): StorePageResult? {
        val entry = synchronized(cacheLock) {
            val found = responseCache[cacheKey] ?: return@synchronized null
            if (System.currentTimeMillis() - found.cachedAtMs > CACHE_TTL_MS) {
                responseCache.remove(cacheKey)
                null
            } else {
                found
            }
        } ?: return null

        val filtered = applyPriceRange(entry.offers, priceRange)
        return StorePageResult(
            store = StoreType.SHOPEE,
            items = filtered,
            page = page,
            hasNextPage = entry.hasNextPage && filtered.isNotEmpty(),
            error = if (filtered.isEmpty() && page == 1) StoreError.Empty else null,
        )
    }

    private fun putCachedPage(
        cacheKey: String,
        offers: List<ProductOffer>,
        hasNextPage: Boolean,
    ) {
        synchronized(cacheLock) {
            responseCache[cacheKey] = CachedShopeePage(
                offers = offers,
                hasNextPage = hasNextPage,
                cachedAtMs = System.currentTimeMillis(),
            )
        }
    }

    private fun applyPriceRange(
        offers: List<ProductOffer>,
        priceRange: PriceRangeFilter,
    ): List<ProductOffer> = offers.filter { offer ->
        val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
        val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
        minOk && maxOk
    }

    private fun ShopeeProductNode.toProductOffer(): ProductOffer? {
        val idVal = itemId ?: return null
        val name = productName?.takeIf { it.isNotBlank() } ?: return null
        val price = priceMin?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
        val discount = priceDiscountRate?.takeIf { it in 1..95 }
        val originalPrice = if (discount != null) {
            price / (1.0 - discount / 100.0)
        } else {
            priceMax?.toDoubleOrNull()?.takeIf { it > price }
        }
        val raw = productLink ?: offerLink ?: return null
        val aff = AffiliateLinkBuilder.buildAffiliateUrl(
            store = StoreType.SHOPEE,
            rawUrl = raw,
            apiGeneratedAffiliateUrl = offerLink,
        )

        return ProductOffer(
            id = "${StoreType.SHOPEE.id}_$idVal",
            externalId = idVal.toString(),
            store = StoreType.SHOPEE,
            title = name.trim(),
            priceBrl = price,
            originalPriceBrl = originalPrice,
            imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(imageUrl.orEmpty()),
            rawUrl = raw,
            affiliateUrl = aff,
            sellerName = shopName,
            freeShipping = false,
            soldCount = sales,
            rating = ratingStar?.toDoubleOrNull(),
        )
    }

    companion object {
        private const val MIN_REQUEST_INTERVAL_MS = 550L
        private const val CACHE_TTL_MS = 90_000L
        private const val UNSTABLE_MESSAGE =
            "A Shopee está temporariamente instável. Toque em Tentar novamente em instantes."
    }
}
