package com.arcane.localstream.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalStreamDao {

    // Shares
    @Query("SELECT * FROM shares ORDER BY createdAtEpochMs DESC")
    fun observeShares(): Flow<List<ShareEntity>>

    @Query("SELECT * FROM shares WHERE id = :shareId LIMIT 1")
    suspend fun getShare(shareId: String): ShareEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShare(share: ShareEntity)

    @Query("DELETE FROM shares WHERE id = :shareId")
    suspend fun deleteShare(shareId: String)

    // Access rules
    @Query("SELECT * FROM access_rules WHERE shareId = :shareId")
    suspend fun getRulesForShare(shareId: String): List<AccessRuleEntity>

    @Query("SELECT * FROM access_rules WHERE shareId = :shareId")
    fun observeRulesForShare(shareId: String): Flow<List<AccessRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: AccessRuleEntity)

    @Query("DELETE FROM access_rules WHERE id = :ruleId")
    suspend fun deleteRule(ruleId: String)

    // API keys
    @Query("SELECT * FROM api_keys WHERE isActive = 1 ORDER BY createdAtEpochMs DESC")
    fun observeActiveKeys(): Flow<List<ApiKeyEntity>>

    @Query("SELECT * FROM api_keys WHERE isActive = 1")
    suspend fun getActiveKeys(): List<ApiKeyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKey(key: ApiKeyEntity)

    @Update
    suspend fun updateKey(key: ApiKeyEntity)

    @Query("UPDATE api_keys SET isActive = 0 WHERE id = :keyId")
    suspend fun revokeKey(keyId: String)

    // Audit logs
    @Query("SELECT * FROM audit_logs ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 200): Flow<List<AuditLogEntity>>

    @Insert
    suspend fun insertLog(log: AuditLogEntity)

    @Query("DELETE FROM audit_logs WHERE timestampEpochMs < :cutoffEpochMs")
    suspend fun pruneLogsOlderThan(cutoffEpochMs: Long)
}
