package com.example.ui.screens.coupons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.StoreRepository
import com.example.domain.model.CouponOffer
import com.example.domain.model.CouponStoreFeedState
import com.example.domain.model.CouponStoreFilter
import com.example.domain.model.StoreError
import com.example.domain.model.StoreType
import java.text.Normalizer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

val COUPON_SUPPORTED_STORES: List<StoreType> = listOf(
    StoreType.MERCADO_LIVRE,
    StoreType.SHOPEE,
    StoreType.ALIEXPRESS,
)

data class CouponsUiState(
    val searchQuery: String = "",
    val submittedQuery: String = "",
    val selectedStoreFilter: CouponStoreFilter = CouponStoreFilter.ALL,
    val codeOnly: Boolean = false,
    val storeFeeds: Map<StoreType, CouponStoreFeedState> = COUPON_SUPPORTED_STORES.associateWith {
        CouponStoreFeedState(store = it)
    },
    val isRefreshing: Boolean = false,
    val lastCopiedCouponId: String? = null,
) {
    val activeStores: List<StoreType>
        get() = selectedStoreFilter.store?.let { listOf(it) } ?: COUPON_SUPPORTED_STORES

    val isAnyLoading: Boolean
        get() = activeStores.any { storeFeeds[it]?.isLoading == true }

    val hasActiveFilters: Boolean
        get() = searchQuery.isNotBlank() ||
            submittedQuery.isNotBlank() ||
            selectedStoreFilter != CouponStoreFilter.ALL ||
            codeOnly

    val storeErrors: List<CouponStoreFeedState>
        get() = activeStores.mapNotNull { store ->
            val feed = storeFeeds[store] ?: return@mapNotNull null
            val isRealFailure = feed.error is StoreError.Network ||
                feed.error is StoreError.MissingCredentials
            if (!feed.isLoading && feed.items.isEmpty() && isRealFailure) feed else null
        }

    val visibleCoupons: List<CouponOffer>
        get() {
            val allowedStores = activeStores
            val perStore = allowedStores.associateWith { store ->
                val raw = storeFeeds[store]?.items.orEmpty()
                    .let { list -> if (codeOnly) list.filter { it.hasCopyableCode } else list }
                    .distinctBy { it.id }
                prioritizeStoreCoupons(raw)
            }

            val combined = if (selectedStoreFilter == CouponStoreFilter.ALL) {
                interleaveBalanced(
                    lists = listOf(
                        perStore[StoreType.ALIEXPRESS].orEmpty(),
                        perStore[StoreType.MERCADO_LIVRE].orEmpty(),
                        perStore[StoreType.SHOPEE].orEmpty(),
                    ),
                )
            } else {
                allowedStores.flatMap { perStore[it].orEmpty() }
            }

            val trimmedQuery = searchQuery.trim()
            if (trimmedQuery.isBlank()) return combined

            val tokens = normalizeForMatch(trimmedQuery)
                .split(Regex("\\s+"))
                .filter { it.length >= 2 }
            if (tokens.isEmpty()) return combined

            val exactMatches = combined.filter { coupon -> matchesTokens(coupon, tokens) }
            val isSubmittedQueryActive = submittedQuery.isNotBlank() &&
                trimmedQuery.equals(submittedQuery.trim(), ignoreCase = true)

            return if (isSubmittedQueryActive) {
                // Keep live API-matched items (e.g. English-titled AliExpress offers) while ranking direct matches first.
                (exactMatches + combined).distinctBy { it.id }
            } else {
                exactMatches
            }
        }

    companion object {
        private fun prioritizeStoreCoupons(items: List<CouponOffer>): List<CouponOffer> =
            items.sortedWith(
                compareByDescending<CouponOffer> { it.hasCopyableCode }
                    .thenByDescending { it.hasListingCoupon }
                    .thenByDescending { !it.discountLabel.isNullOrBlank() }
                    .thenByDescending { it.imageUrl.isNotBlank() },
            )

        private fun interleaveBalanced(
            lists: List<List<CouponOffer>>,
        ): List<CouponOffer> {
            val total = lists.sumOf { it.size }
            val result = ArrayList<CouponOffer>(total)
            val maxSize = lists.maxOfOrNull { it.size } ?: 0
            for (index in 0 until maxSize) {
                for (list in lists) {
                    if (index < list.size) result.add(list[index])
                }
            }
            return result
        }

        private fun matchesTokens(coupon: CouponOffer, tokens: List<String>): Boolean {
            val haystack = normalizeForMatch(
                listOfNotNull(
                    coupon.title,
                    coupon.subtitle,
                    coupon.code,
                    coupon.discountLabel,
                    coupon.minSpendLabel,
                    coupon.store.displayName,
                ).joinToString(" "),
            )
            return tokens.all { token -> haystack.contains(token) }
        }

        private fun normalizeForMatch(value: String): String {
            val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
            return decomposed
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .lowercase()
        }
    }
}

