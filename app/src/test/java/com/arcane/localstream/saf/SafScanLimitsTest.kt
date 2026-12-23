package com.arcane.localstream.saf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SafScanLimitsTest {
    @Test fun defaultsBoundDepthEntriesBytesAndDuration() {
        val limits = SafScanLimits()
        assertEquals(32, limits.maxDepth)
        assertEquals(5_000, limits.maxEntries)
        assertEquals(100L * 1024L * 1024L * 1024L, limits.maxTotalBytes)
        assertEquals(15_000L, limits.maxDurationMs)
    }

    @Test fun rejectsNonPositiveOrNegativeLimits() {
        assertThrows(IllegalArgumentException::class.java) { SafScanLimits(maxDepth = -1) }
        assertThrows(IllegalArgumentException::class.java) { SafScanLimits(maxEntries = 0) }
        assertThrows(IllegalArgumentException::class.java) { SafScanLimits(maxTotalBytes = -1L) }
        assertThrows(IllegalArgumentException::class.java) { SafScanLimits(maxDurationMs = 0L) }
    }
}
