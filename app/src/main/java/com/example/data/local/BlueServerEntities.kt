package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ServerRuntimeType(val label: String) {
  WEB("Web HTML/JS"),
  JS_API("API JS"),
  PYTHON("Python"),
  SQLITE("SQLite"),
  BOT("Bot Auto"),
}

enum class VirtualServerStatus(val label: String) {
  STOPPED("Detenido"),
  RUNNING("Activo"),
  ERROR("Error"),
}

enum class BotTriggerType(val label: String) {
  MANUAL("Manual"),
  ON_BLUECHAT_MESSAGE("Al recibir mensaje"),
  ON_API_REQUEST("Al recibir API"),
  ON_INTERVAL("Intervalo"),
}

enum class ServerLogLevel {
  INFO,
  WARN,
  ERROR,
  SUCCESS,
}

@Entity(
  tableName = "server_projects",
  indices = [Index(value = ["slug"], unique = true)],
)
data class ServerProjectEntity(
  @PrimaryKey val projectId: String,
  val name: String,
  val slug: String,
  val runtimeType: String = ServerRuntimeType.WEB.name,
  val entryFile: String = "index.html",
  val sandboxDir: String,
  val sizeBytes: Long = 0L,
  val version: Int = 1,
  val authorNodeId: String = "",
  val isReplicated: Boolean = false,
  val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "virtual_servers",
  indices = [Index(value = ["virtualPort"], unique = true), Index(value = ["projectId"])],
)
data class VirtualServerEntity(
  @PrimaryKey val serverId: String,
  val projectId: String,
  val name: String,
  val virtualPort: Int,
  val domainAlias: String,
  val status: String = VirtualServerStatus.STOPPED.name,
  val allowRemoteBluetooth: Boolean = true,
  val autoStart: Boolean = false,
  val requestCount: Long = 0L,
  val lastError: String? = null,
  val startedAt: Long = 0L,
)

@Entity(
  tableName = "automation_bots",
  indices = [Index(value = ["projectId"])],
)
data class AutomationBotEntity(
  @PrimaryKey val botId: String,
  val projectId: String,
  val name: String,
  val triggerType: String = BotTriggerType.ON_BLUECHAT_MESSAGE.name,
  val triggerFilter: String = "",
  val intervalSec: Int = 60,
  val scriptFile: String = "bot.py",
  val enabled: Boolean = true,
  val runCount: Long = 0L,
  val lastRunAt: Long = 0L,
  val lastOutput: String = "",
)

@Entity(
  tableName = "server_logs",
  indices = [Index(value = ["timestamp"])],
)
data class ServerLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val timestamp: Long = System.currentTimeMillis(),
  val source: String,
  val level: String = ServerLogLevel.INFO.name,
  val message: String,
)
