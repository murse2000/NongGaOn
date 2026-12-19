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
        assertEquals("", parsed.gradeUnit)
        assertEquals("", parsed.gradeSource)
        assertEquals(100.0, parsed.corporations[0].avgPrice, 0.0)
    }
}
