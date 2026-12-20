package com.example.blueserver

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.data.local.AutomationBotEntity
import com.example.data.local.BlueServerDao
import com.example.data.local.BotTriggerType
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerLogLevel
import com.example.data.local.ServerProjectEntity
import com.example.data.local.ServerRuntimeType
import com.example.data.local.VirtualServerEntity
import com.example.data.local.VirtualServerStatus
import com.example.data.repository.ChatRepository
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class BlueServerCoordinator(
  context: Context,
  private val dao: BlueServerDao,
  private val repository: ChatRepository,
  private val localNodeId: String,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val starterMutex = Mutex()

  val sandboxManager = ProjectSandboxManager(context)
  val sqliteManager = ProjectSqliteManager()
  val pythonInterpreter = MiniPythonInterpreter()
  val jsRunner = JsWebRunner(context)
  val clusterCoordinator = ClusterCoordinator(context, localNodeId)
  val deviceController = DeviceAndAppController(context)
  val localAiEngine = LocalOfflineAiEngine()
  val liteRtAgent = LiteRtLocalLlmAgent(context)

  @Volatile private var cachedRunningPorts: List<Int> = emptyList()

  private var sendPacketToNodeOrAddr: (suspend (targetNodeOrAddr: String, packet: BlueChatPacket) -> Boolean) =
    { _, _ -> false }
  private var broadcastPacketToPeers: (suspend (packet: BlueChatPacket) -> Int) = { 0 }
  private var getPeersSnapshot: (() -> List<ActivePeerUi>) = { emptyList() }
  private var sendBlueChatReply: ((peerAddressOrEmpty: String, text: String) -> Boolean) =
    { _, _ -> false }

  private val pendingHttp = ConcurrentHashMap<String, CompletableDeferred<VirtualHttpResponse>>()
  private val pendingCmd = ConcurrentHashMap<String, CompletableDeferred<TerminalCommandOutput>>()
  private val pendingTasks =
    ConcurrentHashMap<String, CompletableDeferred<BlueChatPacket.ClusterTaskResult>>()

  val botEngine =
    BotAutomationEngine(
      dao = dao,
      sandboxManager = sandboxManager,
      sqliteManager = sqliteManager,
      pythonInterpreter = pythonInterpreter,
      jsRunner = jsRunner,
      localNodeId = localNodeId,
      onSendBlueChatReply = { peer, text -> sendBlueChatReply(peer, text) },
    )

  val httpRouter =
    VirtualHttpRouter(
      dao = dao,
      sandboxManager = sandboxManager,
      sqliteManager = sqliteManager,
      pythonInterpreter = pythonInterpreter,
      jsRunner = jsRunner,
      localNodeId = localNodeId,
      onBotApiTrigger = { projectId, method, path, body ->
        botEngine.onApiRequest(projectId, method, path, body)
      },
    )

  val terminalEngine =
    TerminalEngine(
      dao = dao,
      sandboxManager = sandboxManager,
      sqliteManager = sqliteManager,
      pythonInterpreter = pythonInterpreter,
      jsRunner = jsRunner,
      httpRouter = httpRouter,
      botEngine = botEngine,
      deviceAndAppController = deviceController,
      localNodeId = localNodeId,
      getActivePeers = { getPeersSnapshot() },
      getClusterSummary = { clusterCoordinator.formatSummaryText() },
      onElectLeader = {
        val st = clusterCoordinator.forceElection()
        broadcastLocalHeartbeat()
        "Elección completada (#${st.leaderTerm}): Líder = ${st.leaderName}"
      },
      onTransferLeader = { target -> transferLeadershipTo(target) },
      onStartServerByPortOrId = { key -> startServerByKey(key) },
      onStopServerByPortOrId = { key -> stopServerByKey(key) },
      onRemoteHttp = { nodePrefix, port, path -> fetchRemoteHttp(nodePrefix, port, "GET", path) },
      onRemoteCommand = { nodePrefix, cmd -> executeRemoteTerminalCommand(nodePrefix, cmd) },
      onSyncClusterProjects = { syncAllProjectsToPeers() },
    )

  val projects: Flow<List<ServerProjectEntity>> = dao.observeProjects()
  val servers: Flow<List<VirtualServerEntity>> = dao.observeServers()
  val bots: Flow<List<AutomationBotEntity>> = dao.observeBots()
  val logs: Flow<List<ServerLogEntity>> = dao.observeLogs()
  val clusterOverview: StateFlow<ClusterOverviewUi> = clusterCoordinator.overview

  private val starterJob: Job =
    scope.launch {
      try {
        ensureStarterProjects()
      } catch (ce: CancellationException) {
        throw ce
      } catch (_: IllegalStateException) {
        // Ignore database-already-closed during teardown in unit tests
      }
    }

  init {
    botEngine.startScheduler(scope)
  }

  suspend fun awaitStarterInit() {
    starterJob.join()
  }

  fun shutdownLocalAi() {
    liteRtAgent.shutdown()
  }

  fun shutdown() {
    scope.cancel()
    liteRtAgent.shutdown()
  }

  fun attachTransport(
    sendToTarget: suspend (String, BlueChatPacket) -> Boolean,
    broadcast: suspend (BlueChatPacket) -> Int,
    peersProvider: () -> List<ActivePeerUi>,
    chatReplySender: (String, String) -> Boolean,
  ) {
    sendPacketToNodeOrAddr = sendToTarget
    broadcastPacketToPeers = broadcast
    getPeersSnapshot = peersProvider
    sendBlueChatReply = chatReplySender
  }

  suspend fun ensureStarterProjects() =
    starterMutex.withLock {
      if (dao.getProjectsSnapshot().isNotEmpty()) {
        refreshLocalClusterPorts()
        return@withLock
      }
    val webProject =
      sandboxManager.createProjectWithTemplate(
        name = "Portal Local",
        runtimeType = ServerRuntimeType.WEB,
        authorNodeId = localNodeId,
      )
    dao.upsertProject(webProject)

    val botProject =
      sandboxManager.createProjectWithTemplate(
        name = "Bot Asistente",
        runtimeType = ServerRuntimeType.BOT,
        authorNodeId = localNodeId,
      )
    dao.upsertProject(botProject)

    dao.upsertServer(
      VirtualServerEntity(
        serverId = "srv_8080",
        projectId = webProject.projectId,
        name = "Portal :8080",
        virtualPort = 8080,
        domainAlias = "portal.local",
        status = VirtualServerStatus.RUNNING.name,
        allowRemoteBluetooth = true,
        autoStart = true,
        startedAt = System.currentTimeMillis(),
      )
    )
    dao.upsertBot(
      AutomationBotEntity(
        botId = "bot_starter",
        projectId = botProject.projectId,
        name = "Respuesta Automática",
        triggerType = BotTriggerType.ON_BLUECHAT_MESSAGE.name,
        triggerFilter = "ayuda",
        intervalSec = 60,
        scriptFile = "bot.py",
        enabled = false,
      )
    )
    dao.insertLog(
      ServerLogEntity(
        source = "BlueServer",
        level = ServerLogLevel.INFO.name,
        message = "Entorno BlueServer inicializado con servidor :8080 listo.",
      )
    )
    refreshLocalClusterPorts()
    }

  suspend fun createProject(name: String, runtime: ServerRuntimeType): ServerProjectEntity {
    val project = sandboxManager.createProjectWithTemplate(name, runtime, localNodeId)
    dao.upsertProject(project)
    dao.insertLog(
      ServerLogEntity(
        source = "Proyectos",
        level = ServerLogLevel.SUCCESS.name,
        message = "Proyecto '${project.name}' (${runtime.label}) creado.",
      )
    )
    return project
  }

  suspend fun importZipProject(uri: Uri, customName: String?): ServerProjectEntity {
    val project = sandboxManager.importZipFromUri(uri, customName, localNodeId)
    dao.upsertProject(project)
    dao.insertLog(
      ServerLogEntity(
        source = "ZIP",
        level = ServerLogLevel.SUCCESS.name,
        message = "ZIP importado: '${project.name}' (${project.entryFile}).",
      )
    )
    return project
  }

  suspend fun deleteProject(projectId: String) {
    val project = dao.getProjectById(projectId) ?: return
    dao.getServersSnapshot().filter { it.projectId == projectId }.forEach {
      dao.deleteServerById(it.serverId)
    }
    File(project.sandboxDir).deleteRecursively()
    dao.deleteProjectById(projectId)
    refreshLocalClusterPorts()
  }

  suspend fun createServer(
    name: String,
    projectId: String,
    port: Int,
    alias: String,
    allowRemote: Boolean,
  ): Result<VirtualServerEntity> {
    if (port !in 1024..65535) {
      return Result.failure(IllegalArgumentException("El puerto virtual debe estar entre 1024 y 65535."))
    }
    if (dao.getServerByPort(port) != null) {
      return Result.failure(IllegalArgumentException("El puerto :$port ya está asignado a otro servidor."))
    }
    val server =
      VirtualServerEntity(
        serverId = "srv_${UUID.randomUUID().toString().take(8)}",
        projectId = projectId,
        name = name.trim().ifBlank { "Servidor :$port" },
        virtualPort = port,
        domainAlias = alias.trim().lowercase().ifBlank { "srv-$port.local" },
        status = VirtualServerStatus.RUNNING.name,
        allowRemoteBluetooth = allowRemote,
        autoStart = false,
        startedAt = System.currentTimeMillis(),
      )
    dao.upsertServer(server)
    refreshLocalClusterPorts()
    broadcastLocalHeartbeat()
    return Result.success(server)
  }

  suspend fun toggleServerRunning(server: VirtualServerEntity) {
    val nextRunning = server.status != VirtualServerStatus.RUNNING.name
    dao.updateServerStatus(
      serverId = server.serverId,
      status = if (nextRunning) VirtualServerStatus.RUNNING.name else VirtualServerStatus.STOPPED.name,
      lastError = null,
      startedAt = if (nextRunning) System.currentTimeMillis() else server.startedAt,
    )
    dao.insertLog(
      ServerLogEntity(
        source = "Srv:${server.virtualPort}",
        level = ServerLogLevel.INFO.name,
        message = if (nextRunning) "Servidor iniciado en :${server.virtualPort}" else "Servidor detenido",
      )
    )
    refreshLocalClusterPorts()
    broadcastLocalHeartbeat()
  }

  suspend fun toggleServerRemoteAccess(server: VirtualServerEntity) {
    dao.upsertServer(server.copy(allowRemoteBluetooth = !server.allowRemoteBluetooth))
  }

  suspend fun deleteServer(serverId: String) {
    dao.deleteServerById(serverId)
    refreshLocalClusterPorts()
    broadcastLocalHeartbeat()
  }

  suspend fun startServerByKey(key: String): String {
    val port = key.removePrefix(":").toIntOrNull()
    val srv =
      (if (port != null) dao.getServerByPort(port) else dao.getServerById(key))
        ?: return "Servidor no encontrado: $key"
    dao.updateServerStatus(srv.serverId, VirtualServerStatus.RUNNING.name, null, System.currentTimeMillis())
    refreshLocalClusterPorts()
    broadcastLocalHeartbeat()
    return "Servidor '${srv.name}' iniciado en :${srv.virtualPort}"
  }

  suspend fun stopServerByKey(key: String): String {
    val port = key.removePrefix(":").toIntOrNull()
    val srv =
      (if (port != null) dao.getServerByPort(port) else dao.getServerById(key))
        ?: return "Servidor no encontrado: $key"
    dao.updateServerStatus(srv.serverId, VirtualServerStatus.STOPPED.name, null, srv.startedAt)
    refreshLocalClusterPorts()
    broadcastLocalHeartbeat()
    return "Servidor '${srv.name}' (:${srv.virtualPort}) detenido"
  }

  suspend fun runProjectFile(
    project: ServerProjectEntity,
    fileName: String,
    customCodeOverride: String? = null,
  ): ScriptExecutionResult {
    val dir = sandboxManager.getProjectDir(project)
    val content = customCodeOverride ?: sandboxManager.readTextFile(dir, fileName)
    if (customCodeOverride != null) {
      sandboxManager.writeTextFile(dir, fileName, customCodeOverride)
      dao.upsertProject(
        project.copy(sizeBytes = sandboxManager.computeDirSize(dir), updatedAt = System.currentTimeMillis())
      )
    }

    val result =
      when {
        fileName.endsWith(".py", ignoreCase = true) -> {
          val bridge =
            DefaultPythonHostBridge(
              localNodeId = localNodeId,
              projectDir = dir,
              sandboxManager = sandboxManager,
              sqliteManager = sqliteManager,
              onReply = { txt -> sendBlueChatReply("", txt) },
              onSendToPeer = { peer, txt -> sendBlueChatReply(peer, txt) },
            )
          pythonInterpreter.execute(content, bridge)
        }
        fileName.endsWith(".js", ignoreCase = true) ->
          jsRunner.evaluateScript(content, dir, sandboxManager, sqliteManager, localNodeId)
        fileName.endsWith(".sh", ignoreCase = true) ->
          AndroidShellRunner.runCommand(content, dir)
        fileName.endsWith(".sql", ignoreCase = true) -> {
          val t0 = System.currentTimeMillis()
          val sqlRes = sqliteManager.executeSql(dir, content)
          ScriptExecutionResult(
            success = sqlRes.success,
            stdout = if (sqlRes.success) sqlRes.toPrettyText() else "",
            stderr = sqlRes.error.orEmpty(),
            durationMs = System.currentTimeMillis() - t0,
          )
        }
        else ->
          ScriptExecutionResult(
            success = true,
            stdout = "Archivo '$fileName' listo (${content.length} bytes). Ábrelo en Vista Previa.",
          )
      }

    dao.insertLog(
      ServerLogEntity(
        source = "Ejecutor",
        level = if (result.success) ServerLogLevel.SUCCESS.name else ServerLogLevel.ERROR.name,
        message = "$fileName (${result.durationMs}ms): ${(if (result.success) result.stdout else result.stderr).take(180)}",
      )
    )
    dao.trimOldLogs()
    return result
  }

  suspend fun createBot(
    projectId: String,
    name: String,
    triggerType: BotTriggerType,
    filter: String,
    scriptFile: String,
    intervalSec: Int = 60,
  ): AutomationBotEntity {
    val bot =
      AutomationBotEntity(
        botId = "bot_${UUID.randomUUID().toString().take(8)}",
        projectId = projectId,
        name = name.trim().ifBlank { "Bot Bluetooth" },
        triggerType = triggerType.name,
        triggerFilter = filter.trim(),
        intervalSec = intervalSec.coerceIn(15, 3600),
        scriptFile = scriptFile.trim().ifBlank { "bot.py" },
        enabled = true,
      )
    dao.upsertBot(bot)
    return bot
  }

  suspend fun toggleBotEnabled(bot: AutomationBotEntity) {
    dao.upsertBot(bot.copy(enabled = !bot.enabled))
  }

  suspend fun deleteBot(botId: String) {
    dao.deleteBotById(botId)
  }

  suspend fun clearLogs() {
    dao.clearLogs()
  }

  suspend fun refreshLocalClusterPorts() {
    val runningPorts =
      dao.getServersSnapshot()
        .filter { it.status == VirtualServerStatus.RUNNING.name }
        .map { it.virtualPort }
    cachedRunningPorts = runningPorts
    clusterCoordinator.updateLocalState(repository.userName.value, runningPorts)
  }

  fun buildLocalHeartbeatPacket(): BlueChatPacket.ClusterHeartbeat {
    val runningPorts = cachedRunningPorts
    clusterCoordinator.updateLocalState(repository.userName.value, runningPorts)
    val peers = getPeersSnapshot()
    val avgRtt = peers.mapNotNull { it.rttMs }.takeIf { it.isNotEmpty() }?.average()?.toLong() ?: 25L
    val sample = clusterCoordinator.sampleLocalResources(avgRtt)
    val ov = clusterCoordinator.overview.value
    return BlueChatPacket.ClusterHeartbeat(
      nodeId = localNodeId,
      displayName = repository.userName.value,
      batteryPercent = sample.batteryPercent,
      isCharging = sample.isCharging,
      freeRamMb = sample.freeRamMb,
      freeStorageMb = sample.freeStorageMb,
      capabilityScore = sample.capabilityScore,
      activePorts = sample.activePorts,
      leaderNodeId = ov.leaderNodeId.ifBlank { localNodeId },
      leaderTerm = ov.leaderTerm,
      timestamp = System.currentTimeMillis(),
    )
  }

  suspend fun broadcastLocalHeartbeat() {
    broadcastPacketToPeers(buildLocalHeartbeatPacket())
  }

  suspend fun transferLeadershipTo(targetNodePrefix: String): String {
    val target =
      clusterCoordinator.overview.value.nodes.firstOrNull {
        !it.isLocal &&
          (it.nodeId.equals(targetNodePrefix, ignoreCase = true) ||
            it.nodeId.startsWith(targetNodePrefix, ignoreCase = true) ||
            it.displayName.contains(targetNodePrefix, ignoreCase = true))
      } ?: return "Nodo no encontrado en el clúster: $targetNodePrefix"

    val nextTerm = clusterCoordinator.overview.value.leaderTerm + 1L
    clusterCoordinator.applyLeaderTransfer(
      toNodeId = target.nodeId,
      newTerm = nextTerm,
      reason = "Liderazgo transferido a ${target.displayName}",
    )
    broadcastPacketToPeers(
      BlueChatPacket.LeaderTransfer(
        fromNodeId = localNodeId,
        toNodeId = target.nodeId,
        newTerm = nextTerm,
        timestamp = System.currentTimeMillis(),
      )
    )
    broadcastLocalHeartbeat()
    return "Liderazgo transferido a ${target.displayName} (término #$nextTerm)"
  }

  suspend fun syncAllProjectsToPeers(): String {
    val list = dao.getProjectsSnapshot()
    if (list.isEmpty()) return "No hay proyectos locales para replicar."
    var sent = 0
    for (p in list) {
      val zipBytes = sandboxManager.exportProjectToZipBytes(sandboxManager.getProjectDir(p))
      if (zipBytes.size <= 150 * 1024) {
        val offer =
          BlueChatPacket.ProjectSyncOffer(
            projectId = p.projectId,
            name = p.name,
            runtimeType = p.runtimeType,
            entryFile = p.entryFile,
            version = p.version,
            zipBase64 = Base64.encodeToString(zipBytes, Base64.NO_WRAP),
          )
        sent += broadcastPacketToPeers(offer)
      }
    }
    return "Sincronización enviada a $sent enlace(s) de pares conectados."
  }

  suspend fun fetchRemoteHttp(
    nodeOrPrefix: String,
    port: Int,
    method: String,
    path: String,
    body: String = "",
  ): VirtualHttpResponse {
    val reqId = "req_${UUID.randomUUID().toString().take(10)}"
    val deferred = CompletableDeferred<VirtualHttpResponse>()
    pendingHttp[reqId] = deferred
    val sent =
      sendPacketToNodeOrAddr(
        nodeOrPrefix,
        BlueChatPacket.ServiceHttpRequest(reqId, port, method, path, body),
      )
    if (!sent) {
      pendingHttp.remove(reqId)
      return VirtualHttpResponse(
        503,
        "application/json",
        """{"ok":false,"error":"Nodo '$nodeOrPrefix' no conectado por Bluetooth"}""".toByteArray(),
      )
    }
    val res = withTimeoutOrNull(8_000L) { deferred.await() }
    pendingHttp.remove(reqId)
    return res
      ?: VirtualHttpResponse(
        504,
        "application/json",
        """{"ok":false,"error":"Tiempo de espera agotado consultando :$port por Bluetooth"}""".toByteArray(),
      )
  }

  suspend fun executeRemoteTerminalCommand(
    nodeOrPrefix: String,
    command: String,
  ): TerminalCommandOutput {
    val reqId = "cmd_${UUID.randomUUID().toString().take(10)}"
    val deferred = CompletableDeferred<TerminalCommandOutput>()
    pendingCmd[reqId] = deferred
    val sent =
      sendPacketToNodeOrAddr(nodeOrPrefix, BlueChatPacket.RemoteCommandRequest(reqId, command))
    if (!sent) {
      pendingCmd.remove(reqId)
      return TerminalCommandOutput(command, "", "Nodo '$nodeOrPrefix' no conectado.", 1)
    }
    val res = withTimeoutOrNull(10_000L) { deferred.await() }
    pendingCmd.remove(reqId)
    return res ?: TerminalCommandOutput(command, "", "Tiempo de espera agotado en nodo remoto.", 1)
  }

  suspend fun dispatchClusterTask(
    runtime: String,
    codeOrSql: String,
    projectSlug: String = "",
  ): BlueChatPacket.ClusterTaskResult {
    val best = clusterCoordinator.pickBestWorkerForTask()
    if (best == null || best.isLocal) {
      val localProject =
        dao.getProjectsSnapshot().firstOrNull { it.slug == projectSlug }
          ?: dao.getProjectsSnapshot().firstOrNull()
      val dir = localProject?.let { sandboxManager.getProjectDir(it) } ?: sandboxManager.rootDir
      val t0 = System.currentTimeMillis()
      val exec =
        when (runtime.uppercase()) {
          "PYTHON" ->
            pythonInterpreter.execute(
              codeOrSql,
              DefaultPythonHostBridge(localNodeId, dir, sandboxManager, sqliteManager),
            )
          "JS" -> jsRunner.evaluateScript(codeOrSql, dir, sandboxManager, sqliteManager, localNodeId)
          "SH", "SHELL" -> AndroidShellRunner.runCommand(codeOrSql, dir)
          else -> {
            val sqlRes = sqliteManager.executeSql(dir, codeOrSql)
            ScriptExecutionResult(sqlRes.success, sqlRes.toPrettyText(), sqlRes.error.orEmpty())
          }
        }
      return BlueChatPacket.ClusterTaskResult(
        taskId = "local",
        workerNodeId = localNodeId,
        success = exec.success,
        stdout = exec.stdout.ifBlank { exec.returnValue },
        stderr = exec.stderr,
        durationMs = System.currentTimeMillis() - t0,
      )
    }

    val taskId = "tsk_${UUID.randomUUID().toString().take(10)}"
    val deferred = CompletableDeferred<BlueChatPacket.ClusterTaskResult>()
    pendingTasks[taskId] = deferred
    val sent =
      sendPacketToNodeOrAddr(
        best.nodeId,
        BlueChatPacket.ClusterTaskRequest(taskId, runtime, codeOrSql, projectSlug),
      )
    if (!sent) {
      pendingTasks.remove(taskId)
      return BlueChatPacket.ClusterTaskResult(
        taskId,
        best.nodeId,
        false,
        "",
        "No se pudo enviar tarea a ${best.displayName}",
        0L,
      )
    }
    val res = withTimeoutOrNull(12_000L) { deferred.await() }
    pendingTasks.remove(taskId)
    return res
      ?: BlueChatPacket.ClusterTaskResult(
        taskId,
        best.nodeId,
        false,
        "",
        "Tiempo agotado esperando tarea distribuida",
        0L,
      )
  }

  suspend fun handleIncomingPacket(
    fromAddress: String,
    fromName: String,
    fromNodeId: String,
    rttMs: Long?,
    packet: BlueChatPacket,
  ): Boolean {
    when (packet) {
      is BlueChatPacket.ClusterHeartbeat -> {
        clusterCoordinator.onRemoteHeartbeat(
          nodeId = packet.nodeId.ifBlank { fromNodeId },
          displayName = packet.displayName.ifBlank { fromName },
          address = fromAddress,
          batteryPercent = packet.batteryPercent,
          isCharging = packet.isCharging,
          freeRamMb = packet.freeRamMb,
          freeStorageMb = packet.freeStorageMb,
          capabilityScore = packet.capabilityScore,
          activePorts = packet.activePorts,
          remoteLeaderNodeId = packet.leaderNodeId,
          remoteLeaderTerm = packet.leaderTerm,
          rttMs = rttMs ?: 35L,
        )
        return true
      }
      is BlueChatPacket.LeaderTransfer -> {
        clusterCoordinator.applyLeaderTransfer(
          toNodeId = packet.toNodeId,
          newTerm = packet.newTerm,
          reason = "Liderazgo transferido por ${packet.fromNodeId.take(8)}",
        )
        return true
      }
      is BlueChatPacket.ServiceHttpRequest -> {
        val response =
          if (!repository.allowRemoteClusterExecution.value) {
            VirtualHttpResponse(
              403,
              "application/json",
              """{"ok":false,"error":"El dispositivo desactivó el acceso remoto Bluetooth"}""".toByteArray(),
            )
          } else {
            httpRouter.handleRequest(
              VirtualHttpRequest(
                method = packet.method,
                port = packet.port,
                path = packet.path,
                body = packet.body,
                fromRemoteNodeId = fromNodeId.ifBlank { fromAddress },
              )
            )
          }
        val b64 = Base64.encodeToString(response.bodyBytes, Base64.NO_WRAP)
        sendPacketToNodeOrAddr(
          fromAddress,
          BlueChatPacket.ServiceHttpResponse(
            requestId = packet.requestId,
            statusCode = response.statusCode,
            contentType = response.contentType,
            bodyBase64 = b64,
          ),
        )
        return true
      }
      is BlueChatPacket.ServiceHttpResponse -> {
        val decoded =
          runCatching { Base64.decode(packet.bodyBase64, Base64.DEFAULT) }
            .getOrDefault(packet.bodyBase64.toByteArray(StandardCharsets.UTF_8))
        pendingHttp[packet.requestId]?.complete(
          VirtualHttpResponse(packet.statusCode, packet.contentType, decoded)
        )
        return true
      }
      is BlueChatPacket.RemoteCommandRequest -> {
        val out =
          if (!repository.allowRemoteClusterExecution.value) {
            TerminalCommandOutput(
              packet.command,
              "",
              "Acceso remoto a Terminal desactivado en este teléfono.",
              1,
            )
          } else {
            val active = dao.getProjectsSnapshot().firstOrNull()
            terminalEngine.executeCommand(packet.command, active, "") {}
          }
        sendPacketToNodeOrAddr(
          fromAddress,
          BlueChatPacket.RemoteCommandResponse(
            requestId = packet.requestId,
            command = out.command,
            exitCode = out.exitCode,
            stdout = out.stdout,
            stderr = out.stderr,
          ),
        )
        return true
      }
      is BlueChatPacket.RemoteCommandResponse -> {
        pendingCmd[packet.requestId]?.complete(
          TerminalCommandOutput(
            command = packet.command,
            stdout = packet.stdout,
            stderr = packet.stderr,
            exitCode = packet.exitCode,
          )
        )
        return true
      }
      is BlueChatPacket.ClusterTaskRequest -> {
        val t0 = System.currentTimeMillis()
        val resultPacket =
          if (!repository.allowRemoteClusterExecution.value) {
            BlueChatPacket.ClusterTaskResult(
              packet.taskId,
              localNodeId,
              false,
              "",
              "Ejecución remota deshabilitada en este nodo",
              0L,
            )
          } else {
            val proj =
              dao.getProjectsSnapshot().firstOrNull { it.slug == packet.projectSlug }
                ?: dao.getProjectsSnapshot().firstOrNull()
            val dir = proj?.let { sandboxManager.getProjectDir(it) } ?: sandboxManager.rootDir
            val exec =
              when (packet.runtime.uppercase()) {
                "PYTHON" ->
                  pythonInterpreter.execute(
                    packet.codeOrSql,
                    DefaultPythonHostBridge(localNodeId, dir, sandboxManager, sqliteManager),
                  )
                "JS" ->
                  jsRunner.evaluateScript(
                    packet.codeOrSql,
                    dir,
                    sandboxManager,
                    sqliteManager,
                    localNodeId,
                  )
                "SH", "SHELL" -> AndroidShellRunner.runCommand(packet.codeOrSql, dir)
                else -> {
                  val sqlRes = sqliteManager.executeSql(dir, packet.codeOrSql)
                  ScriptExecutionResult(sqlRes.success, sqlRes.toPrettyText(), sqlRes.error.orEmpty())
                }
              }
            BlueChatPacket.ClusterTaskResult(
              taskId = packet.taskId,
              workerNodeId = localNodeId,
              success = exec.success,
              stdout = exec.stdout.ifBlank { exec.returnValue },
              stderr = exec.stderr,
              durationMs = System.currentTimeMillis() - t0,
            )
          }
        sendPacketToNodeOrAddr(fromAddress, resultPacket)
        return true
      }
      is BlueChatPacket.ClusterTaskResult -> {
        pendingTasks[packet.taskId]?.complete(packet)
        return true
      }
      is BlueChatPacket.ProjectSyncOffer -> {
        val bytes = runCatching { Base64.decode(packet.zipBase64, Base64.DEFAULT) }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
          val imported =
            runCatching {
              sandboxManager.importZipBytes(bytes, packet.name, fromNodeId, isReplicated = true)
            }.getOrNull()
          if (imported != null) {
            dao.upsertProject(imported)
            dao.insertLog(
              ServerLogEntity(
                source = "Clúster",
                level = ServerLogLevel.INFO.name,
                message = "Proyecto replicado recibido de ${fromName}: ${imported.name}",
              )
            )
          }
        }
        return true
      }
      else -> return false
    }
  }
}
