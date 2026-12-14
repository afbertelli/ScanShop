package com.example.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.RecentSearchStore
import com.example.data.repository.StoreRepository
import com.example.domain.logic.AutocompleteSuggestion
import com.example.domain.logic.IntentParser
import com.example.domain.logic.SearchAutocompleteEngine
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.ProductOffer
import com.example.domain.model.SearchIntent
import com.example.domain.model.SortOption
import com.example.domain.model.StoreError
import com.example.domain.model.StoreFeedState
import com.example.domain.model.StoreType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BestDealSummary(
    val bestOffer: ProductOffer,
    val runnerUpStore: StoreType?,
    val savingsVsRunnerUpBrl: Double?,
    val lowestByStore: List<Pair<StoreType, Double>>,
)

data class SearchUiState(
    val queryInput: String = "",
    val activeIntent: SearchIntent? = null,
    val hasSearched: Boolean = false,
    val sortOption: SortOption = SortOption.RELEVANCE,
    val priceRange: PriceRangeFilter = PriceRangeFilter(),
    val smartFilterEnabled: Boolean = true,
    val enabledStores: Set<StoreType> = StoreType.entries.toSet(),
    val freeShippingOnly: Boolean = false,
    val storeFeeds: Map<StoreType, StoreFeedState> = StoreType.entries.associateWith { StoreFeedState(it) },
    val quickSuggestions: List<String> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val autocompleteSuggestions: List<AutocompleteSuggestion> = emptyList(),
    val showAutocomplete: Boolean = false,
) {
    /**
     * Progressive ordering with active store & free-shipping quick filters applied.
     */
    val orderedStores: List<StoreFeedState>
        get() = storeFeeds.values
            .filter { it.store in enabledStores }
            .map { state ->
                if (!freeShippingOnly || state.isLoadingInitial || state.items.isEmpty()) {
                    state
                } else {
                    val onlyFree = state.items.filter { it.freeShipping }
                    state.copy(
                        items = onlyFree,
                        error = if (onlyFree.isEmpty()) StoreError.Empty else state.error,
                    )
                }
            }
            .sortedWith(
                compareBy<StoreFeedState> { state ->
                    when {
                        state.items.isNotEmpty() -> 0
                        state.isLoadingInitial -> 1
                        else -> 2
                    }
                }.thenBy { it.respondedAtMs ?: Long.MAX_VALUE }
                    .thenBy { it.store.ordinal },
            )

    fun computeBestDeal(visibleStores: List<StoreFeedState>): BestDealSummary? {
        if (!hasSearched) return null
        val storeWinners = visibleStores.mapNotNull { feed ->
            feed.items
                .filter { !it.priceUnavailable && it.priceBrl > 0.0 }
                .minByOrNull { it.priceBrl }
        }.sortedBy { it.priceBrl }

        val best = storeWinners.firstOrNull() ?: return null
        val runnerUp = storeWinners.getOrNull(1)
        val savings = runnerUp?.let { (it.priceBrl - best.priceBrl).takeIf { diff -> diff >= 1.0 } }

        return BestDealSummary(
            bestOffer = best,
            runnerUpStore = if (savings != null) runnerUp.store else null,
            savingsVsRunnerUpBrl = savings,
            lowestByStore = storeWinners.map { it.store to it.priceBrl },
        )
    }
}

