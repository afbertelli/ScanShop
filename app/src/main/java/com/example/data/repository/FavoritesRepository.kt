package com.example.data.repository

import com.example.data.local.FavoriteDao
import com.example.data.local.FavoriteEntity
import com.example.domain.model.FavoriteOffer
import com.example.domain.model.ProductOffer
import com.example.domain.model.StoreType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class PriceDropEvent(
    val favoriteId: String,
    val title: String,
    val store: StoreType,
    val newPriceBrl: Double,
    val targetPriceBrl: Double,
)

data class PriceCheckSummary(
    val checkedCount: Int,
    val updatedCount: Int,
    val drops: List<PriceDropEvent>,
)

class FavoritesRepository(
    private val favoriteDao: FavoriteDao,
    private val storeRepository: StoreRepository,
) {
    val favorites: Flow<List<FavoriteOffer>> = favoriteDao.observeAll()
        .map { list -> list.map { it.toDomain() } }

    val favoriteCount: Flow<Int> = favoriteDao.observeCount()

    val favoriteIds: Flow<Set<String>> = favoriteDao.observeIds()
        .map { it.toSet() }

    suspend fun toggleFavorite(offer: ProductOffer): Boolean {
        val existing = favoriteDao.getById(offer.id)
        return if (existing != null) {
            favoriteDao.deleteById(offer.id)
            false
        } else {
            val now = System.currentTimeMillis()
            favoriteDao.upsert(
                FavoriteEntity(
                    id = offer.id,
                    storeId = offer.store.id,
                    externalId = offer.externalId,
                    title = offer.title,
                    currentPriceBrl = offer.priceBrl,
                    originalPriceBrl = offer.originalPriceBrl,
                    imageUrl = offer.imageUrl,
                    affiliateUrl = offer.affiliateUrl,
                    sellerName = offer.sellerName,
                    targetPriceBrl = null,
                    lastCheckedAt = now,
                    priceDropped = false,
                    createdAt = now,
                ),
            )
            true
        }
    }

    suspend fun updateTargetPrice(favoriteId: String, targetPriceBrl: Double?) {
        val current = favoriteDao.getById(favoriteId) ?: return
        val reached = targetPriceBrl != null && current.currentPriceBrl <= targetPriceBrl
        favoriteDao.updateTargetPrice(
            id = favoriteId,
            targetPrice = targetPriceBrl,
            priceDropped = reached,
        )
    }

    suspend fun removeFavorite(favoriteId: String) {
        favoriteDao.deleteById(favoriteId)
    }

    suspend fun clearAllFavorites() {
        favoriteDao.deleteAll()
    }

    /**
     * Checks live prices across all locally saved favorites in parallel,
     * updates Room records, and returns any target-price drop events.
     */
    suspend fun checkAllPrices(): PriceCheckSummary = coroutineScope {
        val allFavorites = favoriteDao.getAllOnce()
        if (allFavorites.isEmpty()) {
            return@coroutineScope PriceCheckSummary(0, 0, emptyList())
        }

        val now = System.currentTimeMillis()
        val semaphore = kotlinx.coroutines.sync.Semaphore(permits = 4)
        val results = allFavorites.map { entity ->
            async {
                val store = StoreType.entries.firstOrNull { it.id == entity.storeId }
                    ?: StoreType.MERCADO_LIVRE
                val livePrice = semaphore.acquire().let {
                    try {
                        storeRepository.fetchCurrentPrice(store, entity.externalId)
                    } finally {
                        semaphore.release()
                    }
                }
                if (livePrice == null) {
                    return@async Pair(false, null)
                }

                val target = entity.targetPriceBrl
                val targetReached = target != null && livePrice <= target
                val shouldNotifyDrop = target != null &&
                    livePrice <= target &&
                    (!entity.priceDropped || livePrice < entity.currentPriceBrl)

                favoriteDao.updateCheckedPrice(
                    id = entity.id,
                    newPrice = livePrice,
                    checkedAt = now,
                    priceDropped = targetReached,
                )

                val event = if (shouldNotifyDrop) {
                    PriceDropEvent(
                        favoriteId = entity.id,
                        title = entity.title,
                        store = store,
                        newPriceBrl = livePrice,
                        targetPriceBrl = target,
                    )
                } else {
                    null
                }
                Pair(true, event)
            }
        }.awaitAll()

        PriceCheckSummary(
            checkedCount = allFavorites.size,
            updatedCount = results.count { it.first },
            drops = results.mapNotNull { it.second },
        )
    }
}
