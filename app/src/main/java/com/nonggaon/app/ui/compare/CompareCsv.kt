package com.nonggaon.app.ui.compare

import com.nonggaon.app.data.model.CorpGrade
import com.nonggaon.app.data.model.CorpsResponse
import java.util.Locale

/** 법인 비교 화면을 CSV 텍스트로 변환한다 (공유/엑셀 활용). */
object CompareCsv {

    private const val HEADER =
        "시장,품목,기준일,등급,단위,법인,평균가,전일가,전일대비(%),최고가,최저가,수량,점유율(%)"

    fun build(
        marketName: String,
        corps: CorpsResponse,
        grade: CorpGrade?,
        unitName: String,
    ): String = buildString {
        appendLine(HEADER)
        if (grade == null) {
            appendRow(
                marketName, corps.itemName, corps.date, "전체", "", "시장 전체",
                corps.todayAvg, 0.0, 0.0, corps.todayMax, corps.todayLow, 0.0, 0.0,
            )
            corps.corporations.filter { it.avgPrice > 0 }
                .sortedByDescending { it.avgPrice }
                .forEach { c ->
                    appendRow(
                        marketName, corps.itemName, corps.date, "전체", "", c.corpName,
                        c.avgPrice, 0.0, 0.0, c.maxPrice, c.lowPrice, 0.0, 0.0,
                    )
                }
        } else {
            val gradeLabel = "${grade.gradeName}(${grade.gradeLabel})"
            val totalQty = grade.quantity
            appendRow(
                marketName, corps.itemName, corps.date, gradeLabel, unitName, "등급 평균",
                grade.avgPrice, grade.prevAvgPrice, grade.dayRate, grade.maxPrice, grade.lowPrice,
                totalQty, if (totalQty > 0) 100.0 else 0.0,
            )
            grade.corporations.filter { it.avgPrice > 0 }
                .sortedByDescending { it.avgPrice }
                .forEach { c ->
                    val share = if (totalQty > 0) round1(c.quantity / totalQty * 100) else 0.0
                    appendRow(
                        marketName, corps.itemName, corps.date, gradeLabel, unitName, c.corpName,
                        c.avgPrice, 0.0, c.dayRate, c.maxPrice, c.lowPrice, c.quantity, share,
                    )
                }
        }
    }.trimEnd().toString()

    private fun StringBuilder.appendRow(
        market: String,
        item: String,
        date: String,
        grade: String,
        unit: String,
        corp: String,
        avg: Double,
        prevAvg: Double,
        dayRate: Double,
        max: Double,
        low: Double,
        qty: Double,
        share: Double,
    ) {
        val fields = listOf(
            market,
            item.trim(),
            date,
            grade,
            unit,
            corp,
            number(avg),
            number(prevAvg),
            if (dayRate > 0) String.format(Locale.US, "%.2f", dayRate - 100) else "",
            number(max),
            number(low),
            number(qty),
            if (share > 0) String.format(Locale.US, "%.1f", share) else "",
        )
        appendLine(fields.joinToString(",") { escape(it) })
    }

    private fun number(value: Double): String {
        if (value <= 0.0) return ""
        return if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    private fun round1(value: Double): Double = Math.round(value * 10.0) / 10.0

    private fun escape(field: String): String {
        if (field.contains(',') || field.contains('"') || field.contains('\n')) {
            return "\"" + field.replace("\"", "\"\"") + "\""
        }
        return field
    }
}
