package com.example.data.remote

import com.example.data.config.ApiCredentials
import com.example.domain.logic.AffiliateLinkBuilder
import com.example.domain.model.CouponOffer
import com.example.domain.model.CouponPageResult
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
import kotlinx.coroutines.CancellationException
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
import java.text.SimpleDateFormat
import java.util.Date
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
    @Json(name = "shopeeOfferV2") val shopeeOfferV2: ShopeeCampaignConnection? = null,
    @Json(name = "shopOfferV2") val shopOfferV2: ShopeeShopOfferConnection? = null,
    @Json(name = "generateShortLink") val generateShortLink: ShopeeShortLinkResult? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeShortLinkResult(
    @Json(name = "shortLink") val shortLink: String? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeShopOfferConnection(
    @Json(name = "nodes") val nodes: List<ShopeeShopOfferNode> = emptyList(),
    @Json(name = "pageInfo") val pageInfo: ShopeePageInfo? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeShopOfferNode(
    @Json(name = "shopId") val shopId: Long? = null,
    @Json(name = "shopName") val shopName: String? = null,
    @Json(name = "imageUrl") val imageUrl: String? = null,
    @Json(name = "offerLink") val offerLink: String? = null,
    @Json(name = "originalLink") val originalLink: String? = null,
    @Json(name = "shopType") val shopType: List<Int>? = null,
    @Json(name = "ratingStar") val ratingStar: String? = null,
    @Json(name = "periodStartTime") val periodStartTime: Long? = null,
    @Json(name = "periodEndTime") val periodEndTime: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeCampaignConnection(
    @Json(name = "nodes") val nodes: List<ShopeeCampaignNode> = emptyList(),
    @Json(name = "pageInfo") val pageInfo: ShopeePageInfo? = null,
)

@JsonClass(generateAdapter = true)
data class ShopeeCampaignNode(
    @Json(name = "offerName") val offerName: String? = null,
    @Json(name = "commissionRate") val commissionRate: String? = null,
    @Json(name = "imageUrl") val imageUrl: String? = null,
    @Json(name = "offerLink") val offerLink: String? = null,
    @Json(name = "originalLink") val originalLink: String? = null,
    @Json(name = "offerType") val offerType: Int? = null,
    @Json(name = "categoryId") val categoryId: Long? = null,
    @Json(name = "collectionId") val collectionId: Long? = null,
    @Json(name = "periodStartTime") val periodStartTime: Long? = null,
    @Json(name = "periodEndTime") val periodEndTime: Long? = null,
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
    private val couponCache = object : LinkedHashMap<String, Pair<CouponPageResult, Long>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<CouponPageResult, Long>>?): Boolean {
            return size > 16
        }
    }
    private val shortLinkCache = object : LinkedHashMap<String, Pair<String, Long>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Long>>?): Boolean {
            return size > 32
        }
    }

    private val shopeeOfferAllGqlQuery = """
        query ShopeeCampaignOffers(${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          shopeeOfferV2(sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              offerName
              imageUrl
              offerLink
              originalLink
              offerType
              categoryId
              collectionId
              periodStartTime
              periodEndTime
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val shopeeOfferKeywordGqlQuery = """
        query ShopeeCampaignSearch(${'$'}keyword: String, ${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          shopeeOfferV2(keyword: ${'$'}keyword, sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              offerName
              imageUrl
              offerLink
              originalLink
              offerType
              categoryId
              collectionId
              periodStartTime
              periodEndTime
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val shopOfferAllGqlQuery = """
        query ShopeeOfficialStores(${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          shopOfferV2(shopType: [1, 2, 4], sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              shopId
              shopName
              imageUrl
              offerLink
              originalLink
              shopType
              ratingStar
              periodStartTime
              periodEndTime
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val shopOfferKeywordGqlQuery = """
        query ShopeeOfficialStoreSearch(${'$'}keyword: String, ${'$'}sortType: Int, ${'$'}page: Int, ${'$'}limit: Int) {
          shopOfferV2(keyword: ${'$'}keyword, sortType: ${'$'}sortType, page: ${'$'}page, limit: ${'$'}limit) {
            nodes {
              shopId
              shopName
              imageUrl
              offerLink
              originalLink
              shopType
              ratingStar
              periodStartTime
              periodEndTime
            }
            pageInfo {
              page
              limit
              hasNextPage
            }
          }
        }
    """.trimIndent()

    private val generateShortLinkMutation = """
        mutation GenerateShortLink(${'$'}originUrl: String!, ${'$'}subIds: [String]) {
          generateShortLink(input: { originUrl: ${'$'}originUrl, subIds: ${'$'}subIds }) {
            shortLink
          }
        }
    """.trimIndent()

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
        pageSize: Int = 25,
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

        val safeLimit = pageSize.coerceIn(10, 30)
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
            add(AttemptSpec(cleanQuery, stableSort, safeLimit.coerceAtMost(20), 400L))
            // Fallback 2: if still failing, try sales/commission sort with limit 20 and/or shorter keyword
            val secondKeyword = twoWordQuery ?: cleanQuery
            val secondSort = if (stableSort == 2) 5 else 2
            add(AttemptSpec(secondKeyword, secondSort, 20, 650L))
            // Fallback 3: core single token with sortType=2 & limit=15 (recovers 2-word phrases that trigger [10000])
            if (singleWordQuery != null && singleWordQuery != secondKeyword) {
                add(AttemptSpec(singleWordQuery, 2, 15, 800L))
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
        pageSize: Int = 20,
    ): StorePageResult = search(
        query = query,
        sort = SortOption.PRICE_DESC,
        priceRange = priceRange,
        page = page,
        pageSize = pageSize.coerceIn(10, 25),
    )

    suspend fun fetchWeeklyPromotions(
        category: PromoCategory,
        page: Int,
        forceRefresh: Boolean = false,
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
            list[(page - 1).coerceAtLeast(0) % list.size]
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
                if (!forceRefresh) {
                    getCachedPage(cacheKey, page, PriceRangeFilter())?.let { return@withContext it }
                }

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
            val fallbackKeyword = PromoCategory.ALL.queryKeywords[(page - 1).coerceAtLeast(0) % PromoCategory.ALL.queryKeywords.size]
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

    /**
     * Fetches real live Shopee Brasil high-discount product offers (with product image,
     * price in BRL, crossed-out original price, real % OFF badge, and signed affiliate offerLink)
     * so Shopee cards match the product-first visual style of AliExpress coupons.
     */
    suspend fun fetchOfficialCoupons(
        keyword: String? = null,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): CouponPageResult = withContext(Dispatchers.IO) {
        if (!ApiCredentials.hasShopeeCredentials) {
            return@withContext CouponPageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.MissingCredentials,
            )
        }

        val cleanKw = keyword?.let(::sanitizeKeyword)?.takeIf { it.isNotBlank() }
        val cacheKey = "coupons_deals|${cleanKw.orEmpty()}|$page"
        if (!forceRefresh) {
            synchronized(cacheLock) {
                couponCache[cacheKey]?.let { (cached, cachedAt) ->
                    if (System.currentTimeMillis() - cachedAt <= CACHE_TTL_MS) {
                        return@withContext cached
                    } else {
                        couponCache.remove(cacheKey)
                    }
                }
            }
        }

        val attempts: List<Triple<String, Map<String, Any?>, Long>> = if (cleanKw != null) {
            listOf(
                Triple(searchGqlQuery, mapOf("keyword" to cleanKw, "sortType" to 2, "page" to page, "limit" to 25), 0L),
                Triple(searchGqlQuery, mapOf("keyword" to cleanKw, "sortType" to 5, "page" to page, "limit" to 20), 400L),
            )
        } else {
            listOf(
                Triple(promoWithListTypeQuery, mapOf("listType" to 1, "sortType" to 5, "page" to page, "limit" to 25), 0L),
                Triple(promoWithListTypeQuery, mapOf("listType" to 0, "sortType" to 2, "page" to page, "limit" to 25), 400L),
                Triple(promoNoListTypeQuery, mapOf("sortType" to 2, "page" to page, "limit" to 20), 650L),
            )
        }

        var lastError: StoreError? = null
        var hasNextPage = false
        val collected = LinkedHashMap<String, Pair<CouponOffer, Int>>()

        for ((gql, vars, waitMs) in attempts) {
            if (waitMs > 0L) delay(waitMs)
            val outcome = executeOfferQuery(
                gqlQuery = gql,
                variables = vars,
                page = page,
                priceRange = PriceRangeFilter(),
                cacheKey = null,
            )
            if (outcome.pageResult.items.isNotEmpty()) {
                outcome.pageResult.items.forEach { offer ->
                    val coupon = offerToShopeeCoupon(offer)
                    if (coupon != null) {
                        val rankScore = (offer.discountPercent ?: 0) * 10 +
                            ((offer.soldCount ?: 0).coerceAtMost(500) / 25)
                        collected.putIfAbsent(coupon.id, coupon to rankScore)
                    }
                }
                hasNextPage = outcome.pageResult.hasNextPage
                // If we already have plenty of discounted offers on page 1, stop early
                val discountedCount = collected.values.count { (c, _) -> c.discountLabel?.contains("%") == true }
                if (discountedCount >= 10 || collected.size >= 18) {
                    break
                }
            } else if (outcome.pageResult.error != null) {
                lastError = outcome.pageResult.error
                if (!outcome.isTransientError && outcome.pageResult.error !is StoreError.Empty) {
                    break
                }
            }
        }

        val sortedItems = collected.values
            .sortedByDescending { it.second }
            .map { it.first }

        val finalResult = CouponPageResult(
            store = StoreType.SHOPEE,
            items = sortedItems,
            page = page,
            hasNextPage = hasNextPage && sortedItems.isNotEmpty(),
            error = if (sortedItems.isEmpty() && page == 1) lastError ?: StoreError.Empty else null,
        )
        if (sortedItems.isNotEmpty()) {
            synchronized(cacheLock) {
                couponCache[cacheKey] = finalResult to System.currentTimeMillis()
            }
        }
        finalResult
    }

    private suspend fun executeCampaignQuery(
        gqlQuery: String,
        variables: Map<String, Any?>,
        page: Int,
    ): Pair<CouponPageResult, Boolean> = requestMutex.withLock {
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
                    return@withLock CouponPageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(
                            if (isTransientHttp) UNSTABLE_MESSAGE else "Shopee retornou erro HTTP $code.",
                        ),
                    ) to isTransientHttp
                }

                val body = response.body?.string() ?: return@withLock CouponPageResult(
                    store = StoreType.SHOPEE,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network(UNSTABLE_MESSAGE),
                ) to true

                val parsed = responseAdapter.fromJson(body)
                val connection = parsed?.data?.shopeeOfferV2
                // Use server HTTP Date header when present so device/emulator clock skew never hides active campaigns
                val serverNowMs = response.headers.getDate("Date")?.time ?: System.currentTimeMillis()
                val coupons = connection?.nodes.orEmpty()
                    .mapNotNull { parseShopeeCampaignToCoupon(it, serverNowMs) }
                    .distinctBy { it.id }

                val firstError = parsed?.errors?.firstOrNull()
                val errMsg = firstError?.message ?: firstError?.extensions?.message
                val errCode = firstError?.extensions?.code

                if (coupons.isEmpty() && (errMsg != null || errCode != null)) {
                    val transient = isShopeeTransientGraphQlError(errCode, errMsg)
                    return@withLock CouponPageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(
                            if (transient) UNSTABLE_MESSAGE else "Não foi possível consultar campanhas da Shopee agora.",
                        ),
                    ) to transient
                }

                val hasNext = connection?.pageInfo?.hasNextPage == true && coupons.isNotEmpty()
                CouponPageResult(
                    store = StoreType.SHOPEE,
                    items = coupons,
                    page = page,
                    hasNextPage = hasNext,
                    error = if (coupons.isEmpty() && page == 1) StoreError.Empty else null,
                ) to false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            CouponPageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com a Shopee."),
            ) to true
        } catch (_: Exception) {
            CouponPageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network(UNSTABLE_MESSAGE),
            ) to true
        }
    }

    private suspend fun executeShopOfferQuery(
        gqlQuery: String,
        variables: Map<String, Any?>,
        page: Int,
    ): Pair<CouponPageResult, Boolean> = requestMutex.withLock {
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
                    return@withLock CouponPageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(
                            if (isTransientHttp) UNSTABLE_MESSAGE else "Shopee retornou erro HTTP $code.",
                        ),
                    ) to isTransientHttp
                }

                val body = response.body?.string() ?: return@withLock CouponPageResult(
                    store = StoreType.SHOPEE,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network(UNSTABLE_MESSAGE),
                ) to true

                val parsed = responseAdapter.fromJson(body)
                val connection = parsed?.data?.shopOfferV2
                val serverNowMs = response.headers.getDate("Date")?.time ?: System.currentTimeMillis()
                val coupons = connection?.nodes.orEmpty()
                    .mapNotNull { parseShopeeShopOfferToCoupon(it, serverNowMs) }
                    .distinctBy { it.id }

                val firstError = parsed?.errors?.firstOrNull()
                val errMsg = firstError?.message ?: firstError?.extensions?.message
                val errCode = firstError?.extensions?.code

                if (coupons.isEmpty() && (errMsg != null || errCode != null)) {
                    val transient = isShopeeTransientGraphQlError(errCode, errMsg)
                    return@withLock CouponPageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network(
                            if (transient) UNSTABLE_MESSAGE else "Não foi possível consultar lojas oficiais da Shopee agora.",
                        ),
                    ) to transient
                }

                val hasNext = connection?.pageInfo?.hasNextPage == true && coupons.isNotEmpty()
                CouponPageResult(
                    store = StoreType.SHOPEE,
                    items = coupons,
                    page = page,
                    hasNextPage = hasNext,
                    error = if (coupons.isEmpty() && page == 1) StoreError.Empty else null,
                ) to false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            CouponPageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com a Shopee."),
            ) to true
        } catch (_: Exception) {
            CouponPageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network(UNSTABLE_MESSAGE),
            ) to true
        }
    }

    /**
     * Converts an official Shopee Brasil voucher hub URL into a live signed affiliate shortLink
     * via Shopee's generateShortLink GraphQL mutation.
     */
    private suspend fun generateSignedAffiliateShortLink(originUrl: String): String? {
        synchronized(cacheLock) {
            shortLinkCache[originUrl]?.let { (link, cachedAt) ->
                if (System.currentTimeMillis() - cachedAt <= SHORT_LINK_CACHE_TTL_MS) {
                    return link
                } else {
                    shortLinkCache.remove(originUrl)
                }
            }
        }

        return requestMutex.withLock {
            val elapsed = System.currentTimeMillis() - lastRequestAtMs
            if (lastRequestAtMs > 0L && elapsed < MIN_REQUEST_INTERVAL_MS) {
                delay(MIN_REQUEST_INTERVAL_MS - elapsed)
            }
            lastRequestAtMs = System.currentTimeMillis()

            try {
                val payload = requestAdapter.toJson(
                    ShopeeGraphQlRequest(
                        query = generateShortLinkMutation,
                        variables = mapOf(
                            "originUrl" to originUrl,
                            "subIds" to listOf("ScanShop", "cupons"),
                        ),
                    ),
                )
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
                    if (!response.isSuccessful) return@withLock null
                    val body = response.body?.string() ?: return@withLock null
                    val shortLink = responseAdapter.fromJson(body)
                        ?.data
                        ?.generateShortLink
                        ?.shortLink
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                    if (shortLink != null) {
                        synchronized(cacheLock) {
                            shortLinkCache[originUrl] = shortLink to System.currentTimeMillis()
                        }
                    }
                    shortLink
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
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
        } catch (e: CancellationException) {
            throw e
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

    private data class ShopeeOfficialHubSpec(
        val id: String,
        val title: String,
        val subtitle: String,
        val badgeLabel: String,
        val originUrl: String,
        val keywords: List<String>,
    )

    companion object {
        private const val MIN_REQUEST_INTERVAL_MS = 550L
        private const val CACHE_TTL_MS = 90_000L
        private const val SHORT_LINK_CACHE_TTL_MS = 1_800_000L
        private const val UNSTABLE_MESSAGE =
            "A Shopee está temporariamente instável. Toque em Tentar novamente em instantes."

        private val OFFICIAL_VOUCHER_HUBS = listOf(
            ShopeeOfficialHubSpec(
                id = "shopee_hub_cupons",
                title = "Central de Cupons Oficiais Shopee",
                subtitle = "Resgate cupons oficiais da Shopee direto na sua conta para usar no carrinho.",
                badgeLabel = "Cupons Shopee",
                originUrl = "https://shopee.com.br/m/cupom-de-desconto",
                keywords = listOf("cupom", "cupons", "desconto", "shopee", "voucher", "oferta"),
            ),
            ShopeeOfficialHubSpec(
                id = "shopee_hub_frete_gratis",
                title = "Cupons de Frete Grátis Shopee",
                subtitle = "Ative cupons oficiais de frete grátis disponíveis hoje na Shopee Brasil.",
                badgeLabel = "Frete Grátis",
                originUrl = "https://shopee.com.br/m/frete-gratis",
                keywords = listOf("frete", "gratis", "envio", "cupom", "cupons", "shopee"),
            ),
            ShopeeOfficialHubSpec(
                id = "shopee_hub_flash_sale",
                title = "Ofertas Relâmpago Shopee",
                subtitle = "Descontos por tempo limitado renovados ao longo do dia na Shopee.",
                badgeLabel = "Oferta Relâmpago",
                originUrl = "https://shopee.com.br/flash_sale",
                keywords = listOf("relampago", "oferta", "ofertas", "flash", "desconto", "shopee"),
            ),
        )

        private fun officialShopeeVoucherHubs(keyword: String?): List<ShopeeOfficialHubSpec> {
            val clean = keyword?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (clean.isBlank()) return OFFICIAL_VOUCHER_HUBS
            val tokens = clean.split(Regex("\\s+")).filter { it.length >= 2 }
            if (tokens.isEmpty()) return OFFICIAL_VOUCHER_HUBS
            return OFFICIAL_VOUCHER_HUBS.filter { hub ->
                tokens.any { token ->
                    hub.keywords.any { kw -> kw.contains(token) || token.contains(kw) } ||
                        hub.title.lowercase(Locale.ROOT).contains(token)
                }
            }
        }

        internal fun parseShopeeCampaignToCoupon(
            node: ShopeeCampaignNode,
            nowMs: Long = System.currentTimeMillis(),
        ): CouponOffer? {
            val title = node.offerName?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val rawUrl = node.originalLink?.takeIf { it.isNotBlank() }
                ?: node.offerLink?.takeIf { it.isNotBlank() }
                ?: return null

            val endMs = node.periodEndTime?.takeIf { it > 0L }?.let { ts ->
                if (ts > 10_000_000_000L) ts else ts * 1000L
            }
            if (endMs != null && endMs < nowMs) {
                return null
            }

            val affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(
                store = StoreType.SHOPEE,
                rawUrl = rawUrl,
                apiGeneratedAffiliateUrl = node.offerLink,
            )

            val uniqueSuffix = node.collectionId?.toString()
                ?: node.categoryId?.toString()
                ?: title.lowercase(Locale.ROOT).hashCode().toString()

            val expiresLabel = endMs?.let { ms ->
                SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR")).format(Date(ms))
            }

            val badgeText = when {
                title.contains("frete", ignoreCase = true) -> "Frete Grátis"
                title.contains("cupom", ignoreCase = true) || title.contains("cupons", ignoreCase = true) -> "Cupom Shopee"
                node.offerType == 1 -> "Coleção Oficial"
                node.offerType == 2 -> "Oferta por Categoria"
                else -> "Campanha Oficial"
            }

            return CouponOffer(
                id = "shopee_camp_$uniqueSuffix",
                store = StoreType.SHOPEE,
                title = title,
                subtitle = null,
                code = null,
                discountLabel = badgeText,
                minSpendLabel = null,
                expiresAtLabel = expiresLabel,
                expiresAtEpochMs = endMs,
                imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(node.imageUrl.orEmpty()),
                affiliateUrl = affiliateUrl,
                productPriceBrl = null,
                isDirectClaim = true,
            )
        }

        internal fun parseShopeeShopOfferToCoupon(
            node: ShopeeShopOfferNode,
            nowMs: Long = System.currentTimeMillis(),
        ): CouponOffer? {
            val shopName = node.shopName?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val rawUrl = node.originalLink?.takeIf { it.isNotBlank() }
                ?: node.offerLink?.takeIf { it.isNotBlank() }
                ?: return null

            val endMs = node.periodEndTime?.takeIf { it > 0L }?.let { ts ->
                if (ts > 10_000_000_000L) ts else ts * 1000L
            }
            if (endMs != null && endMs < nowMs) {
                return null
            }

            val affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(
                store = StoreType.SHOPEE,
                rawUrl = rawUrl,
                apiGeneratedAffiliateUrl = node.offerLink,
            )

            val types = node.shopType.orEmpty()
            val badgeText = when {
                1 in types -> "Shopee Oficial"
                4 in types -> "Loja Indicada+"
                2 in types -> "Loja Indicada"
                else -> "Cupons da Loja"
            }

            val ratingText = node.ratingStar?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { r ->
                String.format(Locale.forLanguageTag("pt-BR"), "★ %.1f • ", r)
            }.orEmpty()

            val expiresLabel = endMs?.let { ms ->
                SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR")).format(Date(ms))
            }

            val shopIdSuffix = node.shopId?.toString()
                ?: shopName.lowercase(Locale.ROOT).hashCode().toString()

            return CouponOffer(
                id = "shopee_shop_$shopIdSuffix",
                store = StoreType.SHOPEE,
                title = "$shopName — Cupons e Ofertas",
                subtitle = "${ratingText}Resgate cupons exclusivos direto na página oficial da loja na Shopee.",
                code = null,
                discountLabel = badgeText,
                minSpendLabel = null,
                expiresAtLabel = expiresLabel,
                expiresAtEpochMs = endMs,
                imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(node.imageUrl.orEmpty()),
                affiliateUrl = affiliateUrl,
                productPriceBrl = null,
                isDirectClaim = true,
            )
        }

        internal fun offerToShopeeCoupon(offer: ProductOffer): CouponOffer? {
            if (offer.title.isBlank() || offer.priceBrl <= 0.0 || offer.affiliateUrl.isBlank()) {
                return null
            }
            val discountPct = offer.discountPercent?.takeIf { it in 1..95 }
            val badge = if (discountPct != null) {
                "$discountPct% OFF"
            } else {
                "Oferta Shopee"
            }
            val seller = offer.sellerName?.trim()?.takeIf { it.isNotBlank() }
            val ratingPrefix = offer.rating?.takeIf { it > 0.0 }?.let { r ->
                String.format(Locale.forLanguageTag("pt-BR"), "★ %.1f", r)
            }
            val subtitle = listOfNotNull(ratingPrefix, seller).joinToString(" • ").takeIf { it.isNotBlank() }

            return CouponOffer(
                id = "shopee_deal_${offer.externalId}",
                store = StoreType.SHOPEE,
                title = offer.title,
                subtitle = subtitle,
                code = null,
                discountLabel = badge,
                minSpendLabel = null,
                expiresAtLabel = null,
                expiresAtEpochMs = null,
                imageUrl = offer.imageUrl,
                affiliateUrl = offer.affiliateUrl,
                productPriceBrl = offer.priceBrl,
                originalPriceBrl = offer.originalPriceBrl?.takeIf { it > offer.priceBrl },
                isDirectClaim = true,
            )
        }
    }
}
