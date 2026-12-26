package com.arcane.localstream.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.data.AuditLogEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.security.KeyCrypto
import com.arcane.localstream.saf.SafPermissionRevoker
import com.arcane.localstream.saf.SafPermissionReleaseResult
import com.arcane.localstream.saf.PersistedSafGrant
import com.arcane.localstream.saf.SafPermissionInspector
import com.arcane.localstream.service.LocalStreamService
import com.arcane.localstream.service.ServerStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppTab(val label: String) {
    SERVER("Server"),
    SHARES("Shares"),
    KEYS("Keys"),
    LOGS("Logs"),
    SETTINGS("Settings")
}

data class DashboardUiState(
    val activeTab: AppTab = AppTab.SERVER,
    val port: Int = LocalStreamService.DEFAULT_PORT,
    val autoStopLabel: String = "Auto-stop 1h",
    val serverStatus: ServerStatus = ServerStatus.Stopped,
    val shares: List<ShareEntity> = emptyList(),
    val keys: List<ApiKeyEntity> = emptyList(),
    val logs: List<AuditLogEntity> = emptyList(),
    val lastGeneratedKeyPlaintext: String? = null,
    val masterKeyPlaintext: String? = null,
    val showQrSheet: Boolean = false,
    val logFilter: String = "ALL",
    val persistedSafGrants: List<PersistedSafGrant> = emptyList(),
    val safPermissionsRefreshedAtEpochMs: Long? = null,
    val safPermissionInspectorError: String? = null
)

class LocalStreamViewModel(app: Application) : AndroidViewModel(app) {

    companion object { private val AUTO_STOP_OPTIONS = setOf("Auto-stop 15m", "Auto-stop 1h", "Auto-stop 4h", "Never") }

    private val store = LocalStreamStore.getInstance(app)
    private val settingsPrefs = app.getSharedPreferences("local_stream_settings", 0)

    private val _tab = MutableStateFlow(AppTab.SERVER)
    private val _port = MutableStateFlow(LocalStreamService.DEFAULT_PORT)
    private val _autoStopLabel = MutableStateFlow((settingsPrefs.getString("auto_stop_label", "Auto-stop 1h") ?: "Auto-stop 1h").takeIf { it in AUTO_STOP_OPTIONS } ?: "Auto-stop 1h")
    private val _lastGeneratedKey = MutableStateFlow<String?>(null)
    private val _masterKey = MutableStateFlow<String?>(null)
    private val _showQrSheet = MutableStateFlow(false)
    private val _logFilter = MutableStateFlow("ALL")
    private val _persistedSafGrants = MutableStateFlow<List<PersistedSafGrant>>(emptyList())
    private val _safPermissionsRefreshedAt = MutableStateFlow<Long?>(null)
    private val _safPermissionInspectorError = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        _tab,
        _port,
        _autoStopLabel,
        LocalStreamService.status,
        store.observeShares(),
        store.observeActiveKeys(),
        store.observeRecentLogs(200),
        _lastGeneratedKey,
        _masterKey,
        _showQrSheet,
        _logFilter,
        _persistedSafGrants,
        _safPermissionsRefreshedAt,
        _safPermissionInspectorError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        DashboardUiState(
            activeTab = values[0] as AppTab,
            port = values[1] as Int,
            autoStopLabel = values[2] as String,
            serverStatus = values[3] as ServerStatus,
            shares = values[4] as List<ShareEntity>,
            keys = values[5] as List<ApiKeyEntity>,
            logs = values[6] as List<AuditLogEntity>,
            lastGeneratedKeyPlaintext = values[7] as String?,
            masterKeyPlaintext = values[8] as String?,
            showQrSheet = values[9] as Boolean,
            logFilter = values[10] as String,
            persistedSafGrants = values[11] as List<PersistedSafGrant>,
            safPermissionsRefreshedAtEpochMs = values[12] as Long?,
            safPermissionInspectorError = values[13] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState()
    )

