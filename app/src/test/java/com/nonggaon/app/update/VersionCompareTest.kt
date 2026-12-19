package com.nonggaon.app.update

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionCompareTest {

    private fun cmp(a: String, b: String) = AppUpdater.compareVersions(a, b)

    @Test
    fun `newer minor version compares greater`() {
        assertTrue(cmp("1.5.2", "1.5.1") > 0)
        assertTrue(cmp("1.10.0", "1.9.0") > 0)
        assertTrue(cmp("2.0.0", "1.99.99") > 0)
    }

    @Test
    fun `older version compares less`() {
        assertTrue(cmp("1.4.3", "1.5.0") < 0)
        assertTrue(cmp("1.0.0", "1.0.1") < 0)
    }

    @Test
    fun `same version compares equal`() {
        assertEquals(0, cmp("1.5.1", "1.5.1"))
        assertEquals(0, cmp("1.5", "1.5.0"))
    }

    @Test
    fun `suffix beyond numeric segments does not break numeric comparison`() {
        assertTrue(cmp("1.5.2-beta", "1.5.1") > 0)
    }
}
