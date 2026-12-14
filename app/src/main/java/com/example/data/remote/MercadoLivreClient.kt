package com.example.data.remote

import android.text.Html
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class MlTokenResponse(
    @Json(name = "access_token") val accessToken: String? = null,
    @Json(name = "expires_in") val expiresIn: Long? = null,
)

@JsonClass(generateAdapter = true)
data class MlSearchResponse(
    @Json(name = "results") val results: List<MlSearchItem> = emptyList(),
    @Json(name = "paging") val paging: MlPaging? = null,
)

@JsonClass(generateAdapter = true)
data class MlPaging(
    @Json(name = "total") val total: Int = 0,
    @Json(name = "offset") val offset: Int = 0,
    @Json(name = "limit") val limit: Int = 20,
)

@JsonClass(generateAdapter = true)
data class MlSearchItem(
    @Json(name = "id") val id: String = "",
    @Json(name = "title") val title: String = "",
    @Json(name = "price") val price: Double? = null,
    @Json(name = "original_price") val originalPrice: Double? = null,
    @Json(name = "currency_id") val currencyId: String? = null,
    @Json(name = "thumbnail") val thumbnail: String? = null,
    @Json(name = "permalink") val permalink: String? = null,
    @Json(name = "shipping") val shipping: MlShipping? = null,
    @Json(name = "sold_quantity") val soldQuantity: Int? = null,
    @Json(name = "official_store_name") val officialStoreName: String? = null,
    @Json(name = "seller") val seller: MlSeller? = null,
    @Json(name = "category_id") val categoryId: String? = null,
)

