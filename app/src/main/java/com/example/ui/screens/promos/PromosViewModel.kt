package com.example.ui.screens.promos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.StoreRepository
import com.example.domain.model.PromoCategory
import com.example.domain.model.StoreFeedState
import com.example.domain.model.StoreType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PromosUiState(
    val selectedCategory: PromoCategory = PromoCategory.ALL,
    val isRefreshing: Boolean = false,
    val storeFeeds: Map<StoreType, StoreFeedState> = StoreType.entries.associateWith { StoreFeedState(it) },
) {
    val orderedStores: List<StoreFeedState>
        get() = listOf(
            storeFeeds[StoreType.MERCADO_LIVRE] ?: StoreFeedState(StoreType.MERCADO_LIVRE),
            storeFeeds[StoreType.SHOPEE] ?: StoreFeedState(StoreType.SHOPEE),
            storeFeeds[StoreType.ALIEXPRESS] ?: StoreFeedState(StoreType.ALIEXPRESS),
        )
}

class PromosViewModel(
    private val storeRepository: StoreRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PromosUiState())
    val uiState: StateFlow<PromosUiState> = _uiState.asStateFlow()

    private val activeJobs = mutableMapOf<StoreType, Job>()
    private var hasLoadedOnce = false

    fun ensureLoaded() {
        if (!hasLoadedOnce) {
            hasLoadedOnce = true
            refreshAll(forceRefresh = false)
        }
    }

    fun selectCategory(category: PromoCategory) {
        hasLoadedOnce = true
        if (_uiState.value.selectedCategory == category) return
        _uiState.update { it.copy(selectedCategory = category) }
        refreshAll(forceRefresh = false)
    }

    fun refreshAll(forceRefresh: Boolean = true) {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()

        _uiState.update { state ->
            state.copy(
                isRefreshing = true,
                storeFeeds = StoreType.entries.associateWith { store ->
                    StoreFeedState(
                        store = store,
                        items = emptyList(),
                        isLoadingInitial = true,
                        hasNextPage = true,
                    )
                },
            )
        }

        StoreType.entries.forEach { store ->
            fetchStorePage(store = store, page = 1, isReset = true, forceRefresh = forceRefresh)
        }
    }

    fun retryStore(store: StoreType) {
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
        fetchStorePage(store = store, page = 1, isReset = true, forceRefresh = true)
    }

    fun loadMore(store: StoreType) {
        val current = _uiState.value.storeFeeds[store] ?: return
        if (current.isLoadingInitial || current.isLoadingMore || !current.hasNextPage) return

        val nextPage = current.currentPage + 1
        _uiState.update { state ->
            val updated = state.storeFeeds.toMutableMap()
            updated[store] = current.copy(isLoadingMore = true)
            state.copy(storeFeeds = updated)
        }
        fetchStorePage(store = store, page = nextPage, isReset = false, forceRefresh = false)
    }

    private fun fetchStorePage(
        store: StoreType,
        page: Int,
        isReset: Boolean,
        forceRefresh: Boolean,
    ) {
        val category = _uiState.value.selectedCategory
        activeJobs[store] = viewModelScope.launch {
            val result = storeRepository.fetchWeeklyPromotions(
                store = store,
                category = category,
                page = page,
                forceRefresh = forceRefresh,
            )
            val now = System.currentTimeMillis()
            _uiState.update { state ->
                val updated = state.storeFeeds.toMutableMap()
                val existing = updated[store] ?: StoreFeedState(store)
                val merged = if (isReset) {
                    result.items.distinctBy { it.id }
                } else {
                    (existing.items + result.items).distinctBy { it.id }
                }

                updated[store] = existing.copy(
                    items = merged,
                    isLoadingInitial = false,
                    isLoadingMore = false,
                    currentPage = if (result.error == null) page else existing.currentPage,
                    hasNextPage = result.hasNextPage,
                    error = if (merged.isEmpty()) result.error else null,
                    respondedAtMs = existing.respondedAtMs ?: now,
                )

                val stillLoadingAny = updated.values.any { it.isLoadingInitial }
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
                    return PromosViewModel(storeRepository) as T
                }
            }
    }
}
