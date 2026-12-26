package com.arcane.localstream

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.ui.LocalStreamViewModel
import com.arcane.localstream.saf.PersistedSafGrant
import com.arcane.localstream.saf.SafPermissionInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the read-only diagnostic against the real ContentResolver on the test device.
 * It intentionally does not take or release any URI permission.
 */
@RunWith(AndroidJUnit4::class)
class SafPermissionInspectorInstrumentationTest {

    @Test
    fun inspectorMatchesAndroidPersistedGrantSnapshotWithoutChangingIt() {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        fun platformSnapshot(): List<PersistedSafGrant> =
            resolver.persistedUriPermissions
                .map {
                    PersistedSafGrant(
                        uri = it.uri.toString(),
                        canRead = it.isReadPermission,
                        canWrite = it.isWritePermission
                    )
                }
                .distinctBy { it.uri }
                .sortedBy { it.uri }

        val before = platformSnapshot()
        val inspected = SafPermissionInspector.snapshot(resolver)
        val after = platformSnapshot()

        assertEquals("Inspector output must match Android's persisted grant list", before, inspected)
        assertEquals("Read-only inspection must not mutate persisted grants", before, after)
        assertEquals("Inspector results must be sorted by URI", inspected.map { it.uri }.sorted(), inspected.map { it.uri })
        assertTrue("Every reported grant must include at least one permission flag", inspected.all { it.canRead || it.canWrite })
    }

    @Test
    fun inspectorReportsAnEmptyListWhenAndroidHasNoPersistedGrants() {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val expected = resolver.persistedUriPermissions
            .map { PersistedSafGrant(it.uri.toString(), it.isReadPermission, it.isWritePermission) }
            .distinctBy { it.uri }
            .sortedBy { it.uri }
        assertEquals(expected, SafPermissionInspector.snapshot(resolver))
    }

    @Test
    fun appDoesNotRegisterTreeWhenAndroidCannotPersistReadGrant() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as Application
        val store = LocalStreamStore.getInstance(context)
        val beforeIds = kotlinx.coroutines.runBlocking { store.getShares().map { it.id }.toSet() }
        val uri = Uri.parse("content://no.such.provider/tree/no_grant_${System.currentTimeMillis()}")

        val viewModelStore = ViewModelStore()
        try {
            val viewModel = ViewModelProvider(
                viewModelStore,
                ViewModelProvider.AndroidViewModelFactory.getInstance(app)
            )[LocalStreamViewModel::class.java]
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewModel.registerSafTree(uri, "Must not be added", requestWrite = false)
            }

            val afterIds = kotlinx.coroutines.runBlocking { store.getShares().map { it.id }.toSet() }
            assertEquals("A share must not be created without a persisted read grant", beforeIds, afterIds)
        } finally {
            viewModelStore.clear()
        }
    }
}
