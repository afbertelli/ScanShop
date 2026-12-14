package com.example.domain.model

/**
 * Represents a live official coupon code or direct-claim voucher campaign
 * fetched from Shopee or AliExpress Affiliate APIs.
 */
data class CouponOffer(
    val id: String,
    val store: StoreType,
    val title: String,
    val subtitle: String? = null,
    /**
     * Exact copyable promo code when provided by the store API (e.g., AliExpress promo_code_info).
     * Null for 1-click claim campaigns (e.g., Shopee shopeeOfferV2 voucher hubs) where no text code is typed.
     */
    val code: String? = null,
    val discountLabel: String? = null,
    val minSpendLabel: String? = null,
    val expiresAtLabel: String? = null,
    val expiresAtEpochMs: Long? = null,
    val imageUrl: String = "",
    val affiliateUrl: String,
    val productPriceBrl: Double? = null,
    val originalPriceBrl: Double? = null,
    val isDirectClaim: Boolean = code.isNullOrBlank(),
    val hasListingCoupon: Boolean = false,
) {
    val hasCopyableCode: Boolean
        get() = !code.isNullOrBlank()
}

enum class CouponStoreFilter(
    val id: String,
    val label: String,
    val store: StoreType?,
) {
    ALL("all", "Todas", null),
    MERCADO_LIVRE("mercado_livre", "Mercado Livre", StoreType.MERCADO_LIVRE),
    SHOPEE("shopee", "Shopee", StoreType.SHOPEE),
    ALIEXPRESS("aliexpress", "AliExpress", StoreType.ALIEXPRESS),
}

data class CouponPageResult(
    val store: StoreType,
    val items: List<CouponOffer>,
    val page: Int,
    val hasNextPage: Boolean,
    val error: StoreError? = null,
)

data class CouponStoreFeedState(
    val store: StoreType,
    val items: List<CouponOffer> = emptyList(),
    val isLoading: Boolean = false,
    val error: StoreError? = null,
)
