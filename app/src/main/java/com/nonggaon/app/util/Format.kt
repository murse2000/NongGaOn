package com.nonggaon.app.util

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** yyyyMMdd -> "12월 11일 (금)" 표기 helpers */

private val PRICE_FORMAT: NumberFormat = NumberFormat.getNumberInstance(Locale.KOREA).apply {
    maximumFractionDigits = 0
    minimumFractionDigits = 0
}

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

fun formatPrice(value: Double): String =
    if (value <= 0.0) "-" else PRICE_FORMAT.format(value.toLong())

/** 물량 점유율 표기: part/total → "41.5%" (데이터 없으면 "-") */
fun formatSharePercent(part: Double, total: Double): String {
    if (part <= 0.0 || total <= 0.0) return "-"
    return String.format(Locale.KOREA, "%.1f%%", part / total * 100.0)
}

/** 이미 백분율(%)로 계산된 값 표기: 41.5 → "41.5%" */
fun formatPercentValue(value: Double): String =
    if (value <= 0.0) "-" else String.format(Locale.KOREA, "%.1f%%", value)

/** 거래량 등 수량 표기 (정수면 정수, 소수면 소수 1자리) */
fun formatQuantity(value: Double): String {
    if (value <= 0.0) return "0"
    return if (value == value.toLong().toDouble()) {
        PRICE_FORMAT.format(value.toLong())
    } else {
        String.format(Locale.KOREA, "%.1f", value)
    }
}

fun formatSignedGap(value: Double): String {
    if (value == 0.0) return "보합"
    val sign = if (value > 0) "+" else "-"
    return "$sign${PRICE_FORMAT.format(kotlin.math.abs(value).toLong())}원"
}

/**
 * 전일 지수(100=전일 동일)를 등락 표기로.
 * 0이거나 유효하지 않으면 null.
 */
fun formatDayChange(rate: Double, gap: Double): Pair<String, Int>? {
    if (rate <= 0.0) return null
    val percent = rate - 100.0
    val arrow = when {
        percent > 0.05 -> 1
        percent < -0.05 -> -1
        else -> 0
    }
    val sign = when {
        percent > 0.05 -> "+"
        percent < -0.05 -> "-"
        else -> ""
    }
    val text = if (arrow == 0) {
        "보합 0.0%"
    } else {
        "$sign${String.format(Locale.KOREA, "%.1f", kotlin.math.abs(percent))}% (${formatSignedGap(gap)})"
    }
    return text to arrow
}

fun parseYyyymmdd(date: String): LocalDate? = try {
    LocalDate.parse(date, DATE_FMT)
} catch (e: Exception) {
    null
}

fun formatKoreanDate(date: String): String {
    val parsed = parseYyyymmdd(date) ?: return date
    val weekday = when (parsed.dayOfWeek) {
        java.time.DayOfWeek.MONDAY -> "월"
        java.time.DayOfWeek.TUESDAY -> "화"
        java.time.DayOfWeek.WEDNESDAY -> "수"
        java.time.DayOfWeek.THURSDAY -> "목"
        java.time.DayOfWeek.FRIDAY -> "금"
        java.time.DayOfWeek.SATURDAY -> "토"
        java.time.DayOfWeek.SUNDAY -> "일"
    }
    return "${parsed.monthValue}월 ${parsed.dayOfMonth}일 ($weekday)"
}

fun formatShortDate(date: String): String {
    val parsed = parseYyyymmdd(date) ?: return date
    return "${parsed.monthValue}/${parsed.dayOfMonth}"
}
