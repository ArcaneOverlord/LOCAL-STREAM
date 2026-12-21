package com.arcane.localstream.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arcane.localstream.data.AccessRuleEntity
import com.arcane.localstream.data.ApiKeyEntity
import com.arcane.localstream.data.AuditLogEntity
import com.arcane.localstream.data.DownloadPolicy
import com.arcane.localstream.data.KeyPolicy
import com.arcane.localstream.data.LocalStreamDatabase
import com.arcane.localstream.data.ShareEntity
import com.arcane.localstream.data.Visibility
import com.arcane.localstream.security.KeyCrypto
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
    val logFilter: String = "ALL"
)

class LocalStreamViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = LocalStreamDatabase.getInstance(app).dao()

    private val _tab = MutableStateFlow(AppTab.SERVER)
    private val _port = MutableStateFlow(LocalStreamService.DEFAULT_PORT)
    private val _autoStopLabel = MutableStateFlow("Auto-stop 1h")
    private val _lastGeneratedKey = MutableStateFlow<String?>(null)
    private val _masterKey = MutableStateFlow<String?>(null)
    private val _showQrSheet = MutableStateFlow(false)
    private val _logFilter = MutableStateFlow("ALL")

    val uiState: StateFlow<DashboardUiState> = combine(
        _tab,
        _port,
        _autoStopLabel,
        LocalStreamService.status,
        dao.observeShares(),
        dao.observeActiveKeys(),
        dao.observeRecentLogs(200),
        _lastGeneratedKey,
        _masterKey,
        _showQrSheet,
        _logFilter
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
            logFilter = values[10] as String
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
            _masterKey.value = KeyCrypto.getOrCreateMasterKey(getApplication())
        }
    }

    fun selectTab(tab: AppTab) {
        _tab.value = tab
    }

    fun setPort(port: Int) {
        _port.value = port.coerceIn(1024, 65535)
    }

    fun setAutoStopLabel(label: String) {
        _autoStopLabel.value = label
    }

    fun setShowQrSheet(show: Boolean) {
        _showQrSheet.value = show
    }

    fun setLogFilter(filter: String) {
        _logFilter.value = filter
    }

    fun toggleServer() {
        val ctx = getApplication<Application>()
        when (LocalStreamService.status.value) {
            is ServerStatus.Running, is ServerStatus.Starting -> LocalStreamService.stop(ctx)
            is ServerStatus.Stopped, is ServerStatus.Error -> LocalStreamService.start(ctx, _port.value)
        }
    }

    fun registerSafTree(treeUri: Uri, alias: String, requestWrite: Boolean = false) {
        val ctx = getApplication<Application>()
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            if (requestWrite) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0

        try {
            ctx.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // Read-only fallback
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
        }

        val hasWrite = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isWritePermission
        }

        val shareId = "share_${UUID.randomUUID().toString().take(8)}"
        viewModelScope.launch {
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
            dao.upsertShare(share)
            dao.upsertRule(
                AccessRuleEntity(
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
            )
        }
    }

    fun loadRulesForShare(shareId: String) {
        viewModelScope.launch {
            _selectedShareRules.value = dao.getRulesForShare(shareId)
        }
    }

    fun saveRule(rule: AccessRuleEntity) {
        viewModelScope.launch {
            dao.upsertRule(rule)
            _selectedShareRules.value = dao.getRulesForShare(rule.shareId)
        }
    }

    fun toggleShareEnabled(share: ShareEntity) {
        viewModelScope.launch {
            dao.upsertShare(share.copy(isEnabled = !share.isEnabled))
        }
    }

    fun createScopedKey(label: String, scopeShareId: String?, ttlHours: Long?) {
        val rawToken = "ls_scoped_" + KeyCrypto.generateToken(20)
        val saltHex = KeyCrypto.generateSaltHex()
        val hashHex = KeyCrypto.hashToken(rawToken, saltHex)
        val now = System.currentTimeMillis()
        val expiresAt = ttlHours?.let { now + it * 3_600_000L }

        viewModelScope.launch {
            dao.upsertKey(
                ApiKeyEntity(
                    id = "key_${UUID.randomUUID().toString().take(8)}",
                    label = label.ifBlank { "Scoped Key" },
                    keyHash = hashHex,
                    saltHex = saltHex,
                    scopeShareId = scopeShareId,
                    expiresAtEpochMs = expiresAt,
                    isActive = true,
                    createdAtEpochMs = now
                )
            )
            _lastGeneratedKey.value = rawToken
        }
    }

    fun clearLastGeneratedKey() {
        _lastGeneratedKey.value = null
    }

    fun revokeKey(keyId: String) {
        viewModelScope.launch {
            dao.revokeKey(keyId)
        }
    }
}
