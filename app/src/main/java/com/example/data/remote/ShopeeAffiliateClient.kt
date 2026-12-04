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
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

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

class ShopeeAffiliateClient(
    private val httpClient: OkHttpClient,
    private val moshi: Moshi,
) {
    private val endpoint = "https://open-api.affiliate.shopee.com.br/graphql"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestAdapter = moshi.adapter(ShopeeGraphQlRequest::class.java)
    private val responseAdapter = moshi.adapter(ShopeeGraphQlResponse::class.java)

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

        val safeLimit = pageSize.coerceIn(10, 20)
        // In Shopee productOfferV2, passing listType together with keyword or limit > 20 frequently triggers [10000] System Error.
        val primarySortType = when (sort) {
            SortOption.RELEVANCE -> 1
            SortOption.BEST_SELLERS -> 2
            SortOption.PRICE_DESC -> 3
            SortOption.PRICE_ASC -> 4
        }

        val gqlQuery = """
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

        val firstAttempt = executeOfferQuery(
            gqlQuery = gqlQuery,
            variables = mapOf(
                "keyword" to query,
                "sortType" to primarySortType,
                "page" to page,
                "limit" to safeLimit,
            ),
            page = page,
            priceRange = priceRange,
        )

        // Shopee's GraphQL gateway intermittently throws [10000]: System Error on sortType=1,
        // long multi-word keywords, or rapid bursts. Back off and fall back to sortType=2 / simplified keyword.
        fun isShopeeSystemError(res: StorePageResult): Boolean {
            val e = res.error
            return e is StoreError.Network &&
                (e.message.contains("10000") || e.message.contains("System Error", ignoreCase = true))
        }

        if (isShopeeSystemError(firstAttempt)) {
            delay(650L)
            val fallbackSort = if (primarySortType == 2) 5 else 2
            val secondAttempt = executeOfferQuery(
                gqlQuery = gqlQuery,
                variables = mapOf(
                    "keyword" to query,
                    "sortType" to fallbackSort,
                    "page" to page,
                    "limit" to safeLimit,
                ),
                page = page,
                priceRange = priceRange,
            )
            if (!isShopeeSystemError(secondAttempt)) {
                return@withContext secondAttempt
            }

            // Retry with simplified/normalized core keyword (fixes [10000] on 3+ word Portuguese phrases)
            val tokens = query.trim().split(Regex("\\s+")).filter { it.length >= 2 }
            val simplified = when {
                tokens.size >= 3 -> tokens.take(2).joinToString(" ")
                tokens.size == 2 -> tokens.first()
                else -> query.trim()
            }
            delay(850L)
            val thirdAttempt = executeOfferQuery(
                gqlQuery = gqlQuery,
                variables = mapOf(
                    "keyword" to simplified,
                    "sortType" to 2,
                    "page" to page,
                    "limit" to 15,
                ),
                page = page,
                priceRange = priceRange,
            )
            if (!isShopeeSystemError(thirdAttempt)) {
                return@withContext thirdAttempt
            }

            if (tokens.size >= 2 && simplified != tokens.first()) {
                delay(850L)
                return@withContext executeOfferQuery(
                    gqlQuery = gqlQuery,
                    variables = mapOf(
                        "keyword" to tokens.first(),
                        "sortType" to 2,
                        "page" to page,
                        "limit" to 15,
                    ),
                    page = page,
                    priceRange = priceRange,
                )
            }
            return@withContext thirdAttempt
        }

        firstAttempt
    }

    /**
     * When page 1 of a keyword search is saturated with cheap accessories (e.g., R$ 15 cases for "Galaxy S24"),
     * queries with PRICE_DESC (sortType=3) to surface full-priced main products directly.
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
        pageSize = pageSize.coerceAtMost(20),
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
            val promoQuery = """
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

            val first = executeOfferQuery(
                gqlQuery = promoQuery,
                variables = mapOf(
                    "listType" to 1,
                    "sortType" to 5,
                    "page" to page,
                    "limit" to 20,
                ),
                page = page,
                priceRange = PriceRangeFilter(),
            )
            if (first.items.isNotEmpty()) return@withContext first

            // Fallback to general best-selling offers without listType conflict
            delay(300L)
            return@withContext executeOfferQuery(
                gqlQuery = promoQuery,
                variables = mapOf(
                    "listType" to 0,
                    "sortType" to 2,
                    "page" to page,
                    "limit" to 20,
                ),
                page = page,
                priceRange = PriceRangeFilter(),
            )
        } else {
            return@withContext search(
                query = keyword,
                sort = SortOption.BEST_SELLERS,
                priceRange = PriceRangeFilter(),
                page = page,
                pageSize = 20,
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

        val result = executeOfferQuery(
            gqlQuery = gqlQuery,
            variables = mapOf("itemId" to numericId),
            page = 1,
            priceRange = PriceRangeFilter(),
        )
        result.items.firstOrNull()?.priceBrl
    }

    private fun executeOfferQuery(
        gqlQuery: String,
        variables: Map<String, Any?>,
        page: Int,
        priceRange: PriceRangeFilter,
    ): StorePageResult {
        return try {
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
                if (!response.isSuccessful) {
                    return StorePageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network("Shopee retornou erro HTTP ${response.code}."),
                    )
                }
                val body = response.body?.string() ?: return StorePageResult(
                    store = StoreType.SHOPEE,
                    items = emptyList(),
                    page = page,
                    hasNextPage = false,
                    error = StoreError.Network("Resposta vazia da Shopee."),
                )
                val parsed = responseAdapter.fromJson(body)
                val gqlError = parsed?.errors?.firstOrNull()?.message
                if (gqlError != null && parsed.data?.productOfferV2 == null) {
                    return StorePageResult(
                        store = StoreType.SHOPEE,
                        items = emptyList(),
                        page = page,
                        hasNextPage = false,
                        error = StoreError.Network("Erro na API Shopee: $gqlError"),
                    )
                }

                val connection = parsed?.data?.productOfferV2
                val offers = connection?.nodes.orEmpty()
                    .mapNotNull { it.toProductOffer() }
                    .filter { offer ->
                        val minOk = priceRange.minBrl == null || offer.priceBrl >= priceRange.minBrl
                        val maxOk = priceRange.maxBrl == null || offer.priceBrl <= priceRange.maxBrl
                        minOk && maxOk
                    }

                StorePageResult(
                    store = StoreType.SHOPEE,
                    items = offers,
                    page = page,
                    hasNextPage = connection?.pageInfo?.hasNextPage == true && offers.isNotEmpty(),
                    error = if (offers.isEmpty() && page == 1) StoreError.Empty else null,
                )
            }
        } catch (_: IOException) {
            StorePageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Erro de conexão com a Shopee."),
            )
        } catch (_: Exception) {
            StorePageResult(
                store = StoreType.SHOPEE,
                items = emptyList(),
                page = page,
                hasNextPage = false,
                error = StoreError.Network("Falha ao consultar a Shopee."),
            )
        }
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
}
