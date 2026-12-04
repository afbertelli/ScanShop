package com.example.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.StoreRepository
import com.example.domain.logic.IntentParser
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.SearchIntent
import com.example.domain.model.SortOption
import com.example.domain.model.StoreFeedState
import com.example.domain.model.StoreType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val queryInput: String = "",
    val activeIntent: SearchIntent? = null,
    val hasSearched: Boolean = false,
    val sortOption: SortOption = SortOption.RELEVANCE,
    val priceRange: PriceRangeFilter = PriceRangeFilter(),
    val smartFilterEnabled: Boolean = true,
    val storeFeeds: Map<StoreType, StoreFeedState> = StoreType.entries.associateWith { StoreFeedState(it) },
    val quickSuggestions: List<String> = emptyList(),
) {
    /**
     * Progressive ordering: stores that responded fastest with results appear first,
     * followed by loading stores, then error/missing-credentials stores.
     */
    val orderedStores: List<StoreFeedState>
        get() = storeFeeds.values.sortedWith(
            compareBy<StoreFeedState> { state ->
                when {
                    state.items.isNotEmpty() -> 0
                    state.isLoadingInitial -> 1
                    else -> 2
                }
            }.thenBy { it.respondedAtMs ?: Long.MAX_VALUE }
                .thenBy { it.store.ordinal },
        )
}

class SearchViewModel(
    private val storeRepository: StoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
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
        _uiState.update { it.copy(queryInput = value) }
    }

    fun clearSearch() {
        cancelAllJobs()
        _uiState.update {
            it.copy(
                queryInput = "",
                activeIntent = null,
                hasSearched = false,
                storeFeeds = StoreType.entries.associateWith { store -> StoreFeedState(store) },
            )
        }
    }

    fun submitSearch(rawQuery: String = _uiState.value.queryInput) {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) return

        val intent = IntentParser.parse(cleaned)
        cancelAllJobs()

        _uiState.update { state ->
            state.copy(
                queryInput = cleaned,
                activeIntent = intent,
                hasSearched = true,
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
        _uiState.update { it.copy(priceRange = range) }
        if (_uiState.value.hasSearched) {
            submitSearch(_uiState.value.queryInput)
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
                    result.items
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
        fun factory(storeRepository: StoreRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SearchViewModel(storeRepository) as T
                }
            }
    }
}
