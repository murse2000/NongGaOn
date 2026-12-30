package com.nonggaon.app.data.model

import kotlin.math.*

data class PurchasePage(val anchor: String, val days: List<MarketDay>)
data class MarketDay(val market: String, val date: String, val failed: Boolean, val lots: List<Lot>)
data class Lot(val corp: String, val grade: String, val unit: String, val origin: String,
               val place: String, val breed: String, val price: Double, val qty: Double)
data class BuyerFilter(val grade: String = "0", val unit: String = "", val origin: String = "",
                       val place: String = "", val breed: String = "") {
    fun matches(l: Lot) = grade == l.grade && (unit.isBlank() || l.unit == unit) &&
        (origin.isBlank() || origin == l.origin) && (place.isBlank() || l.place == place) &&
        (breed.isBlank() || l.breed == breed)
}

fun List<Lot>.mean() = sumOf { it.price * it.qty } / sumOf { it.qty }

data class Rank(val market: String, val corp: String, val lots: List<Lot>, val previous: Double?) {
    val avg = lots.mean()
    val volume = lots.sumOf { it.qty }
    val change = previous?.let { (avg / it - 1) * 100 }
    val key = "$market/$corp"
}

fun rankings(days: List<MarketDay>, date: String): List<Rank> = days.filter { it.date == date && !it.failed }
    .flatMap { day ->
        val previous = days.filter { it.market == day.market && it.date < date && (it.failed || it.lots.isNotEmpty()) }
            .maxByOrNull { it.date }?.takeUnless { it.failed }
        day.lots.groupBy { it.corp }.map { (corp, lots) ->
            Rank(day.market, corp, lots, previous?.lots?.filter { it.corp == corp }?.takeIf { it.isNotEmpty() }?.mean())
        }
    }.sortedBy { it.avg }

data class Bin(val low: Double, val high: Double, val volume: Double)
data class Distribution(val median: Double, val bins: List<Bin>)

fun distribution(lots: List<Lot>): Distribution {
    val sorted = lots.sortedBy { it.price }
    val half = sorted.sumOf { it.qty } / 2
    var total = 0.0
    var median = sorted.last().price
    for ((i, lot) in sorted.withIndex()) {
        total += lot.qty
        if (total >= half - 1e-8) {
            median = if (abs(total - half) < 1e-8 && i < sorted.lastIndex)
                (lot.price + sorted[i+1].price) / 2 else lot.price
            break
        }
    }
    val span = sorted.last().price - sorted.first().price
    val base = 10.0.pow(floor(log10(max(1.0, span / 6))))
    val width = listOf(1, 2, 5, 10).first { it * base >= span / 6 } * base
    val start = floor(sorted.first().price / width) * width
    val weights = DoubleArray(floor((sorted.last().price - start) / width).toInt() + 1)
    sorted.forEach { weights[floor((it.price - start) / width).toInt()] += it.qty }
    return Distribution(median, weights.mapIndexed { i, qty -> Bin(start + width*i, start + width*(i+1), qty) })
}

data class PairPrice(val date: String, val garak: Double?, val gangseo: Double?) {
    val gap = if (garak != null && gangseo != null) abs(garak - gangseo) else null
}

fun series(days: List<MarketDay>): List<PairPrice> = days.groupBy { it.date }.toSortedMap().map { (date, rows) ->
    fun avg(code: String) = rows.firstOrNull { it.market == code && !it.failed && it.lots.isNotEmpty() }?.lots?.mean()
    PairPrice(date, avg("GARAK"), avg("GANGSEO"))
}

fun usualGap(points: List<PairPrice>, date: String): List<Double> =
    points.filter { it.date < date }.takeLast(30).mapNotNull { it.gap }
