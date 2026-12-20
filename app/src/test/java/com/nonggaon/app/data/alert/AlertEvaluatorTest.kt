package com.nonggaon.app.data.alert

import com.nonggaon.app.data.model.CorpGrade
import com.nonggaon.app.data.model.CorpGradeUnit
import com.nonggaon.app.data.model.CorpPrice
import com.nonggaon.app.data.model.CorpsResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AlertEvaluatorTest {

    private val corps = CorpsResponse(
        market = "GARAK",
        itemId = "carrot",
        date = "20261219",
        gradeUnits = listOf(
            CorpGradeUnit(
                unitName = "10kg",
                grades = listOf(
                    CorpGrade(
                        gradeCode = "0",
                        gradeName = "특",
                        gradeLabel = "특(1등)",
                        avgPrice = 5922.1,
                        corporations = listOf(CorpPrice("한국청과", 6058.8)),
                    ),
                    CorpGrade(gradeCode = "1", gradeName = "상", avgPrice = 0.0),
                ),
            ),
            CorpGradeUnit(
                unitName = "20kg",
                grades = listOf(
                    CorpGrade(
                        gradeCode = "0",
                        gradeName = "특",
                        gradeLabel = "특(1등)",
                        avgPrice = 42925.4,
                        corporations = listOf(CorpPrice("한국청과", 42066.2)),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `below target hits for market average`() {
        val rule = PriceAlertRule(
            gradeCode = "0", unitName = "10kg", corpName = "ALL",
            above = false, targetPrice = 6000.0,
        )
        val hit = AlertEvaluator.check(rule, corps)
        assertNotNull(hit)
        assertEquals(5922.1, hit!!.currentPrice, 0.001)
        assertEquals("10kg", hit.unitName)
        assertEquals("시장 평균", hit.corpLabel)
        assertEquals("특", hit.gradeName)
    }

    @Test
    fun `below target misses when current price is above target`() {
        val rule = PriceAlertRule(
            gradeCode = "0", unitName = "10kg", corpName = "ALL",
            above = false, targetPrice = 5000.0,
        )
        assertNull(AlertEvaluator.check(rule, corps))
    }

    @Test
    fun `above target hits for specific corp in selected unit`() {
        val rule = PriceAlertRule(
            gradeCode = "0", unitName = "20kg", corpName = "한국청과",
            above = true, targetPrice = 42000.0,
        )
        val hit = AlertEvaluator.check(rule, corps)
        assertNotNull(hit)
        assertEquals(42066.2, hit!!.currentPrice, 0.001)
        assertEquals("한국청과", hit.corpLabel)
        assertEquals("20kg", hit.unitName)
    }

    @Test
    fun `missing grade or corp returns null`() {
        assertNull(AlertEvaluator.check(PriceAlertRule(gradeCode = "1", unitName = "10kg", targetPrice = 100.0), corps))
        assertNull(
            AlertEvaluator.check(
                PriceAlertRule(gradeCode = "0", unitName = "10kg", corpName = "서울청과", above = true, targetPrice = 1.0),
                corps,
            ),
        )
    }

    @Test
    fun `blank unit falls back to first grade unit`() {
        val rule = PriceAlertRule(
            gradeCode = "0", unitName = "", corpName = "ALL",
            above = false, targetPrice = 6000.0,
        )
        val hit = AlertEvaluator.check(rule, corps)
        assertNotNull(hit)
        assertEquals("10kg", hit!!.unitName)
    }
}
