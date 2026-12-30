package com.nonggaon.app.dispatch

import com.nonggaon.app.data.model.*
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.*
import kotlin.math.roundToLong

val grades = mapOf("0" to "특", "1" to "상", "2" to "보통", "3" to "하")
data class Filter(val id: String = "carrot", val grade: String = "0",
                  val unit: String = "", val origin: String = "국내산") {
    val item get() = DEFAULT_ITEMS.first { it.itemId == id }
    val label get() = "${item.name} · ${grades[grade]} · $unit · $origin"
}

private val weight = Regex("""(\d+(?:\.\d+)?)\s*(kg|㎏|킬로그램|g|그램)(?:\s*(?:상자|박스|망|봉|포대))?""", RegexOption.IGNORE_CASE)

fun kilograms(unit: String): Double? {
    val match = weight.matchEntire(unit.trim()) ?: return null
    val n = match.groupValues[1].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return null
    return if (match.groupValues[2].lowercase() in listOf("g","그램")) n / 1000 else n
}

data class Cost(val freight: Long, val handling: Long, val percent: Double) {
    fun net(price: Double, count: Int): Long =
        (price * count * (1 - percent / 100)).roundToLong() - freight - handling
}

data class Quote(val market: String, val date: String, val price: Double, val quantity: Double, val unit: String)
data class Board(val filter: Filter, val rows: List<Quote>, val notes: List<String>, val units: List<String>)

// 구버전의 분리된 산지·품종 표는 모든 품종의 수입 여부가 일치할 때만 추정한다.
fun groups(b: CorpBreakdownResponse): List<CorpBreakdownEntry> {
    b.originGroups?.let { return it }
    val full = b.breeds.isNotEmpty() && b.breeds.size < 8
    return b.origins.groupBy {
        val place = it.name
        when {
            (full && b.breeds.all { "수입" in it.name }) ||
                place in listOf("중국","미국","베트남","필리핀","호주","태국","뉴질랜드","일본") -> "수입산"
            full && b.breeds.none { "수입" in it.name } &&
                (place in listOf("국내산","국산","대한민국","제주") ||
                    Regex("[가-힣]{1,3}[시군구]").matches(place) ||
                    Regex("^(서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|전북|전남|경북|경남|제주|충청|전라|경상)").containsMatchIn(place)) -> "국내산"
            else -> "미상"
        }
    }.mapNotNull { (name, list) ->
        val qty = list.sumOf { it.quantity }
        if (qty <= 0) null else CorpBreakdownEntry(name, list.sumOf { it.avgPrice * it.quantity } / qty, quantity = qty)
    }
}

suspend fun readBoard(repo: PriceRepository, request: Filter): Board = coroutineScope {
    val notes = mutableListOf<String>()
    val summaries = Market.FALLBACK.map { market -> async {
        try { market to repo.corps(market, request.item).data }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { market to null }
    } }.awaitAll()
    val choices = summaries.map { (_, s) ->
        s?.gradeUnits.orEmpty().filter { u ->
            kilograms(u.unitName) != null && u.grades.any { it.gradeCode == request.grade && it.quantity > 0 }
        }.map { it.unitName }
    }
    val units = choices.flatten().distinct().sortedWith(
        compareByDescending<String> { name -> choices.count { name in it } }
            .thenByDescending { request.item.unitHint.startsWith(it) }
    )
    val f = if (request.unit.isEmpty()) request.copy(unit = units.firstOrNull().orEmpty()) else request
    val rows = summaries.mapIndexedNotNull { i, (market, s) ->
        val name = market.displayName
        if (s == null || s.date.isBlank()) {
            notes += "$name · 시세 조회 실패"
            return@mapIndexedNotNull null
        }
        val actual = if (f.unit in choices[i]) f.unit else choices[i].firstOrNull()
        if (actual == null) {
            notes += "$name · 해당 등급·중량 거래 없음"
            return@mapIndexedNotNull null
        }
        try {
            val b = repo.corpBreakdown(market, f.item, "ALL", f.grade, actual, s.date).data
            require(b.date == s.date && b.unitName == actual && b.gradeCode == f.grade)
            if (b.originGroups == null) notes += "$name · 구버전 서버 상위 산지 기준 추정"
            val g = groups(b).firstOrNull { it.name == f.origin && it.avgPrice > 0 && it.quantity > 0 }
            if (g == null) notes += "$name · ${f.origin} 거래 확인 불가"
            if (actual != f.unit && g != null) notes += "$name · $actual 거래를 kg당 환산"
            g?.let { Quote(name, b.date, it.avgPrice, it.quantity, actual) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notes += "$name · 산지 조회 실패"; null }
    }
    Board(f, rows, notes, units)
}
