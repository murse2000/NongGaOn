package com.nonggaon.app.dispatch

import com.nonggaon.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class QuotesTest {
    @Test fun unitConversion() {
        assertEquals(0.5, kilograms("500g")!!, 0.0)
        assertEquals(20.0, kilograms("20 KG 망")!!, 0.0)
        listOf("0kg","2개","10kg×2","1~2kg","").forEach { assertNull(kilograms(it)) }
    }

    @Test fun netAmount() {
        assertEquals(3732000L, Cost(250000, 50000, 4.0).net(42000.0, 100))
        assertEquals(3776000L, Cost(350000, 50000, 4.0).net(43500.0, 100))
        assertEquals(-50L, Cost(100, 0, 0.0).net(50.0, 1))
    }

    @Test fun legacyMixedOrigins() {
        val entry = CorpBreakdownEntry("제주특별자치도 서귀포시", 1000.0, quantity = 4.0)
        val b = CorpBreakdownResponse(origins = listOf(entry),
            breeds = listOf(entry.copy(name = "당근(수입)"), entry.copy(name = "당근")))
        assertEquals("국내산", groups(b.copy(breeds = b.breeds.takeLast(1))).single().name)
        assertEquals("미상", groups(b).single().name)
        assertEquals("수입산", groups(b.copy(breeds = b.breeds.take(1))).single().name)
        assertEquals("국내산", groups(b.copy(originGroups = listOf(entry.copy(name = "국내산")))).single().name)
    }
}
