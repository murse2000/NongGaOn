package com.nonggaon.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.nonggaon.app.data.model.PricePoint

/**
 * 서버 장애/오프라인 시에도 마지막 시세를 보여주기 위한 로컬 캐시.
 * (market, itemId, date, gradeCode, unitName) 단위로 가격 행을 저장한다.
 */
@Entity(
    tableName = "price_points",
    primaryKeys = ["market", "itemId", "date", "gradeCode", "unitName"],
)
data class PricePointEntity(
    val date: String,
    val market: String,
    val source: String,
    val itemId: String,
    val itemName: String,
    val breedName: String,
    val unitName: String,
    val unitQty: Double,
    val gradeCode: String,
    val gradeName: String,
    val avgPrice: Double,
    val maxPrice: Double,
    val lowPrice: Double,
    val dayGap: Double,
    val dayRate: Double,
    val weekGap: Double,
    val weekRate: Double,
    val yearGap: Double,
    val yearRate: Double,
    val fetchedAt: Long,
)

fun PricePoint.toEntity(fetchedAt: Long): PricePointEntity = PricePointEntity(
    date = date,
    market = market,
    source = source,
    itemId = itemId,
    itemName = itemName,
    breedName = breedName,
    unitName = unitName,
    unitQty = unitQty,
    gradeCode = gradeCode,
    gradeName = gradeName,
    avgPrice = avgPrice,
    maxPrice = maxPrice,
    lowPrice = lowPrice,
    dayGap = dayGap,
    dayRate = dayRate,
    weekGap = weekGap,
    weekRate = weekRate,
    yearGap = yearGap,
    yearRate = yearRate,
    fetchedAt = fetchedAt,
)

fun PricePointEntity.toDomain(): PricePoint = PricePoint(
    date = date,
    market = market,
    source = source,
    itemId = itemId,
    itemName = itemName,
    breedName = breedName,
    unitName = unitName,
    unitQty = unitQty,
    gradeCode = gradeCode,
    gradeName = gradeName,
    avgPrice = avgPrice,
    maxPrice = maxPrice,
    lowPrice = lowPrice,
    dayGap = dayGap,
    dayRate = dayRate,
    weekGap = weekGap,
    weekRate = weekRate,
    yearGap = yearGap,
    yearRate = yearRate,
)

@Dao
interface PricePointDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(points: List<PricePointEntity>)

    @Query(
        """
        SELECT * FROM price_points
        WHERE market = :market AND itemId = :itemId AND gradeCode = :gradeCode
          AND date >= :startDate AND date <= :endDate
        ORDER BY date ASC, unitQty DESC
        """
    )
    suspend fun series(
        market: String,
        itemId: String,
        gradeCode: String,
        startDate: String,
        endDate: String,
    ): List<PricePointEntity>

    @Query(
        """
        SELECT * FROM price_points
        WHERE market = :market AND date = :date AND gradeCode = '0'
        ORDER BY itemId ASC
        """
    )
    suspend fun byDate(market: String, date: String): List<PricePointEntity>

    @Query("SELECT MAX(date) FROM price_points WHERE market = :market")
    suspend fun latestDate(market: String): String?

    @Query("SELECT MAX(fetchedAt) FROM price_points")
    suspend fun latestFetchedAt(): Long?

    @Query("DELETE FROM price_points")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM price_points")
    suspend fun count(): Int
}

@Database(
    entities = [PricePointEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class PriceDatabase : RoomDatabase() {
    abstract fun pricePointDao(): PricePointDao
}
