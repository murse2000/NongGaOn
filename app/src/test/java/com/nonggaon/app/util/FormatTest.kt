package com.nonggaon.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatTest {

    @Test
    fun `formatPrice formats with thousands separator`() {
        assertEquals("46,205", formatPrice(46205.0))
        assertEquals("-", formatPrice(0.0))
    }

    @Test
    fun `formatSharePercent and formatPercentValue`() {
        assertEquals("41.5%", formatSharePercent(1990.0, 4790.0))
        assertEquals("-", formatSharePercent(0.0, 4790.0))
        assertEquals("-", formatSharePercent(10.0, 0.0))
        assertEquals("16.7%", formatPercentValue(16.7))
        assertEquals("-", formatPercentValue(0.0))
    }

    @Test
    fun `formatQuantity keeps integers and rounds decimals to one place`() {
        assertEquals("0", formatQuantity(0.0))
        assertEquals("1,234", formatQuantity(1234.0))
        assertEquals("258.5", formatQuantity(258.5))
    }

    @Test
    fun `day change up is positive arrow with percent and gap`() {
        val result = formatDayChange(rate = 103.1, gap = 1067.0)
        assertEquals(1, result?.second)
        assertEquals("+3.1% (+1,067원)", result?.first)
    }

    @Test
    fun `day change down is negative arrow`() {
        val result = formatDayChange(rate = 97.9, gap = -970.0)
        assertEquals(-1, result?.second)
        assertEquals("-2.1% (-970원)", result?.first)
    }

    @Test
    fun `day change flat is zero arrow`() {
        val result = formatDayChange(rate = 100.0, gap = 0.0)
        assertEquals(0, result?.second)
        assertEquals("보합 0.0%", result?.first)
    }

    @Test
    fun `day change without data returns null`() {
        assertNull(formatDayChange(rate = 0.0, gap = 0.0))
        assertNull(formatDayChange(rate = -1.0, gap = 0.0))
    }

    @Test
    fun `korean date includes weekday`() {
        // 2026-12-11 is Friday
        assertEquals("12월 11일 (금)", formatKoreanDate("20261211"))
        // 잘못된 날짜 문자열은 원문 그대로 반환
        assertEquals("invalid", formatKoreanDate("invalid"))
    }

    @Test
    fun `parseYyyymmdd rejects invalid input`() {
        assertNull(parseYyyymmdd("not-a-date"))
        assertEquals("20261211", parseYyyymmdd("20261211").toString().replace("-", ""))
    }
}
