package com.nonggaon.app.ui.compare

import com.nonggaon.app.data.model.CorpGrade
import com.nonggaon.app.data.model.CorpPrice
import com.nonggaon.app.data.model.CorpsResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareCsvTest {

    private val corps = CorpsResponse(
        market = "GARAK",
        itemId = "carrot",
        date = "20261219",
        itemName = "당근  20키로상자",
        todayAvg = 43997.0,
        todayMax = 57000.0,
        todayLow = 6500.0,
        corporations = listOf(
            CorpPrice("서울청과", avgPrice = 42415.0, maxPrice = 50000.0, lowPrice = 22000.0),
            CorpPrice("한국청과", avgPrice = 43360.0, maxPrice = 57000.0, lowPrice = 23000.0),
        ),
    )

    @Test
    fun `all grade csv has header total and corporation rows`() {
        val csv = CompareCsv.build("가락시장", corps, null, "")
        val lines = csv.lines()
        assertEquals(4, lines.size)
        assertTrue(lines[0].startsWith("시장,품목,기준일,등급,단위,법인,평균가"))
        assertTrue(lines[1].contains("가락시장,당근  20키로상자,20261219,전체,,시장 전체,43997,"))
        // 가격 내림차순
        assertTrue(lines[2].contains(",한국청과,43360,"))
        assertTrue(lines[3].contains(",서울청과,42415,"))
    }

    @Test
    fun `grade csv includes previous price change quantity and share`() {
        val grade = CorpGrade(
            gradeCode = "0",
            gradeName = "특",
            gradeLabel = "특(1등)",
            avgPrice = 5922.1,
            prevAvgPrice = 6242.6,
            dayGap = -320.5,
            dayRate = 94.87,
            maxPrice = 6600.0,
            lowPrice = 5300.0,
            quantity = 4790.0,
            corporations = listOf(
                CorpPrice("중앙청과", 6333.3, 6600.0, 6000.0, quantity = 600.0, dayRate = 98.62),
                CorpPrice("한국청과", 6058.8, 6600.0, 5300.0, quantity = 1990.0, dayRate = 95.11),
            ),
        )
        val csv = CompareCsv.build("가락시장", corps, grade, "10kg")
        val lines = csv.lines()
        assertEquals(4, lines.size)
        // 등급 평균: 전일가, 전일대비(%), 수량, 점유율 100
        assertTrue(lines[1].contains(",특(특(1등)),10kg,등급 평균,5922.1,6242.6,-5.13,6600,5300"))
        assertTrue(lines[1].endsWith(",4790,100.0"))
        // 법인별: 점유율 = 수량/등급수량*100
        assertTrue(lines[2].contains(",중앙청과,6333.3,,-1.38,6600,6000,600,12.5"))
        assertTrue(lines[3].contains(",한국청과,6058.8,,-4.89,6600,5300,1990,41.5"))
        assertFalse(csv.contains("서울청과"))
    }

    @Test
    fun `csv escapes commas and quotes`() {
        val quoted = corps.copy(itemName = "당근, \"특\" 상자")
        val csv = CompareCsv.build("가락시장", quoted, null, "")
        assertTrue(csv.contains("\"당근, \"\"특\"\" 상자\""))
    }
}
