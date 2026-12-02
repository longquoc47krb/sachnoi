package app.sachnoi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceProfileTest {
    private val gb = 1024L * 1024 * 1024

    private fun specs(
        ram: Double,
        cores: Int,
        free: Long,
    ) = DeviceSpecs(ram, cores, free * gb)

    @Test
    fun `little RAM, few cores or little storage is the light mode`() {
        assertEquals(PerformanceMode.LITE, PerformanceProfile.detect(specs(3.6, 8, 64)))
        assertEquals(PerformanceMode.LITE, PerformanceProfile.detect(specs(8.0, 8, 3)))
        assertEquals(PerformanceMode.LITE, PerformanceProfile.detect(specs(6.0, 4, 64)))
    }

    @Test
    fun `a strong phone with room is the full mode`() {
        assertEquals(PerformanceMode.FULL, PerformanceProfile.detect(specs(11.5, 8, 200)))
        assertEquals(PerformanceMode.FULL, PerformanceProfile.detect(specs(7.4, 8, 30)))
    }

    @Test
    fun `everything between is balanced`() {
        assertEquals(PerformanceMode.BALANCED, PerformanceProfile.detect(specs(5.5, 8, 40)))
        assertEquals(PerformanceMode.BALANCED, PerformanceProfile.detect(specs(8.0, 8, 12)))
    }

    @Test
    fun `auto follows the detected level and a chosen mode wins over the phone`() {
        val weak = specs(3.0, 8, 64)
        assertEquals(PerformanceMode.LITE, PerformanceProfile.of(PerformanceMode.AUTO, weak).mode)
        assertEquals(PerformanceMode.FULL, PerformanceProfile.of(PerformanceMode.FULL, weak).mode)
    }

    @Test
    fun `the light profile spends less than the full one`() {
        val s = specs(8.0, 8, 64)
        val lite = PerformanceProfile.of(PerformanceMode.LITE, s)
        val full = PerformanceProfile.of(PerformanceMode.FULL, s)
        assertTrue(lite.audioCacheBytes < full.audioCacheBytes)
        assertTrue(lite.prefetch < full.prefetch)
        assertTrue(lite.chapterCache < full.chapterCache)
        assertTrue(lite.maxExpressiveness < full.maxExpressiveness)
        assertFalse(lite.prerender)
        assertFalse(lite.backgroundScans)
        assertFalse(lite.innerPauses)
        assertTrue(full.prerender && full.backgroundScans && full.innerPauses)
    }

    @Test
    fun `threads never exceed the cores`() {
        assertEquals(1, PerformanceProfile.of(PerformanceMode.LITE, specs(3.0, 1, 10)).threads)
        assertEquals(4, PerformanceProfile.of(PerformanceMode.FULL, specs(12.0, 12, 100)).threads)
    }
}
