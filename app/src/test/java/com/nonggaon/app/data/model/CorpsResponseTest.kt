package com.nonggaon.app.data.model

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CorpsResponseTest {

    private val gson = Gson()

    @Test
    fun `parses grade breakdown and total corporations`() {
        val json = """
            {
              "market": "GARAK",
              "itemId": "carrot",
              "date": "20261219",
              "itemName": "당근  20키로상자",
              "todayAvg": 43997.0,
              "todayMax": 57000.0,
              "todayLow": 6500.0,
              "dayRate": 87.65,
              "corporations": [
                {"corpName": "서울청과", "avgPrice": 42415.0, "maxPrice": 50000.0, "lowPrice": 22000.0}
              ],
              "grades": [
                {
                  "gradeCode": "0",
                  "gradeName": "특",
                  "gradeLabel": "특(1등)",
                  "avgPrice": 5922.1,
                  "maxPrice": 7000.0,
                  "lowPrice": 4500.0,
                  "quantity": 4790.0,
                  "corporations": [
                    {
                      "corpName": "한국청과",
                      "avgPrice": 6058.8,
                      "maxPrice": 7000.0,
                      "lowPrice": 5000.0,
                      "quantity": 1990.0
                    }
                  ]
                }
              ],
              "gradeUnit": "10kg",
              "gradeSource": "도매시장법인 경매결과(출하자 부여 등급)"
            }
        """.trimIndent()
        val parsed = gson.fromJson(json, CorpsResponse::class.java)
        assertEquals("GARAK", parsed.market)
        assertEquals(1, parsed.corporations.size)
        // 전체 법인별가격에는 수량이 없으므로 기본값 0
        assertEquals(0.0, parsed.corporations[0].quantity, 0.0)
        assertEquals(1, parsed.grades.size)
        val grade = parsed.grades[0]
        assertEquals("0", grade.gradeCode)
        assertEquals("특", grade.gradeName)
        assertEquals("특(1등)", grade.gradeLabel)
        assertEquals(5922.1, grade.avgPrice, 0.001)
        assertEquals(1, grade.corporations.size)
        assertEquals("한국청과", grade.corporations[0].corpName)
        assertEquals(6058.8, grade.corporations[0].avgPrice, 0.001)
        assertEquals(1990.0, grade.corporations[0].quantity, 0.0)
        assertEquals("10kg", parsed.gradeUnit)
    }

    @Test
    fun `parses legacy response without grade fields using defaults`() {
        val json = """
            {
              "market": "GARAK",
              "itemId": "carrot",
              "date": "20261219",
              "corporations": [
                {"corpName": "서울청과", "avgPrice": 100.0, "maxPrice": 200.0, "lowPrice": 50.0}
              ]
            }
        """.trimIndent()
        val parsed = gson.fromJson(json, CorpsResponse::class.java)
        assertTrue(parsed.grades.isEmpty())
        assertTrue(parsed.gradeUnits.isEmpty())
        assertEquals("", parsed.gradeUnit)
        assertEquals("", parsed.gradeSource)
        assertEquals(100.0, parsed.corporations[0].avgPrice, 0.0)
    }

    @Test
    fun `parses grade units and previous day changes`() {
        val json = """
            {
              "market": "GARAK",
              "itemId": "carrot",
              "date": "20261219",
              "gradeUnit": "10kg",
              "gradeUnits": [
                {
                  "unitName": "10kg",
                  "grades": [
                    {
                      "gradeCode": "0", "gradeName": "특", "gradeLabel": "특(1등)",
                      "avgPrice": 5922.1, "maxPrice": 7000.0, "lowPrice": 4500.0, "quantity": 4790.0,
                      "prevAvgPrice": 6242.6, "dayGap": -320.5, "dayRate": 94.87,
                      "corporations": [
                        {
                          "corpName": "한국청과", "avgPrice": 6058.8, "maxPrice": 7000.0, "lowPrice": 5000.0,
                          "quantity": 1990.0, "prevAvgPrice": 6368.0, "dayGap": -309.2, "dayRate": 95.11
                        }
                      ]
                    }
                  ]
                },
                {"unitName": "20kg", "grades": []}
              ]
            }
        """.trimIndent()
        val parsed = gson.fromJson(json, CorpsResponse::class.java)
        assertEquals(2, parsed.gradeUnits.size)
        val unit = parsed.gradeUnits[0]
        assertEquals("10kg", unit.unitName)
        val grade = unit.grades[0]
        assertEquals(-320.5, grade.dayGap, 0.001)
        assertEquals(94.87, grade.dayRate, 0.001)
        assertEquals(6242.6, grade.prevAvgPrice, 0.001)
        val corp = grade.corporations[0]
        assertEquals(-309.2, corp.dayGap, 0.001)
        assertEquals(95.11, corp.dayRate, 0.001)
        assertEquals("20kg", parsed.gradeUnits[1].unitName)
    }

    @Test
    fun `parses corp trend response`() {
        val json = """
            {
              "market": "GARAK", "itemId": "carrot", "corpName": "한국청과",
              "gradeCode": "0", "gradeName": "특", "unitName": "10kg",
              "days": 7, "endDate": "20261219",
              "points": [
                {"date": "20261218", "avgPrice": 6370.5, "maxPrice": 6600.0, "lowPrice": 5300.0, "quantity": 1823.0},
                {"date": "20261219", "avgPrice": 6058.8, "maxPrice": 6600.0, "lowPrice": 5300.0, "quantity": 1990.0}
              ]
            }
        """.trimIndent()
        val parsed = gson.fromJson(json, CorpTrendResponse::class.java)
        assertEquals("한국청과", parsed.corpName)
        assertEquals("특", parsed.gradeName)
        assertEquals("10kg", parsed.unitName)
        assertEquals(7, parsed.days)
        assertEquals(2, parsed.points.size)
        assertEquals("20261219", parsed.points[1].date)
        assertEquals(6058.8, parsed.points[1].avgPrice, 0.001)
        assertEquals(1990.0, parsed.points[1].quantity, 0.0)
    }
}
