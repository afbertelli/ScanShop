package com.example.data.repository

import com.example.data.remote.AliExpressAffiliateClient
import com.example.data.remote.MercadoLivreClient
import com.example.data.remote.ShopeeAffiliateClient
import com.example.domain.logic.IntentParser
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
            query = intent.rawQuery,
            sort = sort,
            priceRange = priceRange,
            page = page,
            effectiveMinPriceBrl = smartMinFloor,
        )

        var activeQuery = intent.rawQuery
        var scoringIntent = intent

        // Progressive query relaxation: if a multi-word Portuguese phrase (e.g. "Bebedouro agua gelada")
        // returns 0 items on AliExpress or hits Shopee [10000], try shorter core queries ("bebedouro agua" -> "bebedouro").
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
                    scoringIntent = IntentParser.parse(altQuery)
                    break
                }
            }
        }

        if (rawResult.error != null && rawResult.items.isEmpty()) {
            return rawResult
        }

        var scored = filterAndScore(rawResult.items, scoringIntent, priceRange, smartFilterEnabled)

        // Smart recovery when page 1 of a store is saturated with cheap accessories (e.g., 20 phone cases
        // for "Galaxy S24"): query with category prefix ("smartphone Galaxy S24") or high-value sort!
        if (scored.isEmpty() && page == 1 && smartFilterEnabled && !intent.userWantsAccessory) {
            when (store) {
                StoreType.SHOPEE -> {
                    val recoveryQuery = IntentParser.buildCategoryRecoveryQuery(intent) ?: intent.rawQuery
                    val highValue = shopeeClient.searchHighValueRecovery(
                        query = recoveryQuery,
                        priceRange = priceRange,
                        page = 1,
                        pageSize = 20,
                    )
                    val recovered = filterAndScore(highValue.items, intent, priceRange, smartFilterEnabled = true)
                    if (recovered.isNotEmpty()) {
                        rawResult = highValue
                        scored = recovered
                    } else if (recoveryQuery != intent.rawQuery) {
                        val directHigh = shopeeClient.searchHighValueRecovery(
                            query = intent.rawQuery,
                            priceRange = priceRange,
                            page = 1,
                            pageSize = 20,
                        )
                        val directRecovered = filterAndScore(directHigh.items, intent, priceRange, smartFilterEnabled = true)
                        if (directRecovered.isNotEmpty()) {
                            rawResult = directHigh
                            scored = directRecovered
                        }
                    }
                }

                StoreType.ALIEXPRESS -> {
                    val altQueries = (listOfNotNull(
                        IntentParser.buildCategoryRecoveryQuery(intent),
                        IntentParser.buildCoreQueryWithoutSpecs(intent),
                    ) + IntentParser.buildSimplifiedQueries(intent)).distinct()
                    for (altQuery in altQueries) {
                        val retryRaw = fetchRawStoreSearch(
                            store = store,
                            query = altQuery,
                            sort = sort,
                            priceRange = priceRange,
                            page = 1,
                            effectiveMinPriceBrl = smartMinFloor,
                        )
                        val altIntent = IntentParser.parse(altQuery)
                        val retryScored = filterAndScore(retryRaw.items, altIntent, priceRange, smartFilterEnabled = true)
                        if (retryScored.isNotEmpty()) {
                            rawResult = retryRaw
                            activeQuery = altQuery
                            scoringIntent = altIntent
                            scored = retryScored
                            break
                        }
                    }
                }

                StoreType.MERCADO_LIVRE -> {
                    if (intent.detectedCategory == "Hardware e PC") {
                        val altHardwareQueries = listOf("placa mae ${intent.rawQuery}", "kit ${intent.rawQuery}")
                        for (altQuery in altHardwareQueries) {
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

        // When page 1 returns a small batch after filtering, automatically top up with page 2
        // so every store carousel shows a healthy, rich list of live offers.
        if (page == 1 && scored.size in 1..15 && hasNextPage) {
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

    private suspend fun fetchRawStoreSearch(
        store: StoreType,
        query: String,
        sort: SortOption,
        priceRange: PriceRangeFilter,
        page: Int,
        effectiveMinPriceBrl: Double? = null,
    ): StorePageResult = when (store) {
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

    private fun filterAndScore(
        items: List<ProductOffer>,
        intent: SearchIntent,
        priceRange: PriceRangeFilter,
        smartFilterEnabled: Boolean,
    ): List<ProductOffer> = items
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

    suspend fun fetchWeeklyPromotions(
        store: StoreType,
        category: PromoCategory,
        page: Int,
    ): StorePageResult {
        return when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.fetchWeeklyPromotions(category, page)
            StoreType.SHOPEE -> shopeeClient.fetchWeeklyPromotions(category, page)
            StoreType.ALIEXPRESS -> aliExpressClient.fetchWeeklyPromotions(category, page)
        }
    }

    suspend fun fetchLiveSearchTrends(): List<String> = mercadoLivreClient.fetchLiveTrends()

    suspend fun fetchCurrentPrice(store: StoreType, externalId: String): Double? {
        return when (store) {
            StoreType.MERCADO_LIVRE -> mercadoLivreClient.fetchCurrentPrice(externalId)
            StoreType.SHOPEE -> shopeeClient.fetchCurrentPrice(externalId)
            StoreType.ALIEXPRESS -> aliExpressClient.fetchCurrentPrice(externalId)
        }
    }

    private fun sortOffers(items: List<ProductOffer>, sort: SortOption): List<ProductOffer> = when (sort) {
        SortOption.RELEVANCE -> items.sortedWith(
            compareByDescending<ProductOffer> { it.matchScore }
                .thenByDescending { it.soldCount ?: 0 }
                .thenByDescending { it.priceBrl },
        )
        SortOption.BEST_SELLERS -> items.sortedWith(
            compareByDescending<ProductOffer> { it.soldCount ?: 0 }
                .thenByDescending { it.matchScore },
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
}
