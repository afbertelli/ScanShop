package com.example.data.repository

import com.example.data.remote.AliExpressAffiliateClient
import com.example.data.remote.MercadoLivreClient
import com.example.data.remote.ShopeeAffiliateClient
import com.example.domain.logic.IntentParser
import com.example.domain.model.CouponPageResult
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.ProductOffer
import com.example.domain.model.PromoCategory
import com.example.domain.model.SearchIntent
import com.example.domain.model.SortOption
import com.example.domain.model.StoreError
import com.example.domain.model.StorePageResult
import com.example.domain.model.StoreType

class StoreRepository(
    private val mercadoLivreClient: MercadoLivreClient,
    private val shopeeClient: ShopeeAffiliateClient,
    private val aliExpressClient: AliExpressAffiliateClient,
) {
    suspend fun searchStore(
        store: StoreType,
        intent: SearchIntent,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        smartFilterEnabled: Boolean,
        page: Int,
    ): StorePageResult {
        val smartMinFloor = if (smartFilterEnabled && !intent.userWantsAccessory) {
            intent.estimatedMinMainItemPrice
        } else {
            null
        }

        var rawResult = fetchRawStoreSearch(
            store = store,
            query = intent.searchQuery,
            sort = sort,
            priceRange = priceRange,
            page = page,
            effectiveMinPriceBrl = smartMinFloor,
        )

        var activeQuery = intent.searchQuery
        var scoringIntent = intent

        // Progressive query relaxation: if a multi-word Portuguese phrase (e.g. "Bebedouro agua gelada")
        // returns 0 items on AliExpress or hits Shopee [10000], try shorter core/synonym queries.
        if (page == 1 && rawResult.items.isEmpty() && (rawResult.error == null || rawResult.error is StoreError.Empty || store == StoreType.ALIEXPRESS)) {
            val simplifiedQueries = IntentParser.buildSimplifiedQueries(intent)
            for (altQuery in simplifiedQueries) {
                val relaxedRaw = fetchRawStoreSearch(
                    store = store,
                    query = altQuery,
                    sort = sort,
                    priceRange = priceRange,
                    page = 1,
                    effectiveMinPriceBrl = smartMinFloor,
                )
                if (relaxedRaw.items.isNotEmpty()) {
                    rawResult = relaxedRaw
                    activeQuery = altQuery
                    scoringIntent = if (intent.detectedCategory != null) intent else IntentParser.parse(altQuery)
                    break
                }
            }
        }

        if (rawResult.error != null && rawResult.items.isEmpty()) {
            return rawResult
        }

        var scored = filterAndScore(rawResult.items, scoringIntent, priceRange, smartFilterEnabled)

        // Smart recovery when page 1 of a store is saturated with cheap accessories (e.g., 18-20 phone cases
        // for "Galaxy S24", or remotes/mounts/speakers for "smartv"): supplement with high-value sort or synonyms!
        val needsElectronicsRecovery = page == 1 &&
            smartFilterEnabled &&
            !intent.userWantsAccessory &&
            (scored.isEmpty() || (intent.estimatedMinMainItemPrice != null && scored.size < 4))

        if (needsElectronicsRecovery) {
            when (store) {
                StoreType.SHOPEE -> {
                    val candidates = buildList {
                        IntentParser.buildCategoryRecoveryQuery(intent)?.let { add(it) }
                        add(intent.searchQuery)
                        addAll(IntentParser.buildSimplifiedQueries(intent).take(1))
                    }.distinct().take(2)
                    for (recoveryQuery in candidates) {
                        val highValue = shopeeClient.searchHighValueRecovery(
                            query = recoveryQuery,
                            priceRange = priceRange,
                            page = 1,
                            pageSize = 20,
                        )
                        val recovered = filterAndScore(highValue.items, intent, priceRange, smartFilterEnabled = true)
                        if (recovered.isNotEmpty()) {
                            scored = (scored + recovered).distinctBy { it.id }
                            if (rawResult.items.isEmpty()) {
                                rawResult = highValue
                                activeQuery = recoveryQuery
                            }
                            if (scored.size >= 6) break
                        }
                    }
                }

                StoreType.ALIEXPRESS -> {
                    // First try high-value sort on the canonical query to skip cheap remotes/cables/cases
                    val highValueAli = aliExpressClient.searchHighValueRecovery(
                        query = intent.searchQuery,
                        priceRange = priceRange,
                        page = 1,
                        pageSize = 40,
                        effectiveMinPriceBrl = smartMinFloor,
                    )
                    val highRecovered = filterAndScore(highValueAli.items, intent, priceRange, smartFilterEnabled = true)
                    if (highRecovered.isNotEmpty()) {
                        scored = (scored + highRecovered).distinctBy { it.id }
                        if (rawResult.items.isEmpty()) {
                            rawResult = highValueAli
                            activeQuery = intent.searchQuery
                        }
                    }

                    if (scored.size < 4) {
                        val altQueries = (listOfNotNull(
                            IntentParser.buildCategoryRecoveryQuery(intent),
                            IntentParser.buildCoreQueryWithoutSpecs(intent),
                        ) + IntentParser.buildAliExpressEnglishQueries(intent) +
                            IntentParser.buildSimplifiedQueries(intent)).distinct()
                        for (altQuery in altQueries) {
                            val retryRaw = fetchRawStoreSearch(
                                store = store,
                                query = altQuery,
                                sort = sort,
                                priceRange = priceRange,
                                page = 1,
                                effectiveMinPriceBrl = smartMinFloor,
                            )
                            val altIntent = if (intent.detectedCategory != null) intent else IntentParser.parse(altQuery)
                            val retryScored = filterAndScore(retryRaw.items, altIntent, priceRange, smartFilterEnabled = true)
                            if (retryScored.isNotEmpty()) {
                                scored = (scored + retryScored).distinctBy { it.id }
                                if (rawResult.items.isEmpty()) {
                                    rawResult = retryRaw
                                    activeQuery = altQuery
                                    scoringIntent = altIntent
                                }
                                if (scored.size >= 8) break
                            }
                        }
                    }
                }

                StoreType.MERCADO_LIVRE -> {
                    if (scored.isEmpty()) {
                        val altMlQueries = buildList {
                            if (intent.detectedCategory == "Hardware e PC") {
                                add("placa mae ${intent.searchQuery}")
                                add("kit ${intent.searchQuery}")
                            }
                            IntentParser.buildCategoryRecoveryQuery(intent)?.let { add(it) }
                            addAll(IntentParser.buildSimplifiedQueries(intent).take(2))
                        }.distinct()
                        for (altQuery in altMlQueries) {
                            val retryRaw = fetchRawStoreSearch(
                                store = store,
                                query = altQuery,
                                sort = sort,
                                priceRange = priceRange,
                                page = 1,
                                effectiveMinPriceBrl = smartMinFloor,
                            )
                            val retryScored = filterAndScore(retryRaw.items, intent, priceRange, smartFilterEnabled = true)
                            if (retryScored.isNotEmpty()) {
                                rawResult = retryRaw
                                activeQuery = altQuery
                                scored = retryScored
                                break
                            }
                        }
                    }
                }
            }
        }

        var effectivePage = page
        var hasNextPage = rawResult.hasNextPage

        // When page 1 returns too few items (or 0 after smart filtering on Shopee), automatically top up with page 2.
        val topUpCeiling = if (store == StoreType.SHOPEE) 6 else 15
        val shouldTopUpPage2 = page == 1 && hasNextPage && (
            scored.size in 1..topUpCeiling ||
                (store == StoreType.SHOPEE && scored.isEmpty() && rawResult.items.isNotEmpty())
            )
        if (shouldTopUpPage2) {
            val page2Raw = fetchRawStoreSearch(
                store = store,
                query = activeQuery,
                sort = sort,
                priceRange = priceRange,
                page = 2,
                effectiveMinPriceBrl = smartMinFloor,
            )
            if (page2Raw.error == null && page2Raw.items.isNotEmpty()) {
                val page2Scored = filterAndScore(page2Raw.items, scoringIntent, priceRange, smartFilterEnabled)
                scored = (scored + page2Scored).distinctBy { it.id }
                effectivePage = 2
                hasNextPage = page2Raw.hasNextPage
            }
        }

        val sortedItems = sortOffers(scored, sort)
        val error = when {
            sortedItems.isNotEmpty() -> null
            rawResult.error != null -> rawResult.error
            smartFilterEnabled && rawResult.items.isNotEmpty() && page == 1 ->
                StoreError.FilteredOut(rawResult.items.size)
            page == 1 -> StoreError.Empty
            else -> null
        }

        return rawResult.copy(
            items = sortedItems,
            page = effectivePage,
            hasNextPage = hasNextPage && sortedItems.isNotEmpty(),
            error = error,
        )
    }

    private data class CachedResult<T>(
        val value: T,
        val cachedAtMs: Long,
    )

    private val cacheLock = Any()
    private val rawSearchCache = object : LinkedHashMap<String, CachedResult<StorePageResult>>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedResult<StorePageResult>>?): Boolean =
            size > 48
    }
    private val promosCache = object : LinkedHashMap<String, CachedResult<StorePageResult>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedResult<StorePageResult>>?): Boolean =
            size > 24
    }
    private val couponsCache = object : LinkedHashMap<String, CachedResult<CouponPageResult>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedResult<CouponPageResult>>?): Boolean =
            size > 16
    }
    @Volatile
    private var cachedTrends: CachedResult<List<String>>? = null

    private suspend fun fetchRawStoreSearch(
        store: StoreType,
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        effectiveMinPriceBrl: Double? = null,
    ): StorePageResult {
        val normKey = query.trim().lowercase()
        val exactKey = "${store.id}|$normKey|${sort.name}|$page|${priceRange.minBrl}|${priceRange.maxBrl}|$effectiveMinPriceBrl"
        getCached(rawSearchCache, exactKey, SEARCH_CACHE_TTL_MS)?.let { return it }

        // If user narrowed priceRange, reuse the already-cached unfiltered page when available
        if (priceRange.isActive) {
            val baseKey = "${store.id}|$normKey|${sort.name}|$page|null|null|$effectiveMinPriceBrl"
            getCached(rawSearchCache, baseKey, SEARCH_CACHE_TTL_MS)?.let { base ->
                val narrowed = base.items.filter { offer ->
                    if (offer.priceUnavailable) false
                    else {
                        val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
                        val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
                        minOk && maxOk
                    }
                }
                if (narrowed.isNotEmpty()) {
                    return base.copy(items = narrowed, error = null)
                }
            }
        }

        val fresh = when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.search(
                query = query,
                sort = sort,
                priceRange = priceRange,
                page = page,
            )
            StoreType.SHOPEE -> shopeeClient.search(
                query = query,
                sort = sort,
                priceRange = priceRange,
                page = page,
            )
            StoreType.ALIEXPRESS -> aliExpressClient.search(
                query = query,
                sort = sort,
                priceRange = priceRange,
                page = page,
                effectiveMinPriceBrl = effectiveMinPriceBrl,
            )
        }

        if (fresh.error == null && fresh.items.isNotEmpty()) {
            putCached(rawSearchCache, exactKey, fresh)
        }
        return fresh
    }

    private fun filterAndScore(
        items: List<ProductOffer>,
        intent: SearchIntent,
        priceRange: PriceRangeFilter,
        smartFilterEnabled: Boolean,
    ): List<ProductOffer> {
        val scored = items
            .mapNotNull { offer ->
                IntentParser.evaluateAndScore(
                    offer = offer,
                    intent = intent,
                    smartFilterEnabled = smartFilterEnabled,
                )
            }
            .filter { offer ->
                if (offer.priceUnavailable) {
                    !priceRange.isActive
                } else {
                    val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
                    val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
                    minOk && maxOk
                }
            }
        return IntentParser.filterPriceOutliers(
            scoredOffers = scored,
            intent = intent,
            smartFilterEnabled = smartFilterEnabled,
        )
    }

    suspend fun fetchWeeklyPromotions(
        store: StoreType,
        category: PromoCategory,
        page: Int,
        forceRefresh: Boolean = false,
    ): StorePageResult {
        val key = "${store.id}|${category.id}|$page"
        if (!forceRefresh) {
            getCached(promosCache, key, PROMOS_CACHE_TTL_MS)?.let { return it }
        }
        val fresh = when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.fetchWeeklyPromotions(category, page)
            StoreType.SHOPEE -> shopeeClient.fetchWeeklyPromotions(category, page, forceRefresh = forceRefresh)
            StoreType.ALIEXPRESS -> aliExpressClient.fetchWeeklyPromotions(category, page)
        }
        if (fresh.error == null && fresh.items.isNotEmpty()) {
            putCached(promosCache, key, fresh)
        }
        return fresh
    }

    suspend fun fetchCoupons(
        store: StoreType,
        keyword: String? = null,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): CouponPageResult {
        val normKw = keyword?.trim()?.lowercase().orEmpty()
        val key = "${store.id}|$normKw|$page"
        if (!forceRefresh) {
            getCached(couponsCache, key, COUPONS_CACHE_TTL_MS)?.let { return it }
        }
        val fresh = when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.fetchOfficialCoupons(keyword = keyword, page = page)
            StoreType.SHOPEE -> shopeeClient.fetchOfficialCoupons(
                keyword = keyword,
                page = page,
                forceRefresh = forceRefresh,
            )
            StoreType.ALIEXPRESS -> aliExpressClient.fetchOfficialCoupons(keyword = keyword, page = page)
        }
        if (fresh.error == null && fresh.items.isNotEmpty()) {
            putCached(couponsCache, key, fresh)
        }
        return fresh
    }

    suspend fun fetchLiveSearchTrends(): List<String> {
        val now = System.currentTimeMillis()
        cachedTrends?.takeIf { now - it.cachedAtMs <= TRENDS_CACHE_TTL_MS && it.value.isNotEmpty() }?.let {
            return it.value
        }
        val fresh = mercadoLivreClient.fetchLiveTrends()
        if (fresh.isNotEmpty()) {
            cachedTrends = CachedResult(fresh, now)
        }
        return fresh
    }

    private fun <T> getCached(
        map: LinkedHashMap<String, CachedResult<T>>,
        key: String,
        ttlMs: Long,
    ): T? = synchronized(cacheLock) {
        val entry = map[key] ?: return@synchronized null
        if (System.currentTimeMillis() - entry.cachedAtMs > ttlMs) {
            map.remove(key)
            null
        } else {
            entry.value
        }
    }

    private fun <T> putCached(
        map: LinkedHashMap<String, CachedResult<T>>,
        key: String,
        value: T,
    ) = synchronized(cacheLock) {
        map[key] = CachedResult(value, System.currentTimeMillis())
    }

    suspend fun fetchCurrentPrice(store: StoreType, externalId: String): Double? {
        return when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.fetchCurrentPrice(externalId)
            StoreType.SHOPEE -> shopeeClient.fetchCurrentPrice(externalId)
            StoreType.ALIEXPRESS -> aliExpressClient.fetchCurrentPrice(externalId)
        }
    }

    private fun sortOffers(items: List<ProductOffer>, sort: SortOption): List<ProductOffer> =
        rankOffers(items, sort)

    companion object {
        private const val SEARCH_CACHE_TTL_MS = 120_000L
        private const val PROMOS_CACHE_TTL_MS = 300_000L
        private const val COUPONS_CACHE_TTL_MS = 180_000L
        private const val TRENDS_CACHE_TTL_MS = 300_000L

        internal fun rankOffers(items: List<ProductOffer>, sort: SortOption): List<ProductOffer> = when (sort) {
            SortOption.RELEVANCE -> items.sortedWith(
                compareByDescending<ProductOffer> { it.matchScore }
                    .thenBy { it.priceUnavailable }
                    .thenByDescending { relevanceQualityRank(it) }
                    .thenBy { if (it.priceUnavailable || it.priceBrl <= 0.0) Double.MAX_VALUE else it.priceBrl },
            )
            SortOption.BEST_SELLERS -> items.sortedWith(
                compareByDescending<ProductOffer> { it.soldCount ?: 0 }
                    .thenByDescending { it.matchScore }
                    .thenBy { if (it.priceUnavailable || it.priceBrl <= 0.0) Double.MAX_VALUE else it.priceBrl },
            )
            SortOption.PRICE_ASC -> items.sortedWith(
                compareBy<ProductOffer> { it.priceUnavailable }
                    .thenBy { it.priceBrl },
            )
            SortOption.PRICE_DESC -> items.sortedWith(
                compareBy<ProductOffer> { it.priceUnavailable }
                    .thenByDescending { it.priceBrl },
            )
        }

        private fun relevanceQualityRank(offer: ProductOffer): Int {
            var rank = 0
            if (offer.freeShipping) rank += 6
            val rating = offer.rating ?: 0.0
            when {
                rating >= 4.7 -> rank += 5
                rating >= 4.3 -> rank += 3
            }
            val sold = offer.soldCount ?: 0
            when {
                sold >= 200 -> rank += 6
                sold >= 50 -> rank += 4
                sold >= 10 -> rank += 2
            }
            val discount = offer.discountPercent ?: 0
            when {
                discount >= 15 -> rank += 3
                discount >= 5 -> rank += 1
            }
            return rank
        }
    }
}