@JsonClass(generateAdapter = true)
data class MlShipping(
    @Json(name = "free_shipping") val freeShipping: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class MlSeller(
    @Json(name = "nickname") val nickname: String? = null,
)

@JsonClass(generateAdapter = true)
data class MlItemDetail(
    @Json(name = "id") val id: String = "",
    @Json(name = "price") val price: Double? = null,
    @Json(name = "original_price") val originalPrice: Double? = null,
    @Json(name = "status") val status: String? = null,
)

private data class MlHttpFetchResult(
    val statusCode: Int,
    val finalUrl: String,
    val body: String?,
)

private data class CatalogSearchOutcome(
    val statusCode: Int,
    val pricedOffers: List<ProductOffer>,
    val stubs: List<JSONObject>,
)

class MercadoLivreClient(
    private val httpClient: OkHttpClient,
    private val moshi: Moshi,
) {
    // Dedicated fast client sharing httpClient's connection pool, cookie jar, and HTTP cache
    // so slow promo requests never stall the Promos tab for 18s.
    private val fastPromoHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }
    private val tokenMutex = Mutex()
    private var cachedToken: String? = null
    private var tokenExpiresAtMs: Long = 0L

    private val tokenAdapter = moshi.adapter(MlTokenResponse::class.java)
    private val searchAdapter = moshi.adapter(MlSearchResponse::class.java)
    private val itemDetailAdapter = moshi.adapter(MlItemDetail::class.java)

    private val mlAndroidUserAgent =
        "MercadoLibre-Android/10.350.0 (Android 14; Pixel 8)"

    private val mobileUserAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private suspend fun getAccessTokenOrNull(): String? {
        return tokenMutex.withLock {
            if (!ApiCredentials.hasMercadoLivreCredentials) return@withLock null
            val now = System.currentTimeMillis()
            val current = cachedToken
            if (current != null && now < tokenExpiresAtMs - 60_000L) {
                return@withLock current
            }

            try {
                val formBody = FormBody.Builder()
                    .add("grant_type", "client_credentials")
                    .add("client_id", ApiCredentials.mercadoLivreAppId)
                    .add("client_secret", ApiCredentials.mercadoLivreClientSecret)
                    .build()
                val request = Request.Builder()
                    .url("https://api.mercadolibre.com/oauth/token")
                    .post(formBody)
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withLock null
                    val body = response.body?.string() ?: return@withLock null
                    val parsed = tokenAdapter.fromJson(body) ?: return@withLock null
                    val token = parsed.accessToken ?: return@withLock null
                    val ttlSeconds = (parsed.expiresIn ?: 18000L).coerceAtLeast(300L)
                    cachedToken = token
                    tokenExpiresAtMs = now + ttlSeconds * 1000L
                    token
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun search(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int = 40,
    ): StorePageResult = withContext(Dispatchers.IO) {
        try {
            // Tier 1: Direct first-party Mercado Livre Brasil live storefront (?skipWebview=true, zero third parties, zero login)
            val (_, storefrontOffers) = searchViaLiveStorefront(query, sort, priceRange, page)
            if (storefrontOffers.isNotEmpty()) {
                return@withContext StorePageResult(
                    store = StoreType.MERCADO_LIVRE,
                    items = storefrontOffers,
                    page = page,
                    hasNextPage = storefrontOffers.size >= 10 && page < 8,
                    error = null,
                )
            }

            // Tier 2: Official /sites/MLB/search API fallback
            val (_, apiResult) = searchViaSitesApi(query, sort, priceRange, page, pageSize)
            if (apiResult != null) {
                return@withContext apiResult
            }

            // Tier 3: Official Catalog API /products/search + live PDP price hydration (never emit unpriced cards)
            val catalogOutcome = searchViaCatalogApi(query, page, pageSize)
            val catalogPriced = catalogOutcome.pricedOffers.filter { offer ->
                offer.priceBrl > 0.0 &&
                    (priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl) &&
                    (priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl)
            }
            if (catalogPriced.isNotEmpty()) {
                return@withContext StorePageResult(
                    store = StoreType.MERCADO_LIVRE,
                    items = catalogPriced,
                    page = page,
                    hasNextPage = catalogPriced.size >= 6 && page < 8,
                    error = null,
                )
            }

            if (catalogOutcome.stubs.isNotEmpty()) {
                val hydrated = hydrateCatalogStubsFromWeb(
                    stubs = catalogOutcome.stubs.take(14),
                ).filter { offer ->
                    offer.priceBrl > 0.0 &&
                        (priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl) &&
                        (priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl)
                }
                if (hydrated.isNotEmpty()) {
                    return@withContext StorePageResult(
                        store = StoreType.MERCADO_LIVRE,
                        items = hydrated,
                        page = page,
                        hasNextPage = hydrated.size >= 5 && page < 8,
                        error = null,
                    )
                }
            }

            StorePageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = if (page == 1) {
                    StoreError.Network("Não foi possível consultar o Mercado Livre agora.")
                } else {
                    null
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            StorePageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com o Mercado Livre."),
            )
        } catch (_: Exception) {
            StorePageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Falha ao consultar o Mercado Livre."),
            )
        }
    }

    /**
     * Fetches live Mercado Livre Brasil deals for the Cupons tab, prioritizing real
     * listing-level seller coupons ("Cupom X% OFF" / "Cupom R$ X OFF") extracted from
     * live polycards, then filling with the highest real % OFF offers of the day.
     */
    suspend fun fetchOfficialCoupons(
        keyword: String? = null,
        page: Int = 1,
    ): CouponPageResult = withContext(Dispatchers.IO) {
        try {
            val cleanKw = keyword?.trim()?.takeIf { it.isNotBlank() }
            val collected = LinkedHashMap<String, ProductOffer>()

            if (cleanKw != null) {
                val storefront = searchViaLiveStorefront(
                    query = cleanKw,
                    sort = SortOption.RELEVANCE,
                    priceRange = PriceRangeFilter(),
                    page = page,
                    client = fastPromoHttpClient,
                    allowFallbackUa = true,
                ).second
                storefront.filter { it.priceBrl > 0.0 }.forEach { collected.putIfAbsent(it.id, it) }

                if (collected.isEmpty()) {
                    val fallback = search(
                        query = cleanKw,
                        sort = SortOption.RELEVANCE,
                        priceRange = PriceRangeFilter(),
                        page = page,
                        pageSize = 30,
                    )
                    fallback.items.filter { it.priceBrl > 0.0 }.forEach { collected.putIfAbsent(it.id, it) }
                }
            } else {
                val couponSeeds = listOf("eletronicos", "casa", "ferramentas", "audio")
                val seedKw = couponSeeds[(page - 1).coerceAtLeast(0) % couponSeeds.size]
                val highDiscountUrl = if (page <= 1) {
                    "https://www.mercadolivre.com.br/ofertas?discount=20-100&skipWebview=true"
                } else {
                    "https://www.mercadolivre.com.br/ofertas?discount=20-100&page=$page&skipWebview=true"
                }

                coroutineScope {
                    val mainOffersJob = async { fetchFromLiveOffersPage(page, fastClient = true) }
                    val highDiscountJob = async { fetchOffersFromUrl(highDiscountUrl, fastClient = true) }
                    val seedJob = async {
                        searchViaLiveStorefront(
                            query = seedKw,
                            sort = SortOption.RELEVANCE,
                            priceRange = PriceRangeFilter(),
                            page = 1,
                            client = fastPromoHttpClient,
                            allowFallbackUa = false,
                        ).second.take(16)
                    }

                    (mainOffersJob.await() + highDiscountJob.await() + seedJob.await())
                        .filter { it.priceBrl > 0.0 }
                        .forEach { collected.putIfAbsent(it.id, it) }
                }
            }

            val rankedCoupons = collected.values
                .mapNotNull { offer ->
                    val coupon = offerToMercadoLivreCoupon(offer) ?: return@mapNotNull null
                    val score = (if (coupon.hasListingCoupon) 2000 else 0) +
                        (offer.discountPercent ?: 0) * 15 +
                        (if (offer.freeShipping) 40 else 0)
                    coupon to score
                }
                .sortedByDescending { it.second }
                .map { it.first }
                .take(28)

            CouponPageResult(
                store = StoreType.MERCADO_LIVRE,
                items = rankedCoupons,
                page = page,
                hasNextPage = rankedCoupons.size >= 10 && page < 5,
                error = if (rankedCoupons.isEmpty() && page == 1) StoreError.Empty else null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            CouponPageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com o Mercado Livre."),
            )
        } catch (_: Exception) {
            CouponPageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Falha ao consultar ofertas do Mercado Livre."),
            )
        }
    }

    /**
     * Fetches live diversified weekly promotions across Mercado Livre Brazil categories
     * in a single fast parallel round-trip, only falling back to catalog/highlights APIs
     * if live storefronts return fewer than 8 offers.
     */
    suspend fun fetchWeeklyPromotions(
        category: PromoCategory,
        page: Int,
    ): StorePageResult = withContext(Dispatchers.IO) {
        try {
            val collected = LinkedHashMap<String, ProductOffer>()

            // Tier 1: Single fast parallel round-trip (uses 6s/7s fastPromoHttpClient)
            if (category == PromoCategory.ALL) {
                val allKeywords = category.queryKeywords
                val kw1 = allKeywords[((page - 1) * 2) % allKeywords.size]
                val kw2 = allKeywords[((page - 1) * 2 + 1) % allKeywords.size]
                val storePage = ((page - 1) * 2) / allKeywords.size + 1

                coroutineScope {
                    val liveOffersDeferred = async { fetchFromLiveOffersPage(page, fastClient = true) }
                    val catBatch1Deferred = async {
                        searchViaLiveStorefront(
                            query = kw1,
                            sort = SortOption.RELEVANCE,
                            priceRange = PriceRangeFilter(),
                            page = storePage,
                            client = fastPromoHttpClient,
                            allowFallbackUa = false,
                        ).second.filter { it.priceBrl > 0.0 }.take(12)
                    }
                    val catBatch2Deferred = async {
                        searchViaLiveStorefront(
                            query = kw2,
                            sort = SortOption.RELEVANCE,
                            priceRange = PriceRangeFilter(),
                            page = storePage,
                            client = fastPromoHttpClient,
                            allowFallbackUa = false,
                        ).second.filter { it.priceBrl > 0.0 }.take(12)
                    }

                    // Put genuine /ofertas flash deals first
                    liveOffersDeferred.await().forEach { offer ->
                        if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                    }
                    // Interleave diverse category offers so the carousel is rich immediately
                    val b1 = catBatch1Deferred.await()
                    val b2 = catBatch2Deferred.await()
                    val maxLen = maxOf(b1.size, b2.size)
                    for (idx in 0 until maxLen) {
                        b1.getOrNull(idx)?.let { collected.putIfAbsent(it.id, it) }
                        b2.getOrNull(idx)?.let { collected.putIfAbsent(it.id, it) }
                    }
                }
            } else {
                val keywords = category.queryKeywords
                val primaryIdx = (page - 1) % keywords.size
                val primaryKw = keywords[primaryIdx]
                val primaryStorePage = ((page - 1) / keywords.size) + 1

                if (page == 1 && keywords.size >= 2) {
                    val secondaryKw = keywords[(primaryIdx + 1) % keywords.size]
                    coroutineScope {
                        val b1Deferred = async {
                            searchViaLiveStorefront(
                                query = primaryKw,
                                sort = SortOption.RELEVANCE,
                                priceRange = PriceRangeFilter(),
                                page = 1,
                                client = fastPromoHttpClient,
                                allowFallbackUa = false,
                            ).second.filter { it.priceBrl > 0.0 }.take(16)
                        }
                        val b2Deferred = async {
                            searchViaLiveStorefront(
                                query = secondaryKw,
                                sort = SortOption.RELEVANCE,
                                priceRange = PriceRangeFilter(),
                                page = 1,
                                client = fastPromoHttpClient,
                                allowFallbackUa = false,
                            ).second.filter { it.priceBrl > 0.0 }.take(12)
                        }
                        val b1 = b1Deferred.await()
                        val b2 = b2Deferred.await()
                        val maxLen = maxOf(b1.size, b2.size)
                        for (idx in 0 until maxLen) {
                            b1.getOrNull(idx)?.let { collected.putIfAbsent(it.id, it) }
                            b2.getOrNull(idx)?.let { collected.putIfAbsent(it.id, it) }
                        }
                    }
                } else {
                    searchViaLiveStorefront(
                        query = primaryKw,
                        sort = SortOption.RELEVANCE,
                        priceRange = PriceRangeFilter(),
                        page = primaryStorePage,
                        client = fastPromoHttpClient,
                    ).second.forEach { offer ->
                        if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                    }
                }
            }

            // Tier 2 (Only if live storefronts failed/returned < 8 offers): lightweight API fallback
            if (collected.size < 8) {
                val fallbackKw = category.queryKeywords[(page - 1) % category.queryKeywords.size]
                val cat = searchViaCatalogApi(fallbackKw, page, 12)
                val priced = cat.pricedOffers.filter { it.priceBrl > 0.0 }
                if (priced.isNotEmpty()) {
                    priced.forEach { collected.putIfAbsent(it.id, it) }
                } else if (cat.stubs.isNotEmpty()) {
                    hydrateCatalogStubsFromWeb(cat.stubs.take(6))
                        .filter { it.priceBrl > 0.0 }
                        .forEach { collected.putIfAbsent(it.id, it) }
                }
            }

            // Tier 3 (Last resort if still < 6 offers): Official /highlights API fallback
            if (collected.size < 6) {
                val highlightCats = if (category == PromoCategory.ALL) {
                    listOf("MLB1051", "MLB1648", "MLB1000")
                } else {
                    listOfNotNull(category.mlCategoryId)
                }
                val token = getAccessTokenOrNull()
                if (token != null && highlightCats.isNotEmpty()) {
                    fetchPricedOffersFromHighlights(highlightCats, page, token)
                        .forEach { offer ->
                            if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                        }
                }
            }

            val offers = collected.values.filter { it.priceBrl > 0.0 }
            StorePageResult(
                store = StoreType.MERCADO_LIVRE,
                items = offers,
                page = page,
                hasNextPage = offers.isNotEmpty() && page < 10,
                error = if (offers.isEmpty() && page == 1) {
                    StoreError.Network("Não foi possível carregar promoções do Mercado Livre agora.")
                } else {
                    null
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            StorePageResult(
                store = StoreType.MERCADO_LIVRE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Não foi possível carregar promoções do Mercado Livre."),
            )
        }
    }

    /**
     * Fetches real-time trending searches in Brazil from Mercado Livre's official /trends/MLB API.
     * Never returns hardcoded/static product lists.
     */
    suspend fun fetchLiveTrends(categoryId: String? = null): List<String> = withContext(Dispatchers.IO) {
        try {
            val path = if (categoryId.isNullOrBlank()) {
                "https://api.mercadolibre.com/trends/MLB"
            } else {
                "https://api.mercadolibre.com/trends/MLB/$categoryId"
            }
            val token = getAccessTokenOrNull()

            fun executeTrendsRequest(useAuth: Boolean): String? {
                val builder = Request.Builder()
                    .url(path)
                    .get()
                    .header("Accept", "application/json")
                    .header("User-Agent", "ScanShop-Android/1.0")
                if (useAuth && token != null) {
                    builder.header("Authorization", "Bearer $token")
                }
                return httpClient.newCall(builder.build()).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }

            val body = executeTrendsRequest(useAuth = token != null)
                ?: (if (token != null) executeTrendsRequest(useAuth = false) else null)
                ?: return@withContext emptyList()

            val arr = JSONArray(body)
            val result = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val kw = arr.optJSONObject(i)?.optString("keyword")?.trim().orEmpty()
                if (kw.length in 2..40) {
                    result.add(kw.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.forLanguageTag("pt-BR")) else ch.toString()
                    })
                }
                if (result.size >= 10) break
            }
            result.toList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchCurrentPrice(externalId: String): Double? = withContext(Dispatchers.IO) {
        try {
            val token = getAccessTokenOrNull()

            // 1. Official /items/{id}
            val itemReq = Request.Builder()
                .url("https://api.mercadolibre.com/items/$externalId")
                .get()
                .header("Accept", "application/json")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .build()
            httpClient.newCall(itemReq).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    val price = body?.let { itemDetailAdapter.fromJson(it)?.price }
                    if (price != null && price > 0.0) return@withContext price
                }
            }

            // 2. Official /products/{id} (catalog buy_box_winner)
            if (token != null) {
                val prodReq = Request.Builder()
                    .url("https://api.mercadolibre.com/products/$externalId")
                    .get()
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $token")
                    .build()
                httpClient.newCall(prodReq).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string() ?: return@use
                        val root = JSONObject(body)
                        val buyBox = root.optJSONObject("buy_box_winner")
                        val p = buyBox?.optDouble("price", -1.0) ?: -1.0
                        if (p > 0.0) return@withContext p
                    }
                }
            }

            // 3. Direct first-party product page price check (?skipWebview=true) for both listing and catalog IDs
            val cleanId = externalId.trim().replace("-", "")
            val candidateUrls = if (cleanId.startsWith("MLB", ignoreCase = true)) {
                val digits = cleanId.removePrefix("MLB").removePrefix("mlb")
                if (digits.length >= 9) {
                    listOf(
                        "https://produto.mercadolivre.com.br/MLB-$digits?skipWebview=true",
                        "https://www.mercadolivre.com.br/p/MLB$digits?skipWebview=true",
                    )
                } else {
                    listOf(
                        "https://www.mercadolivre.com.br/p/MLB$digits?skipWebview=true",
                        "https://produto.mercadolivre.com.br/MLB-$digits?skipWebview=true",
                    )
                }
            } else {
                listOf(
                    "https://produto.mercadolivre.com.br/MLB-$cleanId?skipWebview=true",
                    "https://www.mercadolivre.com.br/p/MLB$cleanId?skipWebview=true",
                )
            }
            for (pageUrl in candidateUrls) {
                val html = fetchHtml(pageUrl).body ?: continue
                extractSingleProductPriceFromHtml(html)?.takeIf { it > 0.0 }?.let { return@withContext it }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun searchViaSitesApi(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        pageSize: Int,
    ): Pair<Int, StorePageResult?> {
        val offset = (page - 1).coerceAtLeast(0) * pageSize
        val urlBuilder = "https://api.mercadolibre.com/sites/MLB/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", pageSize.toString())

        when (sort) {
            SortOption.RELEVANCE -> urlBuilder.addQueryParameter("sort", "relevance")
            SortOption.BEST_SELLERS -> urlBuilder.addQueryParameter("sort", "relevance")
            SortOption.PRICE_ASC -> urlBuilder.addQueryParameter("sort", "price_asc")
            SortOption.PRICE_DESC -> urlBuilder.addQueryParameter("sort", "price_desc")
        }

        buildPriceFilterParam(priceRange)?.let { urlBuilder.addQueryParameter("price", it) }

        val (statusCode, response) = executeSitesSearchRequest(urlBuilder.build().toString())
        if (response == null) return statusCode to null

        val offers = response.results.mapNotNull { it.toProductOffer() }
        val total = response.paging?.total ?: offers.size
        val hasNext = offset + offers.size < total && offers.isNotEmpty()

        return statusCode to StorePageResult(
            store = StoreType.MERCADO_LIVRE,
            items = offers,
            page = page,
            hasNextPage = hasNext,
            error = if (offers.isEmpty() && page == 1) StoreError.Empty else null,
        )
    }

    /**
     * Official Mercado Livre Product Catalog API:
     * 1. /sites/MLB/domain_discovery/search -> discovers domain_id for better catalog matching
     * 2. /products/search (active + relaxed + domain-scoped) -> collects real catalog products
     * 3. Hydrates real R$ prices via /products/{id}, /products/{id}/items, and batch /items?ids=...
     */
    private suspend fun searchViaCatalogApi(
        query: String,
        page: Int,
        pageSize: Int,
    ): CatalogSearchOutcome = coroutineScope {
        val token = getAccessTokenOrNull() ?: return@coroutineScope CatalogSearchOutcome(-1, emptyList(), emptyList())
        val limit = pageSize.coerceAtMost(40)
        val offset = (page - 1).coerceAtLeast(0) * limit

        fun executeCatalogSearch(
            searchQuery: String,
            statusActiveOnly: Boolean,
            domainId: String? = null,
        ): Pair<Int, List<JSONObject>> {
            val builder = "https://api.mercadolibre.com/products/search".toHttpUrl().newBuilder()
                .addQueryParameter("site_id", "MLB")
                .addQueryParameter("q", searchQuery)
                .addQueryParameter("limit", limit.toString())
                .addQueryParameter("offset", offset.toString())
            if (statusActiveOnly) builder.addQueryParameter("status", "active")
            if (!domainId.isNullOrBlank()) builder.addQueryParameter("domain_id", domainId)

            val req = Request.Builder()
                .url(builder.build())
                .get()
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $token")
                .build()

            return try {
                httpClient.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (!resp.isSuccessful) return code to emptyList()
                    val body = resp.body?.string() ?: return code to emptyList()
                    val arr = JSONObject(body).optJSONArray("results") ?: return code to emptyList()
                    val list = mutableListOf<JSONObject>()
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { list.add(it) }
                    }
                    code to list
                }
            } catch (_: Exception) {
                0 to emptyList()
            }
        }

        val mergedById = LinkedHashMap<String, JSONObject>()
        var lastStatus: Int

        val (st1, activeRes) = executeCatalogSearch(query, statusActiveOnly = true)
        lastStatus = st1
        activeRes.forEach { obj ->
            val id = obj.optString("id")
            if (id.isNotBlank()) mergedById.putIfAbsent(id, obj)
        }

        // If strict active search returned few results (common for hardware codes like "x99"),
        // enrich with domain_discovery + relaxed catalog search!
        if (mergedById.size < 10 && page == 1) {
            val domainId = discoverDomainId(query, token)
            if (domainId != null) {
                val (stDom, domRes) = executeCatalogSearch(query, statusActiveOnly = true, domainId = domainId)
                if (stDom in 200..299) lastStatus = stDom
                domRes.forEach { obj ->
                    val id = obj.optString("id")
                    if (id.isNotBlank()) mergedById.putIfAbsent(id, obj)
                }
            }
            if (mergedById.size < 10) {
                val (st2, allRes) = executeCatalogSearch(query, statusActiveOnly = false)
                if (st2 in 200..299) lastStatus = st2
                allRes.forEach { obj ->
                    val id = obj.optString("id")
                    if (id.isNotBlank()) mergedById.putIfAbsent(id, obj)
                }
            }
        }

        if (mergedById.isEmpty()) {
            return@coroutineScope CatalogSearchOutcome(lastStatus, emptyList(), emptyList())
        }

        val offers = LinkedHashMap<String, ProductOffer>()
        val stubs = mutableListOf<JSONObject>()

        mergedById.values.forEach { obj ->
            val directOffer = parseCatalogProductJson(obj)
            if (directOffer != null && directOffer.priceBrl > 0.0) {
                offers.putIfAbsent(directOffer.id, directOffer)
            } else {
                stubs.add(obj)
            }
        }

        if (offers.size < 12 && stubs.isNotEmpty()) {
            val hydrated = stubs.take(18).map { stub ->
                async {
                    val prodId = stub.optString("id").ifBlank { return@async null }
                    val detailOffer = fetchCatalogDetail(prodId, token)
                    if (detailOffer != null && detailOffer.priceBrl > 0.0) return@async detailOffer
                    fetchCatalogItemsPrice(stub, prodId, token)
                }
            }.awaitAll().filterNotNull()
            hydrated.forEach { offers.putIfAbsent(it.id, it) }
        }

        CatalogSearchOutcome(lastStatus, offers.values.toList(), stubs)
    }

    private fun discoverDomainId(query: String, token: String): String? {
        val url = "https://api.mercadolibre.com/sites/MLB/domain_discovery/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "1")
            .build()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val arr = JSONArray(body)
                arr.optJSONObject(0)?.optString("domain_id")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private suspend fun fetchPricedOffersFromHighlights(
        categoryIds: List<String>,
        page: Int,
        token: String,
    ): List<ProductOffer> = coroutineScope {
        val itemIds = LinkedHashSet<String>()
        val productIds = LinkedHashSet<String>()

        categoryIds.map { catId ->
            async {
                val req = Request.Builder()
                    .url("https://api.mercadolibre.com/highlights/MLB/category/$catId")
                    .get()
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $token")
                    .build()
                runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList<Pair<String, String>>()
                        val body = resp.body?.string() ?: return@use emptyList()
                        val content = JSONObject(body).optJSONArray("content") ?: return@use emptyList()
                        val start = ((page - 1).coerceAtLeast(0) * 6).coerceAtMost(content.length())
                        val end = (start + 6).coerceAtMost(content.length())
                        val pairs = mutableListOf<Pair<String, String>>()
                        for (i in start until end) {
                            val entry = content.optJSONObject(i) ?: continue
                            val id = entry.optString("id")
                            val type = entry.optString("type")
                            if (id.isNotBlank()) pairs.add(id to type)
                        }
                        pairs
                    }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten().forEach { (id, type) ->
            if (type.equals("PRODUCT", ignoreCase = true)) {
                productIds.add(id)
            } else {
                itemIds.add(id)
            }
        }

        val collected = LinkedHashMap<String, ProductOffer>()

        if (itemIds.isNotEmpty()) {
            fetchBatchItems(itemIds.take(20), token).forEach { offer ->
                if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
            }
        }

        if (productIds.isNotEmpty() && collected.size < 20) {
            productIds.take(18).map { prodId ->
                async {
                    fetchCatalogDetail(prodId, token)?.takeIf { it.priceBrl > 0.0 }
                        ?: fetchCatalogProductFromWeb(prodId)
                }
            }.awaitAll().filterNotNull().forEach { offer ->
                if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
            }
        }

        collected.values.toList()
    }

    private fun fetchBatchItems(itemIds: List<String>, token: String): List<ProductOffer> {
        if (itemIds.isEmpty()) return emptyList()
        val idsParam = itemIds.joinToString(",")
        val url = "https://api.mercadolibre.com/items?ids=$idsParam"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string() ?: return@use emptyList()
                val arr = JSONArray(body)
                val out = mutableListOf<ProductOffer>()
                for (i in 0 until arr.length()) {
                    val wrapper = arr.optJSONObject(i) ?: continue
                    if (wrapper.optInt("code", 0) != 200) continue
                    val item = wrapper.optJSONObject("body") ?: continue
                    val id = item.optString("id").ifBlank { continue }
                    val title = item.optString("title").trim().ifBlank { continue }
                    val price = extractFlexiblePrice(item) ?: continue
                    val orig = item.optDouble("original_price", -1.0).takeIf { it > price }
                    val permalink = item.optString("permalink").ifBlank {
                        "https://produto.mercadolivre.com.br/${id.replaceFirst("MLB", "MLB-")}"
                    }
                    val thumb = item.optString("secure_thumbnail")
                        .ifBlank { item.optString("thumbnail") }
                        .replace("http://", "https://")
                        .replace("-I.jpg", "-O.jpg")
                    out.add(
                        ProductOffer(
                            id = "${StoreType.MERCADO_LIVRE.id}_$id",
                            externalId = id,
                            store = StoreType.MERCADO_LIVRE,
                            title = title,
                            priceBrl = price,
                            originalPriceBrl = orig,
                            imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(thumb),
                            rawUrl = permalink,
                            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, permalink),
                            freeShipping = item.optJSONObject("shipping")?.optBoolean("free_shipping", false) == true,
                            soldCount = item.optInt("sold_quantity", -1).takeIf { it >= 0 },
                        ),
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchCatalogProductFromWeb(prodId: String): ProductOffer? {
        val permalink = "https://www.mercadolivre.com.br/p/$prodId"
        val html = fetchHtml("$permalink?skipWebview=true").body ?: return null
        // Only reuse a parsed storefront card if it actually matches this exact prodId
        // (avoids accidentally returning a "Quem viu também comprou" recommendation card!).
        val parsed = parseStorefrontHtml(html).firstOrNull { offer ->
            offer.priceBrl > 0.0 &&
                (offer.externalId.equals(prodId, ignoreCase = true) ||
                    offer.rawUrl.contains(prodId, ignoreCase = true))
        }
        if (parsed != null) return parsed
        val price = extractSingleProductPriceFromHtml(html) ?: return null
        val titleMatch = Regex("""<meta\b[^>]*property=["']og:title["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.let { decodeHtml(it).trim() }
            ?: return null
        val imageMatch = Regex("""<meta\b[^>]*property=["']og:image["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1).orEmpty()
        return ProductOffer(
            id = "${StoreType.MERCADO_LIVRE.id}_$prodId",
            externalId = prodId,
            store = StoreType.MERCADO_LIVRE,
            title = titleMatch,
            priceBrl = price,
            imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(imageMatch),
            rawUrl = permalink,
            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, permalink),
            freeShipping = html.contains("Frete grátis", ignoreCase = true),
        )
    }

    private suspend fun hydrateCatalogStubsFromWeb(
        stubs: List<JSONObject>,
    ): List<ProductOffer> = coroutineScope {
        stubs.map { stub ->
            async {
                val prodId = stub.optString("id").ifBlank { return@async null }
                val name = stub.optString("name").trim().ifBlank { return@async null }
                val permalink = stub.optString("permalink").ifBlank {
                    "https://www.mercadolivre.com.br/p/$prodId"
                }
                val fetchUrl = appendSkipWebview(permalink)
                val html = fetchHtml(fetchUrl).body ?: return@async null
                val price = extractSingleProductPriceFromHtml(html) ?: return@async null
                val pictures = stub.optJSONArray("pictures")
                val imageUrl = (0 until (pictures?.length() ?: 0))
                    .firstNotNullOfOrNull { idx ->
                        pictures?.optJSONObject(idx)?.optString("url")?.takeIf { it.isNotBlank() }
                    }
                    ?.let { AffiliateLinkBuilder.normalizeHttpsUrl(it) }
                    .orEmpty()
                val freeShipping = html.contains("Frete grátis", ignoreCase = true)

                ProductOffer(
                    id = "${StoreType.MERCADO_LIVRE.id}_$prodId",
                    externalId = prodId,
                    store = StoreType.MERCADO_LIVRE,
                    title = name,
                    priceBrl = price,
                    imageUrl = imageUrl,
                    rawUrl = permalink,
                    affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, permalink),
                    freeShipping = freeShipping,
                )
            }
        }.awaitAll().filterNotNull()
    }

    private fun fetchCatalogDetail(prodId: String, token: String): ProductOffer? {
        val req = Request.Builder()
            .url("https://api.mercadolibre.com/products/$prodId")
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                parseCatalogProductJson(JSONObject(body))
            }
        }.getOrNull()
    }

    private fun fetchCatalogItemsPrice(stub: JSONObject, prodId: String, token: String): ProductOffer? {
        val req = Request.Builder()
            .url("https://api.mercadolibre.com/products/$prodId/items?limit=5")
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val results = JSONObject(body).optJSONArray("results") ?: return@use null
                for (i in 0 until results.length()) {
                    val first = results.optJSONObject(i) ?: continue
                    val price = extractFlexiblePrice(first) ?: continue
                    val orig = first.optDouble("original_price", -1.0).takeIf { it > price }
                    val itemId = first.optString("item_id").ifBlank { prodId }
                    val name = stub.optString("name").trim().ifBlank { return@use null }
                    val pictures = stub.optJSONArray("pictures")
                    val imageUrl = (0 until (pictures?.length() ?: 0))
                        .firstNotNullOfOrNull { idx ->
                            pictures?.optJSONObject(idx)?.optString("url")?.takeIf { it.isNotBlank() }
                        }
                        ?.let { AffiliateLinkBuilder.normalizeHttpsUrl(it) }
                        .orEmpty()
                    val permalink = stub.optString("permalink").ifBlank {
                        "https://www.mercadolivre.com.br/p/$prodId"
                    }
                    return@use ProductOffer(
                        id = "${StoreType.MERCADO_LIVRE.id}_$itemId",
                        externalId = itemId,
                        store = StoreType.MERCADO_LIVRE,
                        title = name,
                        priceBrl = price,
                        originalPriceBrl = orig,
                        imageUrl = imageUrl,
                        rawUrl = permalink,
                        affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, permalink),
                        freeShipping = first.optJSONObject("shipping")?.optBoolean("free_shipping", false) == true,
                    )
                }
                null
            }
        }.getOrNull()
    }

    private fun extractFlexiblePrice(obj: JSONObject?): Double? {
        if (obj == null) return null
        val direct = obj.optDouble("price", -1.0)
        if (direct > 0.0) return direct
        val priceObj = obj.optJSONObject("price")
        if (priceObj != null) {
            priceObj.optDouble("amount", -1.0).takeIf { it > 0.0 }?.let { return it }
            priceObj.optDouble("value", -1.0).takeIf { it > 0.0 }?.let { return it }
        }
        return null
    }

    private fun parseCatalogProductJson(obj: JSONObject): ProductOffer? {
        val id = obj.optString("id").ifBlank { return null }
        val name = obj.optString("name").trim().ifBlank { return null }
        val buyBox = obj.optJSONObject("buy_box_winner")
        val priceRangeObj = obj.optJSONObject("buy_box_winner_price_range") ?: obj.optJSONObject("price_range")

        val price = extractFlexiblePrice(buyBox)
            ?: priceRangeObj?.optJSONObject("min")?.optDouble("price", -1.0)?.takeIf { it > 0.0 }
            ?: priceRangeObj?.optDouble("min", -1.0)?.takeIf { it > 0.0 }
            ?: extractFlexiblePrice(obj)
            ?: return null

        val originalPrice = buyBox?.optDouble("original_price", -1.0)?.takeIf { it > price }
            ?: buyBox?.optJSONObject("price")?.optDouble("regular_amount", -1.0)?.takeIf { it > price }
        val freeShipping = buyBox?.optJSONObject("shipping")?.optBoolean("free_shipping", false) == true
        val itemId = buyBox?.optString("item_id")?.takeIf { it.isNotBlank() } ?: id

        val pictures = obj.optJSONArray("pictures")
        val imageUrl = (0 until (pictures?.length() ?: 0))
            .firstNotNullOfOrNull { idx ->
                pictures?.optJSONObject(idx)?.optString("url")?.takeIf { it.isNotBlank() }
            }
            ?.let { AffiliateLinkBuilder.normalizeHttpsUrl(it) }
            .orEmpty()

        val rawPermalink = obj.optString("permalink")
        val permalink = resolveMercadoLivreProductUrl(
            rawUrl = rawPermalink,
            itemId = itemId.takeIf { it != id },
            productId = id,
        ) ?: "https://www.mercadolivre.com.br/p/$id"

        return ProductOffer(
            id = "${StoreType.MERCADO_LIVRE.id}_$itemId",
            externalId = itemId,
            store = StoreType.MERCADO_LIVRE,
            title = name,
            priceBrl = price,
            originalPriceBrl = originalPrice,
            imageUrl = imageUrl,
            rawUrl = permalink,
            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(
                store = StoreType.MERCADO_LIVRE,
                rawUrl = permalink,
            ),
            sellerName = "Mercado Livre Catálogo",
            freeShipping = freeShipping,
        )
    }

    private fun buildStorefrontUrl(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
    ): String {
        val slug = toMlSlug(query)
        if (slug.isBlank()) return ""

        val offset = ((page - 1).coerceAtLeast(0) * 48) + 1
        val urlBuilder = StringBuilder("https://lista.mercadolivre.com.br/$slug")
        if (offset > 1) {
            urlBuilder.append("_Desde_$offset")
        }
        when (sort) {
            SortOption.PRICE_ASC -> urlBuilder.append("_OrderId_PRICE")
            SortOption.PRICE_DESC -> urlBuilder.append("_OrderId_PRICE*DESC")
            else -> Unit
        }
        if (priceRange.minBrl != null || priceRange.maxBrl != null) {
            val min = priceRange.minBrl?.toLong()?.toString() ?: "0"
            val max = priceRange.maxBrl?.toLong()?.toString() ?: "0"
            urlBuilder.append("_PriceRange_${min}BRL-${max}BRL")
        }
        urlBuilder.append("?skipWebview=true")
        return urlBuilder.toString()
    }

    private fun appendSkipWebview(url: String): String {
        return when {
            url.contains("skipWebview=", ignoreCase = true) -> url
            url.contains("?") -> "$url&skipWebview=true"
            else -> "$url?skipWebview=true"
        }
    }

    private fun searchViaLiveStorefront(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        client: OkHttpClient = httpClient,
        allowFallbackUa: Boolean = true,
    ): Pair<String, List<ProductOffer>> {
        val url = buildStorefrontUrl(query, sort, priceRange, page)
        if (url.isBlank()) return "0" to emptyList()

        val fetched = fetchHtml(url, uaMode = 0, client = client).let { primary ->
            val body = primary.body
            if (!allowFallbackUa || (body != null && !body.contains("account-verification", ignoreCase = true))) {
                primary
            } else {
                fetchHtml(url, uaMode = 1, client = client)
            }
        }
        val html = fetched.body ?: return "${fetched.statusCode}" to emptyList()

        val isVerificationWall = fetched.finalUrl.contains("account-verification", ignoreCase = true) ||
            html.contains("account-verification", ignoreCase = true) ||
            html.contains("Para continuar, acesse", ignoreCase = true)

        val parsed = parseStorefrontHtml(html).filter { offer ->
            val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
            val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
            minOk && maxOk
        }

        val diag = when {
            isVerificationWall -> "${fetched.statusCode}(verify)"
            parsed.isEmpty() -> "${fetched.statusCode}(0/${html.length / 1024}kb)"
            else -> "${fetched.statusCode}"
        }
        return diag to parsed
    }

    private fun fetchFromLiveOffersPage(
        page: Int,
        fastClient: Boolean = false,
    ): List<ProductOffer> {
        val url = if (page <= 1) {
            "https://www.mercadolivre.com.br/ofertas?skipWebview=true"
        } else {
            "https://www.mercadolivre.com.br/ofertas?page=$page&skipWebview=true"
        }
        return fetchOffersFromUrl(url, fastClient = fastClient)
    }

    private fun fetchOffersFromUrl(
        url: String,
        fastClient: Boolean = false,
    ): List<ProductOffer> {
        val client = if (fastClient) fastPromoHttpClient else httpClient
        val primaryHtml = fetchHtml(url, uaMode = 0, client = client).body
        val primaryOffers = if (primaryHtml != null && !primaryHtml.contains("account-verification", ignoreCase = true)) {
            parseStorefrontHtml(primaryHtml)
        } else {
            emptyList()
        }
        if (primaryOffers.size >= 6 || fastClient) return primaryOffers

        val fallbackHtml = fetchHtml(url, uaMode = 1, client = client).body ?: return primaryOffers
        val fallbackOffers = parseStorefrontHtml(fallbackHtml)
        return if (fallbackOffers.size > primaryOffers.size) fallbackOffers else primaryOffers
    }

    private fun fetchHtml(
        url: String,
        uaMode: Int = 0,
        client: OkHttpClient = httpClient,
    ): MlHttpFetchResult {
        val ua = when (uaMode) {
            0 -> mlAndroidUserAgent
            1 -> mobileUserAgent
            else -> desktopUserAgent
        }
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", ua)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val body = if (response.isSuccessful) response.body?.string() else null
                MlHttpFetchResult(response.code, finalUrl, body)
            }
        } catch (_: Exception) {
            MlHttpFetchResult(0, url, null)
        }
    }

    internal fun parseStorefrontHtml(html: String): List<ProductOffer> {
        val collected = LinkedHashMap<String, ProductOffer>()

        // 1. Scan ANY <script ... type="application/json"> or <script id="__PRELOADED_STATE__"> containing polycards/results
        val jsonScriptRegex = Regex(
            """<script[^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        jsonScriptRegex.findAll(html).forEach { match ->
            if (collected.size >= 36) return@forEach
            val fullTag = match.value
            val body = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (body.length < 100) return@forEach

            if (fullTag.contains("application/ld+json", ignoreCase = true)) {
                if (body.startsWith("{")) {
                    runCatching { parseJsonLdObject(JSONObject(body), collected) }
                } else if (body.startsWith("[")) {
                    runCatching {
                        val arr = JSONArray(body)
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { parseJsonLdObject(it, collected) }
                        }
                    }
                }
            } else if (body.contains("\"polycard\"") || body.contains("\"current_price\"") || body.contains("\"results\"")) {
                if (body.startsWith("{")) {
                    runCatching { extractPolycardsRecursively(JSONObject(body), collected, depth = 0) }
                } else {
                    extractBalancedJsonAfter(body, "__PRELOADED_STATE__")?.let { jsonText ->
                        runCatching { extractPolycardsRecursively(JSONObject(jsonText), collected, depth = 0) }
                    }
                }
            }
        }

        // 2. Direct SSR HTML parser for poly-card / ui-search-layout__item / promotion-item cards
        if (collected.size < 10) {
            parsePolyCardHtml(html, collected)
        }

        return collected.values.toList()
    }

    private fun extractBalancedJsonAfter(source: String, marker: String): String? {
        val idx = source.indexOf(marker)
        if (idx < 0) return null
        val start = source.indexOf('{', idx + marker.length)
        if (start < 0 || start - idx > 120) return null
        var depth = 0
        var inString = false
        var escape = false
        val limit = (start + 1_800_000).coerceAtMost(source.length)
        for (i in start until limit) {
            val c = source[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\' && inString) {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == '{') depth++
                else if (c == '}') {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
        }
        return null
    }

    internal fun parsePolyCardHtml(html: String, out: MutableMap<String, ProductOffer>) {
        // Prefer splitting by outer list items first; fall back to poly-card divs if no <li> items found
        val liChunks = html.split(
            Regex("""(?=<li\b[^>]*class="[^"]*(?:ui-search-layout__item|promotion-item)[^"]*")"""),
        ).drop(1)
        val cardChunks = if (liChunks.isNotEmpty()) {
            liChunks
        } else {
            html.split(Regex("""(?=<div\b[^>]*class="[^"]*\bpoly-card\b[^"]*")""")).drop(1)
        }

        // Attribute-order-independent <a> extractor!
        val anchorRegex = Regex(
            """<a\b([^>]*)>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val hrefRegex = Regex("""href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val classRegex = Regex("""class=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val headingRegex = Regex(
            """<h[23]\b[^>]*class=["'][^"']*(?:poly-component__title|ui-search-item__title|promotion-item__title)[^"']*["'][^>]*>(.*?)</h[23]>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val imageRegex = Regex(
            """(?:data-src|src)=["'](https://http2\.mlstatic\.com/D_[^"']+\.(?:webp|jpg|jpeg|png)[^"']*)["']""",
            RegexOption.IGNORE_CASE,
        )
        val prevBlockRegex = Regex(
            """<s\b[^>]*andes-money-amount--previous[^>]*>.*?</s>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val prevPriceRegex = Regex(
            """andes-money-amount--previous.*?andes-money-amount__fraction[^>]*>([\d.]+)<""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val currentPriceBlockRegex = Regex(
            """(?:poly-price__current|ui-search-price__second-line|promotion-item__price).*?andes-money-amount__fraction[^>]*>([\d.]+)<(?:.*?andes-money-amount__cents[^>]*>(\d{2})<)?""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val fractionWithCentsRegex = Regex(
            """andes-money-amount__fraction[^>]*>([\d.]+)<(?:.{0,220}?andes-money-amount__cents[^>]*>(\d{2})<)?""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )

        val explicitProdIdRegex = Regex("""(?:/p/|(?:product_id|productId|catalog_product_id)(?:=|%3D|["']\s*:\s*["']))(MLB\d{6,14})""", RegexOption.IGNORE_CASE)
        val explicitUpIdRegex = Regex("""(?:/up/|(?:user_product_id|userProductId)(?:=|%3D|["']\s*:\s*["']))(MLBU\d{6,14})""", RegexOption.IGNORE_CASE)
        val explicitItemIdRegex = Regex("""(?:/(MLB-\d{8,14})|(?:wid|item_id|itemId|data-id|data-item-id)(?:=|%3D|["']\s*:\s*["']|=["'])(MLB\d{8,14}))""", RegexOption.IGNORE_CASE)

        for (chunk in cardChunks) {
            if (out.size >= 40) break
            val capped = if (chunk.length > 18_000) chunk.substring(0, 18_000) else chunk

            var bestTitle = ""
            var bestDirectUrl = ""
            var fallbackCandidateUrl = ""

            for (aMatch in anchorRegex.findAll(capped)) {
                val attrs = aMatch.groupValues[1]
                val inner = aMatch.groupValues[2]
                val cls = classRegex.find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                val href = hrefRegex.find(attrs)?.groupValues?.getOrNull(1)?.let { decodeHtml(it) }.orEmpty()

                val isTitleAnchor = cls.contains("poly-component__title") ||
                    cls.contains("ui-search-link__title-card") ||
                    cls.contains("ui-search-item__group__element") ||
                    cls.contains("promotion-item__link-container")

                if (isTitleAnchor) {
                    val cleaned = stripHtmlTags(inner).trim()
                    if (cleaned.length >= 4 && bestTitle.isEmpty()) bestTitle = cleaned
                }

                if (href.isNotBlank()) {
                    val resolved = resolveMercadoLivreProductUrl(rawUrl = href)
                    if (resolved != null) {
                        if (bestDirectUrl.isEmpty() || isTitleAnchor) {
                            bestDirectUrl = resolved
                        }
                        if (bestTitle.isEmpty()) {
                            val cleaned = stripHtmlTags(inner).trim()
                            if (cleaned.length >= 8) bestTitle = cleaned
                        }
                    } else if (fallbackCandidateUrl.isEmpty() &&
                        (isTitleAnchor || href.contains("click1.mercadolivre", ignoreCase = true))
                    ) {
                        fallbackCandidateUrl = href
                    }
                }
            }

            if (bestTitle.length < 4) {
                val headingInner = headingRegex.find(capped)?.groupValues?.getOrNull(1).orEmpty()
                val cleaned = stripHtmlTags(headingInner).trim()
                if (cleaned.length >= 4) bestTitle = cleaned
            }

            val chunkProductId = explicitProdIdRegex.find(capped)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            val chunkUpId = explicitUpIdRegex.find(capped)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            val chunkItemMatch = explicitItemIdRegex.find(capped)
            val chunkItemId = (chunkItemMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: chunkItemMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() })
                ?.replace("-", "")
                ?.uppercase(Locale.US)
                ?: chunkUpId

            val finalUrl = bestDirectUrl.ifBlank {
                resolveMercadoLivreProductUrl(
                    rawUrl = fallbackCandidateUrl,
                    itemId = chunkItemId,
                    productId = chunkProductId,
                ).orEmpty()
            }

            if (bestTitle.length < 4 || finalUrl.isBlank()) continue

            val prevPrice = prevPriceRegex.find(capped)?.groupValues?.getOrNull(1)
                ?.let { parseFractionAndCents(it, null) }

            val withoutPrev = prevBlockRegex.replace(capped, " ")
            val currMatch = currentPriceBlockRegex.find(withoutPrev)
                ?: fractionWithCentsRegex.find(withoutPrev)
            val priceBrl = currMatch?.let {
                parseFractionAndCents(it.groupValues[1], it.groupValues.getOrNull(2))
            } ?: continue
            if (priceBrl <= 0.0) continue

            val imageUrl = imageRegex.find(capped)?.groupValues?.getOrNull(1).orEmpty()
            val freeShipping = capped.contains("Frete grátis", ignoreCase = true) ||
                capped.contains("Envio grátis", ignoreCase = true)

            val idMatch = Regex("(MLBU\\d+|MLB-?\\d+)").find(finalUrl)
            val extId = idMatch?.value?.replace("-", "")
                ?: chunkItemId
                ?: chunkProductId
                ?: finalUrl.hashCode().toString()

            val offer = ProductOffer(
                id = "${StoreType.MERCADO_LIVRE.id}_$extId",
                externalId = extId,
                store = StoreType.MERCADO_LIVRE,
                title = bestTitle,
                priceBrl = priceBrl,
                originalPriceBrl = prevPrice?.takeIf { it > priceBrl },
                imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(imageUrl),
                rawUrl = finalUrl,
                affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, finalUrl),
                freeShipping = freeShipping,
            )
            out.putIfAbsent(offer.id, offer)
        }
    }

    private fun parseFractionAndCents(fraction: String, cents: String?): Double? {
        val whole = fraction.replace(".", "").trim()
        if (whole.isEmpty()) return null
        val c = cents?.trim()?.takeIf { it.length == 2 } ?: "00"
        return "$whole.$c".toDoubleOrNull()
    }

    private fun stripHtmlTags(raw: String): String {
        val withoutTags = raw.replace(Regex("<[^>]+>"), " ")
        return decodeHtml(withoutTags).replace(Regex("\\s+"), " ")
    }

    private fun decodeHtml(input: String): String {
        return runCatching {
            Html.fromHtml(input, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrElse {
            input.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
    }

    private fun extractPolycardsRecursively(
        node: Any?,
        out: MutableMap<String, ProductOffer>,
        depth: Int,
    ) {
        if (node == null || depth > 14 || out.size >= 40) return
        when (node) {
            is JSONObject -> {
                if (node.has("polycard")) {
                    parsePolycardObject(node.optJSONObject("polycard"))?.let { offer ->
                        out.putIfAbsent(offer.id, offer)
                    }
                }
                if (node.has("metadata") && node.has("components")) {
                    parsePolycardObject(node)?.let { offer ->
                        out.putIfAbsent(offer.id, offer)
                    }
                }
                if (node.has("id") && node.has("title") && node.has("price") && node.has("permalink")) {
                    val price = node.optDouble("price", -1.0)
                    val id = node.optString("id")
                    val productId = node.optString("catalog_product_id").ifBlank { node.optString("product_id") }
                    val title = node.optString("title")
                    val resolvedPermalink = resolveMercadoLivreProductUrl(
                        rawUrl = node.optString("permalink"),
                        itemId = id,
                        productId = productId,
                    )
                    if (price > 0.0 && id.isNotBlank() && title.isNotBlank() && resolvedPermalink != null) {
                        val orig = node.optDouble("original_price", -1.0).takeIf { it > price }
                        val thumb = node.optString("thumbnail").ifBlank { node.optString("picture") }
                            .replace("http://", "https://")
                            .replace("-I.jpg", "-O.jpg")
                        val freeShip = node.optJSONObject("shipping")?.optBoolean("free_shipping", false) == true
                        val offer = ProductOffer(
                            id = "${StoreType.MERCADO_LIVRE.id}_$id",
                            externalId = id,
                            store = StoreType.MERCADO_LIVRE,
                            title = title.trim(),
                            priceBrl = price,
                            originalPriceBrl = orig,
                            imageUrl = thumb,
                            rawUrl = resolvedPermalink,
                            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, resolvedPermalink),
                            freeShipping = freeShip,
                        )
                        out.putIfAbsent(offer.id, offer)
                    }
                }

                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key == "filters" || key == "available_filters" || key == "translations") continue
                    extractPolycardsRecursively(node.opt(key), out, depth + 1)
                }
            }

            is JSONArray -> {
                for (i in 0 until node.length()) {
                    extractPolycardsRecursively(node.opt(i), out, depth + 1)
                }
            }

            else -> Unit
        }
    }

    private fun parsePolycardObject(polycard: JSONObject?): ProductOffer? {
        if (polycard == null) return null
        val metadata = polycard.optJSONObject("metadata") ?: return null
        val metaId = metadata.optString("id").trim()
        val metaProductId = metadata.optString("product_id").trim()
            .ifBlank { metadata.optString("catalog_product_id").trim() }
        val metaUserProductId = metadata.optString("user_product_id").trim()
        val id = metaId.ifBlank { metaProductId.ifBlank { metaUserProductId } }
        if (id.isBlank()) return null

        val fullUrl = resolveMercadoLivreProductUrl(
            rawUrl = metadata.optString("url"),
            urlParams = metadata.optString("url_params"),
            urlFragments = metadata.optString("url_fragments"),
            itemId = metaId.ifBlank { metaUserProductId },
            productId = metaProductId,
        ) ?: return null

        val components = polycard.optJSONArray("components") ?: return null
        var title: String? = null
        var price: Double? = null
        var originalPrice: Double? = null
        var freeShipping = false
        var sellerName: String? = null
        var couponLabel: String? = null

        for (i in 0 until components.length()) {
            val comp = components.optJSONObject(i) ?: continue
            val compType = comp.optString("type")
            when (compType) {
                "title" -> {
                    title = comp.optJSONObject("title")?.optString("text")?.takeIf { it.isNotBlank() }
                }
                "price" -> {
                    val priceObj = comp.optJSONObject("price")
                    val current = priceObj?.optJSONObject("current_price")?.optDouble("value", -1.0)
                    if (current != null && current > 0.0) price = current
                    val prev = priceObj?.optJSONObject("previous_price")?.optDouble("value", -1.0)
                    if (prev != null && prev > 0.0) originalPrice = prev
                }
                "shipping" -> {
                    val text = comp.optJSONObject("shipping")?.optString("text").orEmpty().lowercase()
                    if (text.contains("grátis") || text.contains("gratis")) freeShipping = true
                }
                "seller" -> {
                    sellerName = comp.optJSONObject("seller")?.optString("text")?.takeIf { it.isNotBlank() }
                }
                "coupons", "coupon", "rebate", "label", "pill", "highlight", "badge", "promotions" -> {
                    if (couponLabel == null) {
                        val nested = comp.optJSONObject(compType)
                        val candidate = nested?.optString("text")?.takeIf { it.isNotBlank() }
                            ?: nested?.optJSONObject("label")?.optString("text")?.takeIf { it.isNotBlank() }
                            ?: comp.optJSONObject("label")?.optString("text")?.takeIf { it.isNotBlank() }
                            ?: comp.optString("text").takeIf { it.isNotBlank() }
                        val explicitCouponType = compType == "coupons" || compType == "coupon"
                        couponLabel = normalizeMercadoLivreCouponLabel(
                            raw = candidate,
                            fromExplicitCouponComponent = explicitCouponType,
                        )
                    }
                }
            }
        }

        val finalTitle = title ?: return null
        val finalPrice = price ?: return null

        val picId = polycard.optJSONObject("pictures")
            ?.optJSONArray("pictures")
            ?.optJSONObject(0)
            ?.optString("id")
            .orEmpty()
        val imageUrl = if (picId.isNotBlank()) {
            "https://http2.mlstatic.com/D_NQ_NP_$picId-O.webp"
        } else {
            ""
        }

        return ProductOffer(
            id = "${StoreType.MERCADO_LIVRE.id}_$id",
            externalId = id,
            store = StoreType.MERCADO_LIVRE,
            title = finalTitle.trim(),
            priceBrl = finalPrice,
            originalPriceBrl = originalPrice?.takeIf { it > finalPrice },
            imageUrl = imageUrl,
            rawUrl = fullUrl,
            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, fullUrl),
            sellerName = sellerName,
            freeShipping = freeShipping,
            couponLabel = couponLabel,
        )
    }

    private fun parseJsonLdObject(obj: JSONObject, out: MutableMap<String, ProductOffer>) {
        val type = obj.optString("@type")
        if (type.equals("ItemList", ignoreCase = true)) {
            val elements = obj.optJSONArray("itemListElement") ?: return
            for (i in 0 until elements.length()) {
                val elem = elements.optJSONObject(i) ?: continue
                val item = elem.optJSONObject("item") ?: elem
                parseJsonLdProduct(item)?.let { out.putIfAbsent(it.id, it) }
            }
        } else if (type.equals("Product", ignoreCase = true)) {
            parseJsonLdProduct(obj)?.let { out.putIfAbsent(it.id, it) }
        } else if (obj.has("@graph")) {
            val graph = obj.optJSONArray("@graph") ?: return
            for (i in 0 until graph.length()) {
                graph.optJSONObject(i)?.let { parseJsonLdObject(it, out) }
            }
        }
    }

    private fun parseJsonLdProduct(obj: JSONObject): ProductOffer? {
        val name = obj.optString("name").trim().ifBlank { return null }
        val offers = obj.optJSONObject("offers") ?: return null
        val price = offers.optDouble("price", -1.0)
            .takeIf { it > 0.0 }
            ?: offers.optString("price").toDoubleOrNull()?.takeIf { it > 0.0 }
            ?: return null
        val rawUrl = offers.optString("url").ifBlank { obj.optString("url") }
        val sku = obj.optString("sku").trim()
        val url = resolveMercadoLivreProductUrl(
            rawUrl = rawUrl,
            itemId = sku.takeIf { it.startsWith("MLB", ignoreCase = true) },
        ) ?: return null
        val image = when (val img = obj.opt("image")) {
            is String -> img
            is JSONArray -> img.optString(0)
            null -> ""
            else -> ""
        }
        val idMatch = Regex("(MLBU\\d+|MLB-?\\d+)").find(url)
        val extId = idMatch?.value?.replace("-", "")
            ?: sku.takeIf { it.isNotBlank() }
            ?: url.hashCode().toString()

        return ProductOffer(
            id = "${StoreType.MERCADO_LIVRE.id}_$extId",
            externalId = extId,
            store = StoreType.MERCADO_LIVRE,
            title = name,
            priceBrl = price,
            imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(image),
            rawUrl = url,
            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, url),
        )
    }

    internal fun extractSingleProductPriceFromHtml(html: String): Double? {
        // 1. Schema.org <meta itemprop="price" content="..."> (attribute-order independent)
        val metaTagRegex = Regex("""<meta\b[^>]+>""", RegexOption.IGNORE_CASE)
        val contentAttrRegex = Regex("""content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (tag in metaTagRegex.findAll(html)) {
            val rawTag = tag.value
            val isPriceMeta = rawTag.contains("itemprop=\"price\"", ignoreCase = true) ||
                rawTag.contains("itemprop='price'", ignoreCase = true) ||
                rawTag.contains("product:price:amount", ignoreCase = true) ||
                rawTag.contains("twitter:data1", ignoreCase = true)
            if (!isPriceMeta) continue
            val contentVal = contentAttrRegex.find(rawTag)?.groupValues?.getOrNull(1)?.trim() ?: continue
            parseFlexibleBrlString(contentVal)?.let { return it }
        }

        // 2. Embedded JSON-LD / Polycards / SSR HTML
        val offers = parseStorefrontHtml(html)
        offers.firstOrNull { it.priceBrl > 0.0 }?.let { return it.priceBrl }

        // 3. Structured current_price / price.amount JSON snippets
        val structuredPriceRegexes = listOf(
            Regex(""""current_price"\s*:\s*\{\s*"value"\s*:\s*(\d+(?:\.\d{1,2})?)"""),
            Regex(""""price"\s*:\s*\{\s*"amount"\s*:\s*(\d+(?:\.\d{1,2})?)"""),
            Regex(""""lowPrice"\s*:\s*"?(\d+(?:\.\d{1,2})?)"?"""),
            Regex(""""price"\s*:\s*"?(\d+(?:\.\d{1,2})?)"?"""),
        )
        for (rx in structuredPriceRegexes) {
            rx.find(html)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let {
                return it
            }
        }

        // 4. Andes money amount fraction (excluding crossed-out previous price)
        val prevBlockRegex = Regex(
            """<s\b[^>]*andes-money-amount--previous[^>]*>.*?</s>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        val cleaned = prevBlockRegex.replace(html, " ")
        val andesRegex = Regex(
            """andes-money-amount__fraction[^>]*>([\d.]+)<(?:.{0,220}?andes-money-amount__cents[^>]*>(\d{2})<)?""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        andesRegex.find(cleaned)?.let { match ->
            parseFractionAndCents(match.groupValues[1], match.groupValues.getOrNull(2))?.takeIf { it > 0.0 }?.let {
                return it
            }
        }

        // 5. OpenGraph description R$ price fallback
        val ogDescRegex = Regex("""R\$\s*([\d.]+(?:,\d{2})?)""")
        ogDescRegex.find(html)?.groupValues?.getOrNull(1)?.let { parseFlexibleBrlString(it) }?.let {
            return it
        }

        return null
    }

    private fun parseFlexibleBrlString(raw: String): Double? {
        val cleaned = raw.replace("R$", "").trim()
        if (cleaned.isEmpty()) return null
        val normalized = if (cleaned.contains(",") && cleaned.contains(".")) {
            cleaned.replace(".", "").replace(",", ".")
        } else if (cleaned.contains(",")) {
            cleaned.replace(",", ".")
        } else {
            cleaned
        }
        return normalized.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    private fun toMlSlug(query: String): String {
        val normalized = Normalizer.normalize(query.lowercase(Locale.forLanguageTag("pt-BR")), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
            .replace(Regex("\\s+"), "-")
        return URLEncoder.encode(normalized, "UTF-8")
    }

    private suspend fun executeSitesSearchRequest(url: String): Pair<Int, MlSearchResponse?> {
        val token = getAccessTokenOrNull()
        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", "ScanShop-Android/1.0")
        if (token != null) {
            requestBuilder.header("Authorization", "Bearer $token")
        }

        return httpClient.newCall(requestBuilder.build()).execute().use { response ->
            val code = response.code
            if (!response.isSuccessful) {
                if (token != null && (code == 401 || code == 403)) {
                    val publicReq = Request.Builder()
                        .url(url)
                        .get()
                        .header("Accept", "application/json")
                        .header("User-Agent", "ScanShop-Android/1.0")
                        .build()
                    return httpClient.newCall(publicReq).execute().use { pubResp ->
                        val pubCode = pubResp.code
                        if (!pubResp.isSuccessful) return pubCode to null
                        pubCode to pubResp.body?.string()?.let { searchAdapter.fromJson(it) }
                    }
                }
                return code to null
            }
            code to response.body?.string()?.let { searchAdapter.fromJson(it) }
        }
    }

    private fun buildPriceFilterParam(range: PriceRangeFilter): String? {
        val min = range.minBrl?.toLong()
        val max = range.maxBrl?.toLong()
        return when {
            min != null && max != null -> "$min-$max"
            min != null -> "$min-*"
            max != null -> "*-$max"
            else -> null
        }
    }

    private fun MlSearchItem.toProductOffer(): ProductOffer? {
        val currentPrice = price?.takeIf { it > 0.0 } ?: return null
        val link = resolveMercadoLivreProductUrl(
            rawUrl = permalink,
            itemId = id,
        ) ?: return null
        val highResImage = thumbnail
            ?.replace("http://", "https://")
            ?.replace("-I.jpg", "-O.jpg")
            .orEmpty()

        return ProductOffer(
            id = "${StoreType.MERCADO_LIVRE.id}_$id",
            externalId = id,
            store = StoreType.MERCADO_LIVRE,
            title = title.trim(),
            priceBrl = currentPrice,
            originalPriceBrl = originalPrice?.takeIf { it > currentPrice },
            imageUrl = highResImage,
            rawUrl = link,
            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(
                store = StoreType.MERCADO_LIVRE,
                rawUrl = link,
            ),
            sellerName = officialStoreName ?: seller?.nickname,
            freeShipping = shipping?.freeShipping == true,
            soldCount = soldQuantity,
        )
    }

    companion object {
        private val ML_HOST_PREFIXES = listOf(
            "www.mercadolivre.com.br/",
            "mercadolivre.com.br/",
            "produto.mercadolivre.com.br/",
            "articulo.mercadolibre.com.br/",
            "www.mercadolibre.com.br/",
            "mercadolibre.com.br/",
            "meli.la/",
            "click1.mercadolivre.com.br/",
        )

        private val NON_PRODUCT_PATH_PREFIXES = listOf(
            "/ofertas",
            "/promocoes",
            "/gz",
            "/jm",
            "/c",
            "/s",
            "/navigation",
            "/account-verification",
            "/mclics",
        )

        private val WID_REGEX = Regex(
            """(?:^|[?&#])(?:wid|item_id)(?:=|%3D)(MLB\d{8,14})""",
            RegexOption.IGNORE_CASE,
        )
        private val DIRECT_P_ID_REGEX = Regex("""/p/(MLB\d{5,14})(?:/|$)""", RegexOption.IGNORE_CASE)
        private val DIRECT_UP_ID_REGEX = Regex("""/up/(MLBU\d{6,14})(?:/|$)""", RegexOption.IGNORE_CASE)
        private val DIRECT_ITEM_PATH_REGEX = Regex("""/MLB-?(\d{8,14})(?:[-/_]|$)""", RegexOption.IGNORE_CASE)
        private val REDIRECT_PARAM_REGEX = Regex("""(?:^|[?&])(?:url|redirect|target|go)=([^&#]+)""", RegexOption.IGNORE_CASE)
        private val CLEAN_PROD_ID_REGEX = Regex("""^MLB\d{5,14}$""")
        private val CLEAN_ITEM_ID_REGEX = Regex("""^MLB\d{9,14}$""")
        private val CLEAN_UP_ID_REGEX = Regex("""^MLBU\d{6,14}$""")

        /**
         * Resolves any Mercado Livre storefront/polycard/JSON-LD link into a clean, direct
         * product listing URL (`https://www.mercadolivre.com.br/p/...`, `/up/MLBU...`, or
         * `https://produto.mercadolivre.com.br/MLB-...`).
         *
         * Rejects ad-click trackers (`click1.mercadolivre.com.br`), hub pages (`/ofertas`, `/c/`),
         * `meli://` deep links, and relative slugs without falling back to the homepage.
         */
        internal fun resolveMercadoLivreProductUrl(
            rawUrl: String?,
            urlParams: String? = null,
            urlFragments: String? = null,
            itemId: String? = null,
            productId: String? = null,
        ): String? {
            val cleanedRaw = rawUrl
                ?.trim()
                ?.replace("\\/", "/")
                ?.replace("&amp;", "&")
                .orEmpty()
            val cleanedParams = urlParams
                ?.trim()
                ?.replace("\\/", "/")
                ?.replace("&amp;", "&")
                .orEmpty()
            val cleanedFragments = urlFragments
                ?.trim()
                ?.replace("\\/", "/")
                ?.replace("&amp;", "&")
                .orEmpty()

            val extractedWid = extractWid(cleanedRaw)
                ?: extractWid(cleanedParams)
                ?: extractWid(cleanedFragments)
            val cleanProductId = normalizeMlId(productId)
            val cleanItemId = normalizeMlId(itemId) ?: extractedWid

            var candidateRaw = cleanedRaw
            if (candidateRaw.contains("click1.mercadolivre", ignoreCase = true)) {
                val embedded = extractEmbeddedMlUrl(candidateRaw) ?: extractEmbeddedMlUrl(cleanedParams)
                if (!embedded.isNullOrBlank()) {
                    candidateRaw = embedded
                }
            }

            val normalizedCandidate = normalizeCandidateUrl(candidateRaw)
            if (normalizedCandidate != null) {
                val directPdp = canonicalizeDirectPdp(
                    candidateUrl = normalizedCandidate,
                    widHint = extractedWid ?: cleanItemId,
                )
                if (directPdp != null) return directPdp
            }

            val fallbackProdId = cleanProductId?.takeIf { CLEAN_PROD_ID_REGEX.matches(it) }
            val fallbackItemId = cleanItemId

            return when {
                fallbackProdId != null -> {
                    val wid = fallbackItemId?.takeIf {
                        CLEAN_ITEM_ID_REGEX.matches(it) && !it.equals(fallbackProdId, ignoreCase = true)
                    }
                    if (wid != null) {
                        "https://www.mercadolivre.com.br/p/$fallbackProdId?wid=$wid"
                    } else {
                        "https://www.mercadolivre.com.br/p/$fallbackProdId"
                    }
                }
                fallbackItemId != null && CLEAN_UP_ID_REGEX.matches(fallbackItemId) -> {
                    "https://www.mercadolivre.com.br/up/$fallbackItemId"
                }
                fallbackItemId != null && CLEAN_ITEM_ID_REGEX.matches(fallbackItemId) -> {
                    "https://produto.mercadolivre.com.br/${fallbackItemId.replaceFirst("MLB", "MLB-")}"
                }
                fallbackItemId != null && CLEAN_PROD_ID_REGEX.matches(fallbackItemId) -> {
                    "https://www.mercadolivre.com.br/p/$fallbackItemId"
                }
                else -> null
            }
        }

        private fun normalizeMlId(raw: String?): String? {
            val cleaned = raw
                ?.trim()
                ?.replace("-", "")
                ?.uppercase(Locale.US)
                .orEmpty()
            return cleaned.takeIf {
                CLEAN_UP_ID_REGEX.matches(it) || CLEAN_PROD_ID_REGEX.matches(it)
            }
        }

        private fun extractWid(source: String): String? {
            if (source.isBlank()) return null
            return WID_REGEX.find(source)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
        }

        private fun extractEmbeddedMlUrl(source: String): String? {
            if (source.isBlank()) return null
            val match = REDIRECT_PARAM_REGEX.find(source) ?: return null
            val encoded = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull() ?: return null
            return decoded.takeIf {
                it.contains("mercadolivre.com.br", ignoreCase = true) ||
                    it.contains("mercadolibre.com.br", ignoreCase = true)
            }
        }

        private fun normalizeCandidateUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val lower = trimmed.lowercase(Locale.US)
            if (lower.startsWith("meli://") ||
                lower.startsWith("javascript:") ||
                lower.startsWith("mailto:") ||
                lower.startsWith("#")
            ) {
                return null
            }
            return when {
                lower.startsWith("https://") -> trimmed
                lower.startsWith("http://") -> "https://" + trimmed.substring(7)
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("/") -> "https://www.mercadolivre.com.br$trimmed"
                ML_HOST_PREFIXES.any { lower.startsWith(it) } -> "https://$trimmed"
                lower.contains("/p/mlb") || lower.contains("/up/mlbu") -> "https://www.mercadolivre.com.br/$trimmed"
                trimmed.startsWith("MLB-", ignoreCase = true) -> "https://produto.mercadolivre.com.br/$trimmed"
                else -> null
            }
        }

        private fun canonicalizeDirectPdp(candidateUrl: String, widHint: String?): String? {
            val withoutFragment = candidateUrl.substringBefore('#')
            val basePart = withoutFragment.substringBefore('?').replace(" ", "%20")
            val uri = runCatching { URI(basePart) }.getOrNull() ?: return null
            val host = uri.host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return null

            val isMercadoLivreHost = host == "mercadolivre.com.br" ||
                host.endsWith(".mercadolivre.com.br") ||
                host == "mercadolibre.com.br" ||
                host.endsWith(".mercadolibre.com.br") ||
                host == "meli.la"
            if (!isMercadoLivreHost) return null

            if (host.startsWith("click1.") ||
                host.startsWith("lista.") ||
                host.startsWith("listado.") ||
                host.startsWith("myaccount.")
            ) {
                return null
            }

            val rawPath = uri.rawPath.orEmpty().trimEnd('/')
            if (rawPath.isBlank()) return null
            val lowerPath = rawPath.lowercase(Locale.US)
            if (NON_PRODUCT_PATH_PREFIXES.any { lowerPath == it || lowerPath.startsWith("$it/") }) {
                return null
            }

            val pMatch = DIRECT_P_ID_REGEX.find(rawPath)
            val upMatch = DIRECT_UP_ID_REGEX.find(rawPath)
            val itemPathMatch = DIRECT_ITEM_PATH_REGEX.find(rawPath)
            val isProdutoHostPdp = (host.startsWith("produto.") || host.startsWith("articulo.")) &&
                rawPath.contains("MLB", ignoreCase = true)
            val isMeliShortLink = host == "meli.la" && rawPath.length > 2

            if (pMatch == null && upMatch == null && itemPathMatch == null && !isProdutoHostPdp && !isMeliShortLink) {
                return null
            }

            val cleanBase = "https://$host$rawPath"
            val pageCatalogId = pMatch?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
            val cleanWid = widHint?.takeIf { CLEAN_ITEM_ID_REGEX.matches(it) }
            return if ((pMatch != null || upMatch != null) &&
                cleanWid != null &&
                !cleanWid.equals(pageCatalogId, ignoreCase = true)
            ) {
                "$cleanBase?wid=$cleanWid"
            } else {
                cleanBase
            }
        }

        internal fun normalizeMercadoLivreCouponLabel(
            raw: String?,
            fromExplicitCouponComponent: Boolean = false,
        ): String? {
            val cleaned = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (cleaned.isBlank() || cleaned.length > 44) return null
            val lower = cleaned.lowercase(Locale.forLanguageTag("pt-BR"))
            val mentionsCoupon = lower.contains("cupom") || lower.contains("cupon")
            if (!mentionsCoupon) {
                if (!fromExplicitCouponComponent) return null
                val hasValue = lower.contains("%") || lower.contains("r$") || lower.contains("off")
                if (!hasValue) return null
                return "Cupom $cleaned"
            }
            return cleaned.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.forLanguageTag("pt-BR")) else ch.toString()
            }
        }

        internal fun offerToMercadoLivreCoupon(offer: ProductOffer): CouponOffer? {
            if (offer.title.isBlank() || offer.priceBrl <= 0.0 || offer.affiliateUrl.isBlank()) {
                return null
            }
            val listingCoupon = offer.couponLabel?.trim()?.takeIf { it.isNotBlank() }
            val discountPct = offer.discountPercent?.takeIf { it in 1..95 }
            val badge = when {
                listingCoupon != null -> listingCoupon
                discountPct != null -> "$discountPct% OFF"
                else -> "Oferta ML"
            }
            val seller = offer.sellerName?.trim()?.takeIf { it.isNotBlank() }
            val subtitle = listOfNotNull(
                if (offer.freeShipping) "Frete grátis" else null,
                seller,
            ).joinToString(" • ").takeIf { it.isNotBlank() }

            return CouponOffer(
                id = "ml_deal_${offer.externalId}",
                store = StoreType.MERCADO_LIVRE,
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
                hasListingCoupon = listingCoupon != null,
            )
        }
    }
}