class SearchViewModel(
    private val storeRepository: StoreRepository,
    private val recentSearchStore: RecentSearchStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SearchUiState(
            recentSearches = recentSearchStore?.load().orEmpty(),
        ),
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val activeJobs = mutableMapOf<StoreType, Job>()

    init {
        loadLiveTrends()
    }

    private fun loadLiveTrends() {
        viewModelScope.launch {
            val liveTrends = storeRepository.fetchLiveSearchTrends().take(8)
            if (liveTrends.isNotEmpty()) {
                _uiState.update { it.copy(quickSuggestions = liveTrends) }
            }
        }
    }

    fun onQueryChanged(value: String) {
        _uiState.update { state ->
            val suggestions = SearchAutocompleteEngine.suggest(
                rawInput = value,
                recentSearches = state.recentSearches,
                liveTrends = state.quickSuggestions,
            )
            state.copy(
                queryInput = value,
                autocompleteSuggestions = suggestions,
                showAutocomplete = suggestions.isNotEmpty(),
            )
        }
    }

    fun dismissAutocomplete() {
        _uiState.update { it.copy(showAutocomplete = false) }
    }

    fun clearSearch() {
        cancelAllJobs()
        _uiState.update {
            it.copy(
                queryInput = "",
                activeIntent = null,
                hasSearched = false,
                freeShippingOnly = false,
                autocompleteSuggestions = emptyList(),
                showAutocomplete = false,
                storeFeeds = StoreType.entries.associateWith { store -> StoreFeedState(store) },
            )
        }
    }

    fun removeRecentSearch(query: String) {
        val updated = recentSearchStore?.remove(query)
            ?: _uiState.value.recentSearches.filterNot { it.equals(query, ignoreCase = true) }
        _uiState.update { it.copy(recentSearches = updated) }
    }

    fun clearRecentSearches() {
        recentSearchStore?.clear()
        _uiState.update { it.copy(recentSearches = emptyList()) }
    }

    fun toggleStoreFilter(store: StoreType) {
        _uiState.update { state ->
            val current = state.enabledStores
            val next = if (store in current) {
                if (current.size <= 1) {
                    StoreType.entries.toSet()
                } else {
                    current - store
                }
            } else {
                current + store
            }
            state.copy(enabledStores = next)
        }
    }

    fun toggleFreeShippingOnly() {
        _uiState.update { it.copy(freeShippingOnly = !it.freeShippingOnly) }
    }

    fun submitSearch(rawQuery: String = _uiState.value.queryInput) {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) return

        val intent = IntentParser.parse(cleaned)
        val updatedRecent = recentSearchStore?.record(cleaned)
            ?: (listOf(cleaned) + _uiState.value.recentSearches.filterNot { it.equals(cleaned, ignoreCase = true) }).take(8)

        cancelAllJobs()

        _uiState.update { state ->
            state.copy(
                queryInput = cleaned,
                activeIntent = intent,
                hasSearched = true,
                recentSearches = updatedRecent,
                autocompleteSuggestions = emptyList(),
                showAutocomplete = false,
                storeFeeds = StoreType.entries.associateWith { store ->
                    StoreFeedState(
                        store = store,
                        items = emptyList(),
                        isLoadingInitial = true,
                        isLoadingMore = false,
                        currentPage = 0,
                        hasNextPage = true,
                        error = null,
                        respondedAtMs = null,
                    )
                },
            )
        }

        // Launch all three stores concurrently so fastest responders display immediately!
        StoreType.entries.forEach { store ->
            fetchStorePage(store = store, page = 1, isReset = true)
        }
    }

    fun retryStore(store: StoreType) {
        if (!_uiState.value.hasSearched) return
        activeJobs[store]?.cancel()
        _uiState.update { state ->
            val updated = state.storeFeeds.toMutableMap()
            updated[store] = StoreFeedState(
                store = store,
                isLoadingInitial = true,
                hasNextPage = true,
            )
            state.copy(storeFeeds = updated)
        }
        fetchStorePage(store = store, page = 1, isReset = true)
    }

    fun loadMore(store: StoreType) {
        val current = _uiState.value.storeFeeds[store] ?: return
        if (current.isLoadingInitial || current.isLoadingMore || !current.hasNextPage) return
        if (!_uiState.value.hasSearched) return

        val nextPage = current.currentPage + 1
        _uiState.update { state ->
            val updated = state.storeFeeds.toMutableMap()
            updated[store] = current.copy(isLoadingMore = true)
            state.copy(storeFeeds = updated)
        }
        fetchStorePage(store = store, page = nextPage, isReset = false)
    }

    fun updateSort(sortOption: SortOption) {
        if (_uiState.value.sortOption == sortOption) return
        _uiState.update { it.copy(sortOption = sortOption) }
        if (_uiState.value.hasSearched) {
            submitSearch(_uiState.value.queryInput)
        }
    }

    fun updatePriceRange(range: PriceRangeFilter) {
        if (_uiState.value.priceRange == range) return
        _uiState.update { it.copy(priceRange = range) }
        if (_uiState.value.hasSearched) {
            submitSearch(_uiState.value.queryInput)
        }
    }

    fun applyFilters(sortOption: SortOption, range: PriceRangeFilter) {
        val current = _uiState.value
        if (current.sortOption == sortOption && current.priceRange == range) return
        _uiState.update { it.copy(sortOption = sortOption, priceRange = range) }
        if (current.hasSearched) {
            submitSearch(current.queryInput)
        }
    }

    fun toggleSmartFilter() {
        _uiState.update { it.copy(smartFilterEnabled = !it.smartFilterEnabled) }
        if (_uiState.value.hasSearched) {
            submitSearch(_uiState.value.queryInput)
        }
    }

    private fun fetchStorePage(store: StoreType, page: Int, isReset: Boolean) {
        val snapshot = _uiState.value
        val intent = snapshot.activeIntent ?: return

        activeJobs[store] = viewModelScope.launch {
            val result = storeRepository.searchStore(
                store = store,
                intent = intent,
                sort = snapshot.sortOption,
                priceRange = snapshot.priceRange,
                smartFilterEnabled = snapshot.smartFilterEnabled,
                page = page,
            )
            val now = System.currentTimeMillis()

            _uiState.update { state ->
                val updated = state.storeFeeds.toMutableMap()
                val existing = updated[store] ?: StoreFeedState(store)
                val mergedItems = if (isReset) {
                    result.items.distinctBy { it.id }
                } else {
                    (existing.items + result.items).distinctBy { it.id }
                }

                updated[store] = existing.copy(
                    items = mergedItems,
                    isLoadingInitial = false,
                    isLoadingMore = false,
                    currentPage = if (result.error == null) result.page else existing.currentPage,
                    hasNextPage = result.hasNextPage,
                    error = if (mergedItems.isEmpty()) result.error else null,
                    respondedAtMs = existing.respondedAtMs ?: now,
                )
                state.copy(storeFeeds = updated)
            }
        }
    }

    private fun cancelAllJobs() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
    }

    companion object {
        fun factory(
            storeRepository: StoreRepository,
            recentSearchStore: RecentSearchStore? = null,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SearchViewModel(storeRepository, recentSearchStore) as T
                }
            }
    }
}