    private val _selectedShareRules = MutableStateFlow<List<AccessRuleEntity>>(emptyList())
    val selectedShareRules: StateFlow<List<AccessRuleEntity>> = _selectedShareRules.asStateFlow()

    init {
        viewModelScope.launch {
            _masterKey.value = try {
                KeyCrypto.getOrCreateMasterKey(getApplication())
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _tab.value = tab
    }

    fun setPort(port: Int) {
        _port.value = port.coerceIn(1024, 65535)
    }

    fun setAutoStopLabel(label: String) {
        if (label !in AUTO_STOP_OPTIONS) return
        _autoStopLabel.value = label
        settingsPrefs.edit().putString("auto_stop_label", label).apply()
    }

    fun setShowQrSheet(show: Boolean) {
        _showQrSheet.value = show
    }

    fun setLogFilter(filter: String) {
        _logFilter.value = filter
    }

    /** Refreshes Android's persisted SAF grants; this is diagnostic only and never changes permissions. */
    fun refreshSafPermissions() {
        try {
            _persistedSafGrants.value = SafPermissionInspector.snapshot(getApplication<Application>().contentResolver)
            _safPermissionsRefreshedAt.value = System.currentTimeMillis()
            _safPermissionInspectorError.value = null
        } catch (error: SecurityException) {
            _safPermissionInspectorError.value = "Android denied access to the persisted-permission list."
        } catch (error: RuntimeException) {
            _safPermissionInspectorError.value = "Could not read persisted permissions (${error.javaClass.simpleName})."
        }
    }

    fun toggleServer() {
        val ctx = getApplication<Application>()
        when (LocalStreamService.status.value) {
            is ServerStatus.Running, is ServerStatus.Starting -> LocalStreamService.stop(ctx)
            is ServerStatus.Stopped, is ServerStatus.Error -> LocalStreamService.start(ctx, _port.value, autoStopMillis(_autoStopLabel.value))
        }
    }

    fun registerSafTree(treeUri: Uri, alias: String, requestWrite: Boolean = false) {
        val ctx = getApplication<Application>()
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (requestWrite) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0

        try {
            ctx.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // If a requested read/write grant cannot be persisted, make one read-only attempt.
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Checked below: never register a share without a persisted read grant.
            }
        } catch (_: IllegalArgumentException) {
            // Invalid flags/URI: a read-only attempt may still succeed for a valid picker result.
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Checked below: never register a share without a persisted read grant.
            }
        }

        val hasRead = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        if (!hasRead) {
            Toast.makeText(
                ctx,
                "Android did not grant persistent read access. The folder was not added.",
                Toast.LENGTH_LONG
            ).show()
            refreshSafPermissions()
            return
        }

        val hasWrite = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isWritePermission
        }

        val shareId = "share_${UUID.randomUUID().toString().take(8)}"
        val share = ShareEntity(
            id = shareId,
            alias = alias.ifBlank { treeUri.lastPathSegment ?: "SAF Share" },
            treeUri = treeUri.toString(),
            hasPersistableWrite = hasWrite,
            isEnabled = true,
            defaultVisibility = Visibility.PRIVATE,
            defaultKeyPolicy = KeyPolicy.MASTER_KEY,
            defaultDownloadPolicy = DownloadPolicy.STREAM_ONLY,
            createdAtEpochMs = System.currentTimeMillis()
        )
        val rootRule = AccessRuleEntity(
            id = "rule_${UUID.randomUUID().toString().take(8)}",
            shareId = shareId,
            relativePath = "",
            visibility = Visibility.PRIVATE,
            allowRead = true,
            allowWrite = false,
            allowDelete = false,
            downloadPolicy = DownloadPolicy.STREAM_ONLY,
            keyPolicy = KeyPolicy.MASTER_KEY,
            requiredKeyId = null
        )

