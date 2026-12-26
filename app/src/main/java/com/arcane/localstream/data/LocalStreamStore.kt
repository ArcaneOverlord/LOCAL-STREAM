package com.arcane.localstream.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

class LocalStreamStore private constructor(context: Context, preferencesName: String = "local_stream_store_v1") {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    private val _shares = MutableStateFlow(loadShares())
    private val _rules = MutableStateFlow(loadRules())
    private val _keys = MutableStateFlow(loadKeys())
    private val _logs = MutableStateFlow(loadLogs())
    private val keyMutationLock = Any()

    fun observeShares(): Flow<List<ShareEntity>> = _shares.asStateFlow()
    fun observeActiveKeys(): Flow<List<ApiKeyEntity>> = _keys.asStateFlow()
    fun observeRecentLogs(limit: Int = 200): Flow<List<AuditLogEntity>> =
        _logs.asStateFlow().map { logs -> logs.take(limit.coerceIn(1, 200)) }

    suspend fun getShare(shareId: String): ShareEntity? =
        _shares.value.firstOrNull { it.id == shareId }

    suspend fun getShares(): List<ShareEntity> = _shares.value.toList()

    /**
     * Removes every app registration for the exact SAF tree URI, together with its
     * path rules and share-scoped keys. This never calls DocumentsContract.deleteDocument
     * and therefore never deletes the user's folder or its contents.
     */
    suspend fun deleteSharesForTreeUri(treeUri: String): Int {
        val removedIds = _shares.value.filter { it.treeUri == treeUri }.map { it.id }.toSet()
        if (removedIds.isEmpty()) return 0

        val updatedShares = _shares.value.filterNot { it.id in removedIds }
        val updatedRules = _rules.value.filterNot { it.shareId in removedIds }
        _shares.value = updatedShares
        _rules.value = updatedRules
        saveShares(updatedShares)
        saveRules(updatedRules)
        synchronized(keyMutationLock) {
            val updatedKeys = _keys.value.filterNot { it.scopeShareId in removedIds }
            _keys.value = updatedKeys
            saveKeys(updatedKeys)
        }
        return removedIds.size
    }

    suspend fun upsertShare(share: ShareEntity) {
        val updated = listOf(share) + _shares.value.filterNot { it.id == share.id }
        _shares.value = updated
        saveShares(updated)
    }

    suspend fun getRulesForShare(shareId: String): List<AccessRuleEntity> =
        _rules.value.filter { it.shareId == shareId }

    suspend fun deleteShare(shareId: String) {
        val updatedShares = _shares.value.filterNot { it.id == shareId }
        val updatedRules = _rules.value.filterNot { it.shareId == shareId }
        _shares.value = updatedShares
        _rules.value = updatedRules
        saveShares(updatedShares)
        saveRules(updatedRules)
        synchronized(keyMutationLock) {
            val updatedKeys = _keys.value.filterNot { it.scopeShareId == shareId }
            _keys.value = updatedKeys
            saveKeys(updatedKeys)
        }
    }


    suspend fun upsertRule(rule: AccessRuleEntity) {
        // A share may have only one effective rule per exact path. Replace by ID or path.
        val updated = _rules.value.filterNot {
            it.id == rule.id || (it.shareId == rule.shareId && it.relativePath == rule.relativePath)
        } + rule
        _rules.value = updated
        saveRules(updated)
    }

    suspend fun getActiveKeys(): List<ApiKeyEntity> =
        _keys.value.filter { it.isActive }

    suspend fun upsertKey(key: ApiKeyEntity) {
        synchronized(keyMutationLock) {
            val updated = listOf(key) + _keys.value.filterNot { it.id == key.id }
            _keys.value = updated
            saveKeys(updated)
        }
    }

