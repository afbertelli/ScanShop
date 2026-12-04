package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {

    @Query("SELECT * FROM favorites ORDER BY priceDropped DESC, createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT COUNT(*) FROM favorites")
    fun observeCount(): Flow<Int>

    @Query("SELECT id FROM favorites")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT * FROM favorites")
    suspend fun getAllOnce(): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FavoriteEntity)

    @Query("UPDATE favorites SET targetPriceBrl = :targetPrice, priceDropped = :priceDropped WHERE id = :id")
    suspend fun updateTargetPrice(id: String, targetPrice: Double?, priceDropped: Boolean)

    @Query(
        "UPDATE favorites SET currentPriceBrl = :newPrice, lastCheckedAt = :checkedAt, priceDropped = :priceDropped WHERE id = :id",
    )
    suspend fun updateCheckedPrice(
        id: String,
        newPrice: Double,
        checkedAt: Long,
        priceDropped: Boolean,
    )

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM favorites")
    suspend fun deleteAll()
}
