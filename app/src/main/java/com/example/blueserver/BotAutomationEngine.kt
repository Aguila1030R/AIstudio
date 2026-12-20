package com.example.blueserver

import com.example.data.local.AutomationBotEntity
import com.example.data.local.BlueServerDao
import com.example.data.local.BotTriggerType
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerLogLevel
import com.example.data.local.VirtualServerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BotAutomationEngine(
  private val dao: BlueServerDao,
  private val sandboxManager: ProjectSandboxManager,
  private val sqliteManager: ProjectSqliteManager,
  private val pythonInterpreter: MiniPythonInterpreter,
  private val jsRunner: JsWebRunner,
  private val localNodeId: String,
  private val onSendBlueChatReply: (peerAddressOrEmpty: String, text: String) -> Boolean,
) {
  private var intervalJob: Job? = null

  fun startScheduler(scope: CoroutineScope) {
    if (intervalJob?.isActive == true) return
    intervalJob =
      scope.launch {
        while (isActive) {
          delay(15_000L)
          runDueIntervalBots()
        }
      }
  }

  fun stopScheduler() {
    intervalJob?.cancel()
    intervalJob = null
  }

  suspend fun onIncomingBlueChatMessage(peerAddress: String, senderName: String, text: String) {
    val bots = dao.getEnabledBotsSnapshot()
    bots
      .filter { it.triggerType == BotTriggerType.ON_BLUECHAT_MESSAGE.name }
      .filter { bot ->
        val filter = bot.triggerFilter.trim()
        filter.isEmpty() || text.contains(filter, ignoreCase = true)
      }
      .forEach { bot ->
        executeBot(
          bot = bot,
          replyPeerAddress = peerAddress,
          triggerSender = senderName,
          triggerText = text,
          triggerPath = "",
        )
      }
  }

  suspend fun onApiRequest(projectId: String, method: String, path: String, body: String) {
    val bots = dao.getEnabledBotsSnapshot()
    bots
      .filter {
        it.projectId == projectId && it.triggerType == BotTriggerType.ON_API_REQUEST.name
      }
      .filter { bot ->
        val filter = bot.triggerFilter.trim()
        filter.isEmpty() || path.contains(filter, ignoreCase = true)
      }
      .forEach { bot ->
        executeBot(
          bot = bot,
          replyPeerAddress = "",
          triggerSender = method,
          triggerText = body,
          triggerPath = path,
        )
      }
  }

  private suspend fun runDueIntervalBots() {
    val now = System.currentTimeMillis()
    val servers = dao.getServersSnapshot()
    val runningProjectIds =
      servers.filter { it.status == VirtualServerStatus.RUNNING.name }.map { it.projectId }.toSet()
    val bots = dao.getEnabledBotsSnapshot()
    bots
      .filter { it.triggerType == BotTriggerType.ON_INTERVAL.name && it.projectId in runningProjectIds }
      .forEach { bot ->
        val intervalMs = bot.intervalSec.coerceAtLeast(15) * 1000L
        if (now - bot.lastRunAt >= intervalMs) {
          executeBot(
            bot = bot,
            replyPeerAddress = "",
            triggerSender = "scheduler",
            triggerText = "tick",
            triggerPath = "",
          )
        }
      }
  }

  suspend fun executeBot(
    bot: AutomationBotEntity,
    replyPeerAddress: String = "",
    triggerSender: String = "manual",
    triggerText: String = "",
    triggerPath: String = "",
  ): ScriptExecutionResult {
    val project =
      dao.getProjectById(bot.projectId)
        ?: return ScriptExecutionResult(false, "", "Proyecto del bot no encontrado")
    val projectDir = sandboxManager.getProjectDir(project)
    val code =
      runCatching { sandboxManager.readTextFile(projectDir, bot.scriptFile) }
        .getOrElse {
          return ScriptExecutionResult(false, "", "No se pudo leer ${bot.scriptFile}: ${it.message}")
        }

    val replyAction: (String) -> Unit = { replyText ->
      if (replyText.isNotBlank()) {
        onSendBlueChatReply(replyPeerAddress, replyText)
      }
    }

    val result =
      when {
        bot.scriptFile.endsWith(".sh", ignoreCase = true) ->
          AndroidShellRunner.runCommand("sh ${bot.scriptFile}", projectDir)
        bot.scriptFile.endsWith(".js", ignoreCase = true) -> {
          val seed =
            "var trigger = { sender: ${org.json.JSONObject.quote(triggerSender)}, text: ${org.json.JSONObject.quote(triggerText)}, path: ${org.json.JSONObject.quote(triggerPath)} };"
          jsRunner.evaluateScript(
            code = "$seed\n$code",
            projectDir = projectDir,
            sandboxManager = sandboxManager,
            sqliteManager = sqliteManager,
            localNodeId = localNodeId,
            onSendBlueChat = { peer, msg -> onSendBlueChatReply(peer.ifBlank { replyPeerAddress }, msg) },
          )
        }
        else -> {
          val bridge =
            DefaultPythonHostBridge(
              localNodeId = localNodeId,
              projectDir = projectDir,
              sandboxManager = sandboxManager,
              sqliteManager = sqliteManager,
              onReply = replyAction,
              onSendToPeer = onSendBlueChatReply,
            )
          pythonInterpreter.execute(
            source = code,
            bridge = bridge,
            globalsSeed =
              mapOf(
                "trigger_sender" to triggerSender,
                "trigger_text" to triggerText,
                "trigger_path" to triggerPath,
              ),
          )
        }
      }

    val summary =
      if (result.success) {
        result.stdout.ifBlank { result.returnValue }.ifBlank { "Ejecutado sin salida" }
      } else {
        "ERROR: ${result.stderr}"
      }

    dao.upsertBot(
      bot.copy(
        runCount = bot.runCount + 1,
        lastRunAt = System.currentTimeMillis(),
        lastOutput = summary.take(400),
      )
    )
    dao.insertLog(
      ServerLogEntity(
        source = "Bot:${bot.name}",
        level = if (result.success) ServerLogLevel.SUCCESS.name else ServerLogLevel.ERROR.name,
        message = summary.take(400),
      )
    )
    return result
  }
}
