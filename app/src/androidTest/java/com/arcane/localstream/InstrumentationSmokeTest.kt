package com.arcane.localstream

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Safe baseline checks that touch only the app's own cache directory. */
@RunWith(AndroidJUnit4::class)
class InstrumentationSmokeTest {
    @Test
    fun targetApplicationContextIsAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.arcane.localstream", context.packageName)
        assertTrue(context.cacheDir.exists())
    }

    @Test
    fun appCacheSupportsTemporaryRoundTripAndCleanup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "instrumentation-smoke-${UUID.randomUUID()}.tmp")
        val expected = "LOCAL-STREAM instrumentation smoke test"
        try {
            file.writeText(expected, Charsets.UTF_8)
            assertEquals(expected, file.readText(Charsets.UTF_8))
        } finally {
            if (file.exists()) assertTrue("Temporary test file cleanup failed", file.delete())
        }
    }
}