    suspend fun consumeKeyUse(keyId: String, nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        synchronized(keyMutationLock) {
            val current = _keys.value.firstOrNull { it.id == keyId } ?: return@synchronized false
            if (!current.isActive) return@synchronized false
            if (current.expiresAtEpochMs != null && current.expiresAtEpochMs <= nowEpochMs) return@synchronized false
            if (current.maxUses != null && current.usesCount >= current.maxUses) return@synchronized false
            val updated = _keys.value.map { key ->
                if (key.id == keyId) key.copy(usesCount = key.usesCount + 1) else key
            }
            _keys.value = updated
            saveKeys(updated)
            true
        }

    suspend fun revokeKey(keyId: String) {
        synchronized(keyMutationLock) {
            val updated = _keys.value.filterNot { it.id == keyId }
            _keys.value = updated
            saveKeys(updated)
        }
    }

    suspend fun insertLog(log: AuditLogEntity) {
        val nextId = (_logs.value.maxOfOrNull { it.id } ?: 0L) + 1L
        val stamped = if (log.id == 0L) log.copy(id = nextId) else log
        val updated = (listOf(stamped) + _logs.value).take(200)
        _logs.value = updated
        saveLogs(updated)
    }

    suspend fun clearLogs() {
        _logs.value = emptyList()
        saveLogs(emptyList())
    }

    private fun loadShares(): List<ShareEntity> {
        val raw = prefs.getString("shares_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ShareEntity(
                    id = o.getString("id"),
                    alias = o.getString("alias"),
                    treeUri = o.getString("treeUri"),
                    hasPersistableWrite = o.optBoolean("hasPersistableWrite", false),
                    isEnabled = o.optBoolean("isEnabled", true),
                    defaultVisibility = Visibility.valueOf(o.optString("visibility", "PRIVATE")),
                    defaultKeyPolicy = KeyPolicy.valueOf(o.optString("keyPolicy", "MASTER_KEY")),
                    defaultDownloadPolicy = DownloadPolicy.valueOf(o.optString("downloadPolicy", "STREAM_ONLY")),
                    createdAtEpochMs = o.optLong("createdAtEpochMs", 0L)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveShares(items: List<ShareEntity>) {
        val arr = JSONArray()
        items.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("alias", s.alias)
                    put("treeUri", s.treeUri)
                    put("hasPersistableWrite", s.hasPersistableWrite)
                    put("isEnabled", s.isEnabled)
                    put("visibility", s.defaultVisibility.name)
                    put("keyPolicy", s.defaultKeyPolicy.name)
                    put("downloadPolicy", s.defaultDownloadPolicy.name)
                    put("createdAtEpochMs", s.createdAtEpochMs)
                }
            )
        }
        prefs.edit().putString("shares_json", arr.toString()).apply()
    }

