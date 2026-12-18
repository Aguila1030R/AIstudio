package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BlueServerDao {

  @Query("SELECT * FROM server_projects ORDER BY updatedAt DESC")
  fun observeProjects(): Flow<List<ServerProjectEntity>>

  @Query("SELECT * FROM server_projects ORDER BY updatedAt DESC")
  suspend fun getProjectsSnapshot(): List<ServerProjectEntity>

  @Query("SELECT * FROM server_projects WHERE projectId = :projectId LIMIT 1")
  suspend fun getProjectById(projectId: String): ServerProjectEntity?

  @Query("SELECT * FROM server_projects WHERE slug = :slug LIMIT 1")
  suspend fun getProjectBySlug(slug: String): ServerProjectEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertProject(project: ServerProjectEntity)

  @Query("DELETE FROM server_projects WHERE projectId = :projectId")
  suspend fun deleteProjectById(projectId: String)

  @Query("SELECT * FROM virtual_servers ORDER BY virtualPort ASC")
  fun observeServers(): Flow<List<VirtualServerEntity>>

  @Query("SELECT * FROM virtual_servers ORDER BY virtualPort ASC")
  suspend fun getServersSnapshot(): List<VirtualServerEntity>

  @Query("SELECT * FROM virtual_servers WHERE serverId = :serverId LIMIT 1")
  suspend fun getServerById(serverId: String): VirtualServerEntity?

  @Query("SELECT * FROM virtual_servers WHERE virtualPort = :port LIMIT 1")
  suspend fun getServerByPort(port: Int): VirtualServerEntity?

  @Query("SELECT * FROM virtual_servers WHERE LOWER(domainAlias) = LOWER(:alias) LIMIT 1")
  suspend fun getServerByAlias(alias: String): VirtualServerEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertServer(server: VirtualServerEntity)

  @Query("UPDATE virtual_servers SET status = :status, lastError = :lastError, startedAt = :startedAt WHERE serverId = :serverId")
  suspend fun updateServerStatus(
    serverId: String,
    status: String,
    lastError: String?,
    startedAt: Long,
  )

  @Query("UPDATE virtual_servers SET requestCount = requestCount + 1 WHERE serverId = :serverId")
  suspend fun incrementServerRequestCount(serverId: String)

  @Query("DELETE FROM virtual_servers WHERE serverId = :serverId")
  suspend fun deleteServerById(serverId: String)

  @Query("SELECT * FROM automation_bots ORDER BY name ASC")
  fun observeBots(): Flow<List<AutomationBotEntity>>

  @Query("SELECT * FROM automation_bots ORDER BY name ASC")
  suspend fun getAllBotsSnapshot(): List<AutomationBotEntity>

  @Query("SELECT * FROM automation_bots WHERE enabled = 1")
  suspend fun getEnabledBotsSnapshot(): List<AutomationBotEntity>

  @Query("SELECT * FROM automation_bots WHERE botId = :botId LIMIT 1")
  suspend fun getBotById(botId: String): AutomationBotEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBot(bot: AutomationBotEntity)

  @Query("DELETE FROM automation_bots WHERE botId = :botId")
  suspend fun deleteBotById(botId: String)

  @Query("SELECT * FROM server_logs ORDER BY id DESC LIMIT 200")
  fun observeLogs(): Flow<List<ServerLogEntity>>

  @Insert
  suspend fun insertLog(log: ServerLogEntity)

  @Query("DELETE FROM server_logs WHERE id NOT IN (SELECT id FROM server_logs ORDER BY id DESC LIMIT 300)")
  suspend fun trimOldLogs()

  @Query("DELETE FROM server_logs")
  suspend fun clearLogs()
}
