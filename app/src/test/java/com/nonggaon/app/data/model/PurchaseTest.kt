package com.nonggaon.app.data.model

import org.junit.Assert.*
import org.junit.Test

class PurchaseTest {
    val a = Lot("A","0","20kg","국내산","제주","당근",100.0,1.0)
    val b = a.copy(price = 200.0, qty = 3.0)
    @Test fun weighted() {
        val rows = listOf(a,b)
        assertEquals(175.0, rows.mean(), 0.0)
        val d = distribution(rows)
        assertEquals(200.0,d.median,0.0)
        assertEquals(4.0,d.bins.sumOf { it.volume },0.0)
        assertEquals(150.0,distribution(listOf(a,b.copy(qty=1.0))).median,0.0)
        assertEquals(1,distribution(listOf(a)).bins.size)
    }
    @Test fun sameConditions() {
        val f = BuyerFilter("0","20kg","국내산","제주","당근")
        assertTrue(f.matches(a))
        assertFalse(f.matches(a.copy(unit="10kg")))
        assertFalse(f.matches(a.copy(origin="수입산")))
        assertFalse(f.matches(a.copy(grade="1")))
    }
    @Test fun sameDay() {
        val days = listOf(MarketDay("GARAK","01",false,listOf(a)),
            MarketDay("GANGSEO","01",false,listOf(b)),
            MarketDay("GARAK","02",false,listOf(a)),
            MarketDay("GANGSEO","02",true,emptyList()),
            MarketDay("GARAK","03",false,listOf(a,b)),
            MarketDay("GANGSEO","03",false,listOf(a)))
        val prices = series(days)
        assertNull(prices[1].gap)
        assertEquals(listOf(100.0),usualGap(prices,"03"))
        assertEquals(75.0,prices.last().gap!!,0.0)
        val ranks = rankings(days,"03")
        assertEquals("GANGSEO",ranks.first().market)
        assertNull(ranks.first().change)
        assertEquals(75.0,ranks.last().change!!,0.0)
    }
}
