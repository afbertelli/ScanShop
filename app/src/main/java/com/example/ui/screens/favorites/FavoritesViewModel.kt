package com.example.ui.screens.favorites

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.FavoritesRepository
import com.example.domain.model.FavoriteOffer
import com.example.domain.model.ProductOffer
import com.example.worker.PriceDropNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FavoritesUiState(
    val isCheckingPrices: Boolean = false,
    val statusMessage: String? = null,
)

class FavoritesViewModel(
    private val favoritesRepository: FavoritesRepository,
) : ViewModel() {

    val favorites: StateFlow<List<FavoriteOffer>> = favoritesRepository.favorites
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val favoriteCount: StateFlow<Int> = favoritesRepository.favoriteCount
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0,
        )

    val favoriteIds: StateFlow<Set<String>> = favoritesRepository.favoriteIds
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet(),
        )

    private val _uiState = MutableStateFlow(FavoritesUiState())
    val uiState: StateFlow<FavoritesUiState> = _uiState.asStateFlow()

    fun toggleFavorite(offer: ProductOffer) {
        viewModelScope.launch {
            favoritesRepository.toggleFavorite(offer)
        }
    }

    fun updateTargetPrice(favoriteId: String, targetPriceBrl: Double?) {
        viewModelScope.launch {
            favoritesRepository.updateTargetPrice(favoriteId, targetPriceBrl)
        }
    }

    fun removeFavorite(favoriteId: String) {
        viewModelScope.launch {
            favoritesRepository.removeFavorite(favoriteId)
        }
    }

    fun clearAllFavorites() {
        viewModelScope.launch {
            favoritesRepository.clearAllFavorites()
        }
    }

    fun checkPricesNow(context: Context) {
        if (_uiState.value.isCheckingPrices) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingPrices = true, statusMessage = null) }
            val summary = favoritesRepository.checkAllPrices()
            if (summary.drops.isNotEmpty()) {
                PriceDropNotifier.notifyPriceDrops(context, summary.drops)
            }
            val msg = when {
                summary.checkedCount == 0 -> "Nenhum favorito para verificar."
                summary.drops.isNotEmpty() -> "${summary.drops.size} oferta(s) atingiram seu preço-alvo!"
                else -> "Preços verificados em ${summary.checkedCount} favorito(s)."
            }
            _uiState.update { it.copy(isCheckingPrices = false, statusMessage = msg) }
        }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(favoritesRepository: FavoritesRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return FavoritesViewModel(favoritesRepository) as T
                }
            }
    }
}
