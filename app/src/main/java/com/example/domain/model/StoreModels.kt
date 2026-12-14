package com.example.domain.model

enum class StoreType(
    val id: String,
    val displayName: String,
    val packageName: String,
) {
    MERCADO_LIVRE("mercado_livre", "Mercado Livre", "com.mercadolibre"),
    SHOPEE("shopee", "Shopee", "com.shopee.br"),
    ALIEXPRESS("aliexpress", "AliExpress", "com.alibaba.aliexpresshd"),
}

enum class SortOption(val label: String) {
    RELEVANCE("Relevância"),
    BEST_SELLERS("Mais vendidos"),
    PRICE_ASC("Menor preço"),
    PRICE_DESC("Maior preço"),
}

enum class MatchLevel(val label: String) {
    HIGH("Alta compatibilidade"),
    GOOD("Boa compatibilidade"),
    COMPATIBLE("Compatível"),
}

enum class PromoCategory(
    val id: String,
    val label: String,
    val mlCategoryId: String?,
    val queryKeywords: List<String>,
) {
    ALL(
        id = "all",
        label = "Todas",
        mlCategoryId = null,
        queryKeywords = listOf(
            "eletronicos",
            "casa",
            "informatica",
            "audio",
            "ferramentas",
            "esportes",
        ),
    ),
    ELECTRONICS(
        id = "electronics",
        label = "Eletrônicos",
        mlCategoryId = "MLB1051",
        queryKeywords = listOf("eletronicos", "celulares", "tv"),
    ),
    HOME(
        id = "home",
        label = "Casa",
        mlCategoryId = "MLB1574",
        queryKeywords = listOf("casa", "cozinha", "eletrodomesticos"),
    ),
    COMPUTING(
        id = "computing",
        label = "Informática",
        mlCategoryId = "MLB1648",
        queryKeywords = listOf("informatica", "computacao", "perifericos"),
    ),
    AUDIO(
        id = "audio",
        label = "Áudio",
        mlCategoryId = "MLB1000",
        queryKeywords = listOf("audio", "som", "fones"),
    ),
    TOOLS(
        id = "tools",
        label = "Ferramentas",
        mlCategoryId = "MLB263532",
        queryKeywords = listOf("ferramentas", "oficina", "construcao"),
    ),
    SPORTS(
        id = "sports",
        label = "Esportes",
        mlCategoryId = "MLB1276",
        queryKeywords = listOf("esportes", "fitness", "ciclismo"),
    ),
}

data class ProductOffer(
    val id: String,
    val externalId: String,
    val store: StoreType,
    val title: String,
    val priceBrl: Double,
    val originalPriceBrl: Double? = null,
    val imageUrl: String,
    val rawUrl: String,
    val affiliateUrl: String,
    val sellerName: String? = null,
    val freeShipping: Boolean = false,
    val soldCount: Int? = null,
    val rating: Double? = null,
    val matchScore: Int = 85,
    val matchLevel: MatchLevel = MatchLevel.GOOD,
    val categoryHint: String? = null,
    val priceUnavailable: Boolean = false,
    val couponLabel: String? = null,
) {
    val discountPercent: Int?
        get() {
            if (priceUnavailable || priceBrl <= 0.0) return null
            val orig = originalPriceBrl ?: return null
            if (orig <= priceBrl || orig <= 0.0) return null
            return (((orig - priceBrl) / orig) * 100.0).toInt().coerceIn(1, 95)
        }
}

data class SearchIntent(
    val rawQuery: String,
    val normalizedQuery: String,
    val detectedBrand: String?,
    val modelTokens: List<String>,
    val detectedCategory: String?,
    val userWantsAccessory: Boolean,
    val estimatedMinMainItemPrice: Double?,
    val searchQuery: String = rawQuery,
)

data class PriceRangeFilter(
    val minBrl: Double? = null,
    val maxBrl: Double? = null,
) {
    val isActive: Boolean
        get() = minBrl != null || maxBrl != null
}

sealed interface StoreError {
    data object MissingCredentials : StoreError
    data class Network(val message: String) : StoreError
    data class FilteredOut(val filteredCount: Int) : StoreError
    data object Empty : StoreError
}

data class StorePageResult(
    val store: StoreType,
    val items: List<ProductOffer>,
    val page: Int,
    val hasNextPage: Boolean,
    val error: StoreError? = null,
)

data class StoreFeedState(
    val store: StoreType,
    val items: List<ProductOffer> = emptyList(),
    val isLoadingInitial: Boolean = false,
    val isLoadingMore: Boolean = false,
    val currentPage: Int = 0,
    val hasNextPage: Boolean = true,
    val error: StoreError? = null,
    val respondedAtMs: Long? = null,
)

data class FavoriteOffer(
    val id: String,
    val store: StoreType,
    val externalId: String,
    val title: String,
    val currentPriceBrl: Double,
    val originalPriceBrl: Double?,
    val imageUrl: String,
    val affiliateUrl: String,
    val sellerName: String?,
    val targetPriceBrl: Double?,
    val lastCheckedAt: Long,
    val priceDropped: Boolean,
    val createdAt: Long,
) {
    val isTargetReached: Boolean
        get() = targetPriceBrl != null && currentPriceBrl <= targetPriceBrl
}