    private fun loadRules(): List<AccessRuleEntity> {
        val raw = prefs.getString("rules_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AccessRuleEntity(
                    id = o.getString("id"),
                    shareId = o.getString("shareId"),
                    relativePath = o.optString("relativePath", ""),
                    visibility = Visibility.valueOf(o.optString("visibility", "PRIVATE")),
                    allowRead = o.optBoolean("allowRead", true),
                    allowWrite = o.optBoolean("allowWrite", false),
                    allowDelete = o.optBoolean("allowDelete", false),
                    downloadPolicy = DownloadPolicy.valueOf(o.optString("downloadPolicy", "STREAM_ONLY")),
                    keyPolicy = KeyPolicy.valueOf(o.optString("keyPolicy", "MASTER_KEY")),
                    requiredKeyId = o.optString("requiredKeyId").takeIf { it.isNotBlank() }
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRules(items: List<AccessRuleEntity>) {
        val arr = JSONArray()
        items.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("shareId", r.shareId)
                    put("relativePath", r.relativePath)
                    put("visibility", r.visibility.name)
                    put("allowRead", r.allowRead)
                    put("allowWrite", r.allowWrite)
                    put("allowDelete", r.allowDelete)
                    put("downloadPolicy", r.downloadPolicy.name)
                    put("keyPolicy", r.keyPolicy.name)
                    put("requiredKeyId", r.requiredKeyId ?: "")
                }
            )
        }
        prefs.edit().putString("rules_json", arr.toString()).apply()
    }

    private fun loadKeys(): List<ApiKeyEntity> {
        val raw = prefs.getString("keys_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ApiKeyEntity(
                    id = o.getString("id"),
                    label = o.getString("label"),
                    keyHash = o.getString("keyHash"),
                    saltHex = o.getString("saltHex"),
                    scopeShareId = o.optString("scopeShareId").takeIf { it.isNotBlank() },
                    expiresAtEpochMs = if (o.has("expiresAtEpochMs") && !o.isNull("expiresAtEpochMs")) o.getLong("expiresAtEpochMs") else null,
                    maxUses = if (o.has("maxUses") && !o.isNull("maxUses")) o.getInt("maxUses") else null,
                    usesCount = o.optInt("usesCount", 0),
                    isActive = o.optBoolean("isActive", true),
                    createdAtEpochMs = o.optLong("createdAtEpochMs", 0L)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveKeys(items: List<ApiKeyEntity>) {
        val arr = JSONArray()
        items.forEach { k ->
            arr.put(
                JSONObject().apply {
                    put("id", k.id)
                    put("label", k.label)
                    put("keyHash", k.keyHash)
                    put("saltHex", k.saltHex)
                    put("scopeShareId", k.scopeShareId ?: "")
                    put("expiresAtEpochMs", k.expiresAtEpochMs ?: JSONObject.NULL)
                    put("maxUses", k.maxUses ?: JSONObject.NULL)
                    put("usesCount", k.usesCount)
                    put("isActive", k.isActive)
                    put("createdAtEpochMs", k.createdAtEpochMs)
                }
            )
        }
        prefs.edit().putString("keys_json", arr.toString()).apply()
    }

    private fun loadLogs(): List<AuditLogEntity> {
        val raw = prefs.getString("logs_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AuditLogEntity(
                    id = o.optLong("id", i.toLong() + 1L),
                    timestampEpochMs = o.optLong("timestampEpochMs", 0L),
                    shareId = o.optString("shareId").takeIf { it.isNotBlank() },
                    clientIp = o.optString("clientIp", ""),
                    method = o.optString("method", "GET"),
                    path = o.optString("path", "/"),
                    statusCode = o.optInt("statusCode", 200),
                    bytesSent = o.optLong("bytesSent", 0L),
                    outcome = o.optString("outcome", "ALLOW")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLogs(items: List<AuditLogEntity>) {
        val arr = JSONArray()
        items.forEach { l ->
            arr.put(
                JSONObject().apply {
                    put("id", l.id)
                    put("timestampEpochMs", l.timestampEpochMs)
                    put("shareId", l.shareId ?: "")
                    put("clientIp", l.clientIp)
                    put("method", l.method)
                    put("path", l.path)
                    put("statusCode", l.statusCode)
                    put("bytesSent", l.bytesSent)
                    put("outcome", l.outcome)
                }
            )
        }
        prefs.edit().putString("logs_json", arr.toString()).apply()
    }

    companion object {
        @Volatile
        private var INSTANCE: LocalStreamStore? = null

        fun getInstance(context: Context): LocalStreamStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: LocalStreamStore(context).also { INSTANCE = it }
            }

        /**
         * Creates a store backed by a dedicated test preference namespace, never the
         * user's production share database. Clears the dedicated test namespace
         * before each test so fixtures cannot survive or leak between test cases.
         */
        internal fun createIsolatedForTesting(context: Context): LocalStreamStore {
            val testContext = context.applicationContext
            val preferencesName = "local_stream_instrumentation_test_v1"
            testContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            return LocalStreamStore(testContext, preferencesName)
        }
    }
}
