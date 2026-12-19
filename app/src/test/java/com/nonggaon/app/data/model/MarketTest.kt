package com.nonggaon.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketTest {

    @Test
    fun `fromCode finds market in provided list`() {
        val markets = listOf(
            Market.GARAK,
            Market.GANGSEO,
            Market("SUWON", "수원도매시장", hasCorporations = false),
        )
        val found = Market.fromCode("SUWON", markets)
        assertEquals("수원도매시장", found.displayName)
        assertFalse(found.hasCorporations)
    }

    @Test
    fun `fromCode falls back to bundled default markets`() {
        val found = Market.fromCode("GANGSEO")
        assertEquals("강서시장", found.displayName)
        assertTrue(found.hasCorporations)
    }

    @Test
    fun `unknown code keeps code as display name`() {
        val unknown = Market.fromCode("NEW_MARKET", emptyList())
        assertEquals("NEW_MARKET", unknown.code)
        assertEquals("NEW_MARKET", unknown.displayName)
        assertFalse(unknown.hasCorporations)
    }

    @Test
    fun `visible markets filter returns all when no selection`() {
        val markets = listOf(Market.GARAK, Market.GANGSEO, Market("SUWON", "수원도매시장"))
        assertEquals(markets, filterVisibleMarkets(markets, emptySet()))
    }

    @Test
    fun `visible markets filter keeps only selected markets in original order`() {
        val markets = listOf(Market.GARAK, Market.GANGSEO, Market("SUWON", "수원도매시장"))
        val visible = filterVisibleMarkets(markets, setOf("SUWON", "GARAK"))
        assertEquals(listOf("GARAK", "SUWON"), visible.map { it.code })
    }

    @Test
    fun `visible markets filter falls back to all when selection matches nothing`() {
        val markets = listOf(Market.GARAK, Market.GANGSEO)
        assertEquals(markets, filterVisibleMarkets(markets, setOf("REMOVED_MARKET")))
    }
}
