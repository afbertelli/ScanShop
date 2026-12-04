package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.FavoriteOffer
import com.example.domain.model.StoreType

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val id: String,
    val storeId: String,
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
    fun toDomain(): FavoriteOffer = FavoriteOffer(
        id = id,
        store = StoreType.entries.firstOrNull { it.id == storeId } ?: StoreType.MERCADO_LIVRE,
        externalId = externalId,
        title = title,
        currentPriceBrl = currentPriceBrl,
        originalPriceBrl = originalPriceBrl,
        imageUrl = imageUrl,
        affiliateUrl = affiliateUrl,
        sellerName = sellerName,
        targetPriceBrl = targetPriceBrl,
        lastCheckedAt = lastCheckedAt,
        priceDropped = priceDropped,
        createdAt = createdAt,
    )
}