        viewModelScope.launch {
            store.upsertShare(share)
            store.upsertRule(rootRule)
            refreshSafPermissions()
        }
    }

    /**
     * Revokes this folder's persisted SAF grant and removes all Local Stream registrations
     * pointing at the same exact tree URI. The underlying provider document is never deleted.
     */
    fun revokeFolderAccess(share: ShareEntity) {
        viewModelScope.launch {
            val matchingShares = store.getShares().filter { it.treeUri == share.treeUri }
            if (matchingShares.isEmpty()) return@launch

            // Disable every duplicate registration before releasing the shared URI grant.
            matchingShares.forEach { store.upsertShare(it.copy(isEnabled = false)) }

            val uri = Uri.parse(share.treeUri)
            val permissionResult = try {
                SafPermissionRevoker.release(getApplication<Application>().contentResolver, uri)
            } catch (error: SecurityException) {
                Toast.makeText(
                    getApplication(),
                    "Folder access could not be revoked. The share is disabled; try again.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            } catch (error: IllegalArgumentException) {
                Toast.makeText(
                    getApplication(),
                    "Android rejected the folder permission release. The share is disabled.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            } catch (error: IllegalStateException) {
                Toast.makeText(
                    getApplication(),
                    "Android still reports folder permission after release. The share remains disabled; access was not confirmed revoked.",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            val removed = store.deleteSharesForTreeUri(share.treeUri)
            refreshSafPermissions()
            _selectedShareRules.value = emptyList()
            val message = if (permissionResult == SafPermissionReleaseResult.RELEASED) {
                "Folder access revoked and verified. $removed registration(s) removed; your files were not deleted."
            } else {
                "Folder removed from Local Stream. Android reported no persisted grant for this folder."
            }
            Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
        }
    }

    fun loadRulesForShare(shareId: String) {
        viewModelScope.launch {
            _selectedShareRules.value = store.getRulesForShare(shareId)
        }
    }

    fun saveRule(rule: AccessRuleEntity) {
        viewModelScope.launch {
            store.upsertRule(rule)
            _selectedShareRules.value = store.getRulesForShare(rule.shareId)
        }
    }

    fun toggleShareEnabled(share: ShareEntity) {
        viewModelScope.launch {
            store.upsertShare(share.copy(isEnabled = !share.isEnabled))
        }
    }

    fun createScopedKey(label: String, scopeShareId: String?, ttlHours: Long?, maxUses: Int? = null) {
        val rawToken = "ls_scoped_" + KeyCrypto.generateToken(20)
        val saltHex = KeyCrypto.generateSaltHex()
        val hashHex = KeyCrypto.hashToken(rawToken, saltHex)
        val now = System.currentTimeMillis()
        val safeTtlHours = ttlHours?.coerceIn(1L, 24L * 365L * 10L)
        val expiresAt = safeTtlHours?.let { now + it * 3_600_000L }

        val entity = ApiKeyEntity(
            id = "key_${UUID.randomUUID().toString().take(8)}",
            label = label.ifBlank { "Scoped Key" },
            keyHash = hashHex,
            saltHex = saltHex,
            scopeShareId = scopeShareId,
            expiresAtEpochMs = expiresAt,
            maxUses = maxUses?.takeIf { it > 0 },
            isActive = true,
            createdAtEpochMs = now
        )

        viewModelScope.launch {
            if (scopeShareId != null && store.getShare(scopeShareId) == null) return@launch
            store.upsertKey(entity)
            _lastGeneratedKey.value = rawToken
        }
    }

    private fun autoStopMillis(label: String): Long = when (label) {
        "Auto-stop 15m" -> 15L * 60_000L
        "Auto-stop 4h" -> 4L * 60L * 60_000L
        "Never" -> 0L
        else -> LocalStreamService.DEFAULT_AUTO_STOP_MS
    }

    fun clearLastGeneratedKey() {
        _lastGeneratedKey.value = null
    }

    fun revokeKey(keyId: String) {
        viewModelScope.launch {
            store.revokeKey(keyId)
        }
    }
}