class CouponsViewModel(
    private val storeRepository: StoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CouponsUiState())
    val uiState: StateFlow<CouponsUiState> = _uiState.asStateFlow()

    private val activeJobs = mutableMapOf<StoreType, Job>()
    private var hasLoadedOnce = false

    fun ensureLoaded() {
        if (!hasLoadedOnce) {
            hasLoadedOnce = true
            refreshAll(forceRefresh = false)
        }
    }

    fun onQueryChanged(query: String) {
        val hadSubmitted = _uiState.value.submittedQuery.isNotBlank()
        if (query.isBlank() && hadSubmitted) {
            _uiState.update { it.copy(searchQuery = query, submittedQuery = "") }
            loadStores(keyword = null, forceRefresh = false)
        } else {
            _uiState.update { it.copy(searchQuery = query) }
        }
    }

    fun submitSearch(query: String = _uiState.value.searchQuery) {
        hasLoadedOnce = true
        val cleaned = query.trim()
        _uiState.update {
            it.copy(
                searchQuery = cleaned,
                submittedQuery = cleaned,
            )
        }
        loadStores(keyword = cleaned.takeIf { it.isNotBlank() }, forceRefresh = false)
    }

    fun clearSearch() {
        val hadSubmitted = _uiState.value.submittedQuery.isNotBlank()
        _uiState.update {
            it.copy(
                searchQuery = "",
                submittedQuery = "",
            )
        }
        if (hadSubmitted) {
            loadStores(keyword = null, forceRefresh = false)
        }
    }

    fun selectStoreFilter(filter: CouponStoreFilter) {
        _uiState.update { it.copy(selectedStoreFilter = filter) }
    }

    fun toggleCodeOnly() {
        _uiState.update { it.copy(codeOnly = !it.codeOnly) }
    }

    fun clearFilters() {
        val hadSubmitted = _uiState.value.submittedQuery.isNotBlank()
        _uiState.update {
            it.copy(
                searchQuery = "",
                submittedQuery = "",
                selectedStoreFilter = CouponStoreFilter.ALL,
                codeOnly = false,
            )
        }
        if (hadSubmitted) {
            loadStores(keyword = null, forceRefresh = false)
        }
    }

    fun refreshAll(forceRefresh: Boolean = true) {
        hasLoadedOnce = true
        val keyword = _uiState.value.submittedQuery.trim().takeIf { it.isNotBlank() }
        loadStores(keyword = keyword, forceRefresh = forceRefresh)
    }

    fun retryStore(store: StoreType) {
        activeJobs[store]?.cancel()
        val keyword = _uiState.value.submittedQuery.trim().takeIf { it.isNotBlank() }
        _uiState.update { state ->
            val updated = state.storeFeeds.toMutableMap()
            updated[store] = CouponStoreFeedState(
                store = store,
                items = emptyList(),
                isLoading = true,
                error = null,
            )
            state.copy(storeFeeds = updated, isRefreshing = true)
        }
        fetchStoreCoupons(store = store, keyword = keyword, forceRefresh = true)
    }

    fun markCopied(couponId: String) {
        _uiState.update { it.copy(lastCopiedCouponId = couponId) }
    }

    private fun loadStores(keyword: String?, forceRefresh: Boolean) {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()

        _uiState.update { state ->
            state.copy(
                isRefreshing = true,
                storeFeeds = COUPON_SUPPORTED_STORES.associateWith { store ->
                    CouponStoreFeedState(
                        store = store,
                        items = emptyList(),
                        isLoading = true,
                        error = null,
                    )
                },
            )
        }

        COUPON_SUPPORTED_STORES.forEach { store ->
            fetchStoreCoupons(store = store, keyword = keyword, forceRefresh = forceRefresh)
        }
    }

    private fun fetchStoreCoupons(
        store: StoreType,
        keyword: String?,
        forceRefresh: Boolean,
    ) {
        activeJobs[store] = viewModelScope.launch {
            val result = storeRepository.fetchCoupons(
                store = store,
                keyword = keyword,
                page = 1,
                forceRefresh = forceRefresh,
            )
            _uiState.update { state ->
                val updated = state.storeFeeds.toMutableMap()
                updated[store] = CouponStoreFeedState(
                    store = store,
                    items = result.items,
                    isLoading = false,
                    error = if (result.items.isEmpty()) result.error else null,
                )
                val stillLoadingAny = updated.values.any { it.isLoading }
                state.copy(
                    isRefreshing = stillLoadingAny,
                    storeFeeds = updated,
                )
            }
        }
    }

    companion object {
        fun factory(storeRepository: StoreRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CouponsViewModel(storeRepository) as T
                }
            }
    }
}
