package com.example.data.remote

import android.text.Html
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
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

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
    private val authManager: MercadoLivreAuthManager? = null,
) {
    private val tokenMutex = Mutex()
    private var cachedToken: String? = null
    private var tokenExpiresAtMs: Long = 0L

    private val tokenAdapter = moshi.adapter(MlTokenResponse::class.java)
    private val searchAdapter = moshi.adapter(MlSearchResponse::class.java)
    private val itemDetailAdapter = moshi.adapter(MlItemDetail::class.java)

    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private suspend fun getAccessTokenOrNull(): String? {
        // Prefer user OAuth token (Authorization Code + PKCE) when connected — unlocks /sites/MLB/search & buy_box_winner prices!
        authManager?.getValidUserAccessToken()?.let { userToken ->
            return userToken
        }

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
            // Tier 1: Official /sites/MLB/search API (Bearer OAuth token)
            val (apiStatus, apiResult) = searchViaSitesApi(query, sort, priceRange, page, pageSize)
            if (apiResult != null) {
                return@withContext apiResult
            }

            // Tier 2: Live Mercado Livre Brasil storefront search (fast single request)
            val (webDiag, storefrontOffers) = searchViaLiveStorefront(query, sort, priceRange, page)
            if (storefrontOffers.isNotEmpty()) {
                return@withContext StorePageResult(
                    store = StoreType.MERCADO_LIVRE,
                    items = storefrontOffers,
                    page = page,
                    hasNextPage = storefrontOffers.size >= 10 && page < 8,
                    error = null,
                )
            }

            // Tier 3: Official Catalog API /products/search (with domain_discovery & multi-pass) + API/PDP price hydration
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

            // Tier 3b: Always attempt live /p/{MLB...} PDP hydration (even if lista.mercadolivre.com.br hit verify,
            // PDP pages frequently expose JSON-LD / OpenGraph / meta price tags). Never emit unpriced stubs!
            if (catalogOutcome.stubs.isNotEmpty()) {
                val hydrated = hydrateCatalogStubsFromWeb(catalogOutcome.stubs.take(18))
                    .filter { offer ->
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
                    StoreError.Network(
                        "Mercado Livre não retornou preços nesta rede (API:$apiStatus · Cat:${catalogOutcome.statusCode}/${catalogOutcome.stubs.size} · Web:$webDiag).",
                    )
                } else {
                    null
                },
            )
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
     * Fetches live diversified weekly promotions across Mercado Livre Brazil categories,
     * guaranteeing at least 20 varied initial offers in R$ when category is ALL.
     */
    suspend fun fetchWeeklyPromotions(
        category: PromoCategory,
        page: Int,
    ): StorePageResult = withContext(Dispatchers.IO) {
        try {
            val collected = LinkedHashMap<String, ProductOffer>()

            // Tier 1: Official /sites/MLB/search with discount filter
            if (category == PromoCategory.ALL) {
                val categoriesToQuery = listOf(
                    "MLB1051", "MLB1648", "MLB1000", "MLB1574", "MLB263532", "MLB1276",
                )
                val perCatLimit = 6
                val offset = (page - 1).coerceAtLeast(0) * perCatLimit

                for (catId in categoriesToQuery) {
                    val url = "https://api.mercadolibre.com/sites/MLB/search".toHttpUrl().newBuilder()
                        .addQueryParameter("category", catId)
                        .addQueryParameter("discount", "10-100")
                        .addQueryParameter("limit", perCatLimit.toString())
                        .addQueryParameter("offset", offset.toString())
                        .build()
                        .toString()

                    val (_, resp) = executeSitesSearchRequest(url)
                    if (resp == null) break
                    resp.results.mapNotNull { it.toProductOffer() }.forEach { offer ->
                        collected.putIfAbsent(offer.id, offer)
                    }
                }
            } else {
                val limit = 24
                val offset = (page - 1).coerceAtLeast(0) * limit
                val urlBuilder = "https://api.mercadolibre.com/sites/MLB/search".toHttpUrl().newBuilder()
                    .addQueryParameter("discount", "5-100")
                    .addQueryParameter("limit", limit.toString())
                    .addQueryParameter("offset", offset.toString())
                if (category.mlCategoryId != null) {
                    urlBuilder.addQueryParameter("category", category.mlCategoryId)
                } else {
                    urlBuilder.addQueryParameter("q", category.queryKeywords.firstOrNull() ?: "oferta")
                }
                executeSitesSearchRequest(urlBuilder.build().toString())
                    .second
                    ?.results
                    ?.mapNotNull { it.toProductOffer() }
                    ?.forEach { collected.putIfAbsent(it.id, it) }
            }

            // Tier 1b: Official /highlights/MLB/category/{id} + batch /items?ids=... & PDP hydration
            if (collected.size < 20) {
                val token = getAccessTokenOrNull()
                if (token != null) {
                    val highlightCats = if (category == PromoCategory.ALL) {
                        listOf("MLB1051", "MLB1648", "MLB1000", "MLB1574", "MLB263532", "MLB1276")
                    } else {
                        listOfNotNull(category.mlCategoryId)
                    }
                    if (highlightCats.isNotEmpty()) {
                        fetchPricedOffersFromHighlights(highlightCats, page, token)
                            .forEach { offer ->
                                if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                            }
                    }
                }
            }

            // Tier 2 & 3 Fallback when PolicyAgent blocks /sites/MLB/search:
            if (collected.size < 20) {
                if (category == PromoCategory.ALL) {
                    fetchFromLiveOffersPage(page).forEach { offer ->
                        if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                    }
                }

                if (collected.size < 20) {
                    val keywords = category.queryKeywords
                    val queriesForPage = if (category == PromoCategory.ALL) {
                        keywords
                    } else {
                        listOf(keywords[(page - 1) % keywords.size])
                    }

                    coroutineScope {
                        val batches = queriesForPage.map { kw ->
                            async {
                                val (_, live) = searchViaLiveStorefront(
                                    query = kw,
                                    sort = SortOption.RELEVANCE,
                                    priceRange = PriceRangeFilter(),
                                    page = if (category == PromoCategory.ALL) page else ((page - 1) / keywords.size) + 1,
                                )
                                if (live.isNotEmpty()) {
                                    live.filter { it.priceBrl > 0.0 }.take(8)
                                } else {
                                    val cat = searchViaCatalogApi(kw, page, 10)
                                    val priced = cat.pricedOffers.filter { it.priceBrl > 0.0 }
                                    if (priced.isNotEmpty()) {
                                        priced
                                    } else {
                                        // Always attempt real R$ PDP hydration; never emit unpriced stubs!
                                        hydrateCatalogStubsFromWeb(cat.stubs.take(8))
                                            .filter { it.priceBrl > 0.0 }
                                    }
                                }
                            }
                        }.awaitAll()

                        val maxLen = batches.maxOfOrNull { it.size } ?: 0
                        for (idx in 0 until maxLen) {
                            for (batch in batches) {
                                batch.getOrNull(idx)?.let { offer ->
                                    if (offer.priceBrl > 0.0) collected.putIfAbsent(offer.id, offer)
                                }
                            }
                        }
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

            // 3. Live product page JSON-LD / meta price check
            val pageUrl = if (externalId.startsWith("MLB")) {
                "https://www.mercadolivre.com.br/p/$externalId"
            } else {
                "https://produto.mercadolivre.com.br/MLB-$externalId"
            }
            val html = fetchHtml(pageUrl).body ?: return@withContext null
            extractSingleProductPriceFromHtml(html)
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
        val html = fetchHtml(permalink).body ?: return null
        val parsed = parseStorefrontHtml(html).firstOrNull { it.priceBrl > 0.0 }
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

    private suspend fun hydrateCatalogStubsFromWeb(stubs: List<JSONObject>): List<ProductOffer> = coroutineScope {
        stubs.map { stub ->
            async {
                val prodId = stub.optString("id").ifBlank { return@async null }
                val name = stub.optString("name").trim().ifBlank { return@async null }
                val permalink = stub.optString("permalink").ifBlank {
                    "https://www.mercadolivre.com.br/p/$prodId"
                }
                val fetched = fetchHtml(permalink)
                val html = fetched.body ?: return@async null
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

        val permalink = obj.optString("permalink").ifBlank {
            "https://www.mercadolivre.com.br/p/$id"
        }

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

    private fun searchViaLiveStorefront(
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
    ): Pair<String, List<ProductOffer>> {
        val slug = toMlSlug(query)
        if (slug.isBlank()) return "0" to emptyList()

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

        val fetched = fetchHtml(urlBuilder.toString())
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

    private fun fetchFromLiveOffersPage(page: Int): List<ProductOffer> {
        val url = "https://www.mercadolivre.com.br/ofertas?page=$page"
        val html = fetchHtml(url).body ?: return emptyList()
        return parseStorefrontHtml(html)
    }

    private fun fetchHtml(url: String): MlHttpFetchResult {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", desktopUserAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
            .header("Accept-Language", "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Sec-Fetch-User", "?1")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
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

        for (chunk in cardChunks) {
            if (out.size >= 40) break
            val capped = if (chunk.length > 18_000) chunk.substring(0, 18_000) else chunk

            var bestTitle = ""
            var bestUrl = ""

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
                    if (href.contains("mercadolivre.com.br") && bestUrl.isEmpty()) bestUrl = href
                } else if (bestUrl.isEmpty() && href.contains("mercadolivre.com.br") &&
                    (href.contains("/MLB") || href.contains("/p/MLB") || href.contains("click1.mercadolivre"))
                ) {
                    bestUrl = href
                    val cleaned = stripHtmlTags(inner).trim()
                    if (cleaned.length >= 8 && bestTitle.isEmpty()) bestTitle = cleaned
                }
            }

            if (bestTitle.length < 4) {
                val headingInner = headingRegex.find(capped)?.groupValues?.getOrNull(1).orEmpty()
                val cleaned = stripHtmlTags(headingInner).trim()
                if (cleaned.length >= 4) bestTitle = cleaned
            }

            if (bestTitle.length < 4 || bestUrl.isBlank()) continue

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

            val idMatch = Regex("MLB[-]?(\\d+)").find(bestUrl)
            val extId = idMatch?.value?.replace("-", "") ?: bestUrl.hashCode().toString()

            val offer = ProductOffer(
                id = "${StoreType.MERCADO_LIVRE.id}_$extId",
                externalId = extId,
                store = StoreType.MERCADO_LIVRE,
                title = bestTitle,
                priceBrl = priceBrl,
                originalPriceBrl = prevPrice?.takeIf { it > priceBrl },
                imageUrl = AffiliateLinkBuilder.normalizeHttpsUrl(imageUrl),
                rawUrl = bestUrl,
                affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, bestUrl),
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
                    val title = node.optString("title")
                    val permalink = node.optString("permalink")
                    if (price > 0.0 && id.isNotBlank() && title.isNotBlank() && permalink.contains("mercadolivre")) {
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
                            rawUrl = permalink,
                            affiliateUrl = AffiliateLinkBuilder.buildAffiliateUrl(StoreType.MERCADO_LIVRE, permalink),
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
        val id = metadata.optString("id").ifBlank { metadata.optString("product_id") }
        if (id.isBlank()) return null

        val rawUrlPath = metadata.optString("url").ifBlank { return null }
        val fullUrl = when {
            rawUrlPath.startsWith("http") -> rawUrlPath
            rawUrlPath.startsWith("//") -> "https:$rawUrlPath"
            rawUrlPath.startsWith("/") -> "https://www.mercadolivre.com.br$rawUrlPath"
            else -> "https://$rawUrlPath"
        }

        val components = polycard.optJSONArray("components") ?: return null
        var title: String? = null
        var price: Double? = null
        var originalPrice: Double? = null
        var freeShipping = false
        var sellerName: String? = null

        for (i in 0 until components.length()) {
            val comp = components.optJSONObject(i) ?: continue
            when (comp.optString("type")) {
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
        val url = offers.optString("url").ifBlank { obj.optString("url") }.ifBlank { return null }
        val image = when (val img = obj.opt("image")) {
            is String -> img
            is JSONArray -> img.optString(0)
            null -> ""
            else -> ""
        }
        val idMatch = Regex("MLB[-]?(\\d+)").find(url)
        val extId = idMatch?.value?.replace("-", "") ?: url.hashCode().toString()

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
        val link = permalink?.takeIf { it.isNotBlank() } ?: return null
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
}
