package com.nonggaon.app.data.repository

import com.nonggaon.app.data.local.PricePointDao
import com.nonggaon.app.data.local.toDomain
import com.nonggaon.app.data.local.toEntity
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.GradesResponse
import com.nonggaon.app.data.model.ItemDaily
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.model.PricePoint
import com.nonggaon.app.data.model.ServerMeta
import com.nonggaon.app.data.remote.NongGaonApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** 조회 결과 래퍼: 캐시에서 왔는지 여부와 서버 조회 시각을 함께 전달한다 */
data class FetchResult<T>(
    val data: T,
    val fromCache: Boolean,
    val fetchedAt: Long,
)

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

fun yyyymmdd(date: LocalDate): String = date.format(DATE_FMT)

/**
 * 시세 데이터 저장소.
 * 서버(crazyoh-server) 우선 조회, 실패 시 Room 캐시로 폴백한다.
 */
class PriceRepository(
    private val api: NongGaonApi,
    private val dao: PricePointDao,
) {

    suspend fun meta(): FetchResult<ServerMeta> {
        val meta = api.meta()
        return FetchResult(meta, fromCache = false, fetchedAt = System.currentTimeMillis())
    }

    /**
     * 시장 요약 + 품목별 최근 추이(스파크라인) 동시 조회.
     * 서버 실패 시 캐시의 최신 일자 요약으로 대체하고 출처를 표시한다.
     */
    suspend fun dailySummaries(
        items: List<ItemMaster>,
        market: Market,
        date: String? = null,
    ): FetchResult<List<ItemDaily>> {
        return try {
            val summary = api.summary(market.code, date)
            dao.insertAll(summary.items.map { it.toEntity(System.currentTimeMillis()) })

            val sparklines = coroutineScope {
                items.map { item ->
                    async {
                        item.itemId to runCatching {
                            representativeSparkline(market, item, days = 14)
                        }.getOrDefault(emptyList())
                    }
                }.map { it.await() }.toMap()
            }

            val result = summary.items.mapNotNull { point ->
                val master = items.firstOrNull { it.itemId == point.itemId }
                master?.let {
                    ItemDaily(
                        item = it,
                        market = market,
                        point = point,
                        sparkline = sparklines[point.itemId] ?: emptyList(),
                        fromCache = false,
                    )
                }
            }
            FetchResult(result, fromCache = false, fetchedAt = System.currentTimeMillis())
        } catch (e: Exception) {
            cachedDailySummaries(items, market) ?: throw e
        }
    }

    suspend fun series(
        market: Market,
        item: ItemMaster,
        days: Int = 30,
        grade: String = "0",
    ): FetchResult<List<PricePoint>> {
        return try {
            val response = api.prices(market.code, item.itemId, days, grade)
            dao.insertAll(response.points.map { it.toEntity(System.currentTimeMillis()) })
            FetchResult(
                response.points,
                fromCache = false,
                fetchedAt = System.currentTimeMillis(),
            )
        } catch (e: Exception) {
            cachedSeries(market, item, days, grade)?.let { cached ->
                FetchResult(cached, fromCache = true, fetchedAt = System.currentTimeMillis())
            } ?: throw e
        }
    }

    suspend fun grades(market: Market, item: ItemMaster, date: String? = null): FetchResult<GradesResponse> {
        val response = api.grades(market.code, item.itemId, date)
        dao.insertAll(response.grades.map { it.toEntity(System.currentTimeMillis()) })
        return FetchResult(response, fromCache = false, fetchedAt = System.currentTimeMillis())
    }

    suspend fun auctions(
        market: Market,
        item: ItemMaster,
        date: String? = null,
    ): FetchResult<com.nonggaon.app.data.model.AuctionsResponse> {
        val response = api.auctions(market.code, item.itemId, date)
        return FetchResult(response, fromCache = false, fetchedAt = System.currentTimeMillis())
    }

    /** 원본 데이터는 캐시 없이 서버에서 직접 조회한다 */
    suspend fun raw(market: Market, item: ItemMaster, date: String? = null): com.nonggaon.app.data.model.RawResponse =
        api.raw(market.code, item.itemId, date)

    suspend fun rawJson(market: Market, item: ItemMaster, date: String? = null): String =
        api.rawJson(market.code, item.itemId, date)

    suspend fun corps(market: Market, item: ItemMaster, date: String? = null): FetchResult<CorpsResponse> {
        val response = api.corps(market.code, item.itemId, date)
        return FetchResult(response, fromCache = false, fetchedAt = System.currentTimeMillis())
    }

    /** 대표 거래단위(요약 행의 unitName)와 같은 단위 행만 골라 일자별 평균가 추이를 만든다 */
    private suspend fun representativeSparkline(market: Market, item: ItemMaster, days: Int): List<Double> {
        val points = api.prices(market.code, item.itemId, days, "0").points
        if (points.isEmpty()) return emptyList()
        val latestDate = points.maxOf { it.date }
        val repUnit = points.filter { it.date == latestDate }
            .maxByOrNull { it.unitQty }?.unitName
            ?: return points.map { it.avgPrice }
        val byDate = points.filter { it.unitName == repUnit }
            .groupBy { it.date }
            .toSortedMap()
        return byDate.values.mapNotNull { day ->
            // 같은 일자·단위에 복수 행이 있으면 평균
            day.map { it.avgPrice }.average().takeIf { it > 0 }
        }
    }

    private suspend fun cachedDailySummaries(
        items: List<ItemMaster>,
        market: Market,
    ): FetchResult<List<ItemDaily>>? {
        val latestDate = dao.latestDate(market.code) ?: return null
        val rows = dao.byDate(market.code, latestDate).map { it.toDomain() }
        if (rows.isEmpty()) return null
        val result = rows.mapNotNull { point ->
            val master = items.firstOrNull { it.itemId == point.itemId }
            master?.let { ItemDaily(it, market, point, fromCache = true) }
        }
        if (result.isEmpty()) return null
        return FetchResult(result, fromCache = true, fetchedAt = dao.latestFetchedAt() ?: 0L)
    }

    private suspend fun cachedSeries(
        market: Market,
        item: ItemMaster,
        days: Int,
        grade: String,
    ): List<PricePoint>? {
        val end = LocalDate.now()
        val start = end.minusDays(days.toLong())
        val rows = dao.series(market.code, item.itemId, grade, yyyymmdd(start), yyyymmdd(end))
            .map { it.toDomain() }
        return rows.ifEmpty { null }
    }

    suspend fun clearCache() {
        dao.clearAll()
    }

    suspend fun cacheCount(): Int = dao.count()
}
