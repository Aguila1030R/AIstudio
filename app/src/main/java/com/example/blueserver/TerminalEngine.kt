package com.example.blueserver

import com.example.bluetooth.ActivePeerUi
import com.example.data.local.AutomationBotEntity
import com.example.data.local.BlueServerDao
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerLogLevel
import com.example.data.local.ServerProjectEntity
import com.example.data.local.VirtualServerStatus
import java.io.File

data class TerminalCommandOutput(
  val command: String,
  val stdout: String,
  val stderr: String = "",
  val exitCode: Int = 0,
  val clearScreen: Boolean = false,
)

class TerminalEngine(
  private val dao: BlueServerDao,
  private val sandboxManager: ProjectSandboxManager,
  private val sqliteManager: ProjectSqliteManager,
  private val pythonInterpreter: MiniPythonInterpreter,
  private val jsRunner: JsWebRunner,
  private val httpRouter: VirtualHttpRouter,
  private val botEngine: BotAutomationEngine,
  private val deviceAndAppController: DeviceAndAppController,
  private val localNodeId: String,
  private val getActivePeers: () -> List<ActivePeerUi>,
  private val getClusterSummary: () -> String,
  private val onElectLeader: suspend () -> String,
  private val onTransferLeader: suspend (String) -> String,
  private val onStartServerByPortOrId: suspend (String) -> String,
  private val onStopServerByPortOrId: suspend (String) -> String,
  private val onRemoteHttp: suspend (nodeIdOrPrefix: String, port: Int, path: String) -> VirtualHttpResponse,
  private val onRemoteCommand: suspend (nodeIdOrPrefix: String, command: String) -> TerminalCommandOutput,
  private val onSyncClusterProjects: suspend () -> String,
) {

  @Volatile private var aiBridgeHandler: (suspend (String) -> String)? = null

  fun attachAiBridge(handler: suspend (String) -> String) {
    aiBridgeHandler = handler
  }

  suspend fun executeCommand(
    rawCommand: String,
    activeProject: ServerProjectEntity?,
    currentSubDir: String,
    onUpdateSubDir: (String) -> Unit,
  ): TerminalCommandOutput {
    val trimmed = rawCommand.trim()
    if (trimmed.isEmpty()) return TerminalCommandOutput(rawCommand, "")

    val hasShellOperators =
      trimmed.contains('|') ||
        trimmed.contains('>') ||
        trimmed.contains('<') ||
        trimmed.contains("&&") ||
        trimmed.contains("||") ||
        trimmed.contains(';') ||
        trimmed.contains("$(") ||
        trimmed.contains('`')

    val args = tokenizeArgs(trimmed)
    val cmd = args.firstOrNull()?.lowercase() ?: return TerminalCommandOutput(rawCommand, "")
    val rest = args.drop(1)

    val out =
      if (hasShellOperators && cmd != "sqlite" && cmd != "sql" && cmd != "python" && cmd != "py" && cmd != "js" && cmd != "node" && cmd != "ai" && cmd != "ia" && cmd != "remote") {
        runRealShell(trimmed, activeProject, currentSubDir)
      } else {
        when (cmd) {
          "help", "?" -> ok(trimmed, helpText())
          "clear" -> TerminalCommandOutput(trimmed, "", clearScreen = true)
          "pwd" -> {
            val slug = activeProject?.slug ?: "sin-proyecto"
            val sub = currentSubDir.trim('/').let { if (it.isEmpty()) "" else "/$it" }
            val realDir =
              activeProject?.let {
                runCatching {
                  sandboxManager.resolveSafe(sandboxManager.getProjectDir(it), currentSubDir).absolutePath
                }.getOrNull()
              }
            ok(trimmed, if (realDir != null) "~/$slug$sub ($realDir)" else "~/$slug$sub")
          }
          "cd" -> handleCd(trimmed, activeProject, currentSubDir, rest.firstOrNull(), onUpdateSubDir)
          "sh", "bash" -> runRealShell(trimmed, activeProject, currentSubDir)
          "zip" -> handleZip(trimmed, activeProject, rest.firstOrNull())
          "unzip" -> handleUnzip(trimmed, activeProject, rest.firstOrNull())
          "python", "py" -> handlePython(trimmed, activeProject, currentSubDir, rest)
          "js", "node" -> handleJs(trimmed, activeProject, currentSubDir, rest)
          "sqlite", "sql" -> handleSqlite(trimmed, activeProject, rest)
          "tables" -> handleTables(trimmed, activeProject)
          "servers" -> handleServers(trimmed)
          "ps" -> {
            if (rest.isNotEmpty()) runRealShell(trimmed, activeProject, currentSubDir)
            else handleServers(trimmed)
          }
          "start" -> {
            val key = rest.firstOrNull() ?: return err(trimmed, "Uso: start <puerto|id>")
            ok(trimmed, onStartServerByPortOrId(key))
          }
          "stop" -> {
            val key = rest.firstOrNull() ?: return err(trimmed, "Uso: stop <puerto|id>")
            ok(trimmed, onStopServerByPortOrId(key))
          }
          "curl" -> handleCurl(trimmed, rest.firstOrNull())
          "bots" -> handleBots(trimmed)
          "run-bot" -> handleRunBot(trimmed, rest.firstOrNull())
          "peers" -> handlePeers(trimmed)
          "cluster" -> ok(trimmed, getClusterSummary())
          "elect" -> ok(trimmed, onElectLeader())
          "transfer-leader" -> {
            val target = rest.firstOrNull() ?: return err(trimmed, "Uso: transfer-leader <nodeId>")
            ok(trimmed, onTransferLeader(target))
          }
          "sync-projects" -> ok(trimmed, onSyncClusterProjects())
          "remote" -> {
            val target = rest.firstOrNull()
            val remoteCmd = rest.drop(1).joinToString(" ")
            if (target.isNullOrBlank() || remoteCmd.isBlank()) {
              err(trimmed, "Uso: remote <nodeId_o_prefijo> <comando>")
            } else {
              onRemoteCommand(target, remoteCmd)
            }
          }
          "write" -> handleWrite(trimmed, activeProject, currentSubDir, rest)
          "deps" ->
            ok(
              trimmed,
              "Entornos reales disponibles en este dispositivo:\n• Shell Android (/system/bin/sh): comandos POSIX, tuberías (|), redirecciones (>, >>) y scripts .sh dentro del sandbox\n• Python integrado (subconjunto Python 3): math, json, sqlite3, fs, bluenet\n• JavaScript real (motor WebView ES6): BlueServer(sqlite, api, readFile, writeFile, sendMessage)\n• SQLite real: android.database.sqlite por proyecto\n• ZIP real + transferencia Bluetooth\n• IA Local + control de dispositivo/app",
            )
          "ai", "ia" -> {
            val prompt = rest.joinToString(" ").trim()
            if (prompt.isBlank()) {
              err(trimmed, "Uso: ai <pregunta o instrucción> (ej. ai estado de la app)")
            } else {
              val handler = aiBridgeHandler
              if (handler == null) err(trimmed, "BlueAI no está inicializado todavía.")
              else ok(trimmed, handler(prompt))
            }
          }
          else -> {
            val handled = deviceAndAppController.handleDeviceOrAppCommand(cmd, rest)
            if (handled != null) {
              if (handled.first == 0) ok(trimmed, handled.second)
              else err(trimmed, handled.second)
            } else if (cmd.startsWith("./") && cmd.endsWith(".sh")) {
              runRealShell("sh $trimmed", activeProject, currentSubDir)
            } else if (cmd == "ls" && rest.isEmpty()) {
              handleLs(trimmed, activeProject, currentSubDir, null)
            } else {
              runRealShell(trimmed, activeProject, currentSubDir)
            }
          }
        }
      }

    dao.insertLog(
      ServerLogEntity(
        source = "Terminal",
        level = if (out.exitCode == 0) ServerLogLevel.INFO.name else ServerLogLevel.ERROR.name,
        message = "$ $trimmed -> ${if (out.exitCode == 0) "OK" else out.stderr.take(180)}",
      )
    )
    dao.trimOldLogs()
    return out
  }

  private fun requireProjectDir(project: ServerProjectEntity?): File {
    if (project == null) throw IllegalStateException("Selecciona o crea un proyecto primero.")
    return sandboxManager.getProjectDir(project)
  }

  private fun resolveRel(subDir: String, target: String?): String {
    val t = target?.trim().orEmpty()
    if (t.isEmpty() || t == ".") return subDir
    if (t.startsWith("/")) return t.trimStart('/')
    val parts = (subDir.split('/') + t.split('/')).filter { it.isNotBlank() && it != "." }
    val stack = ArrayDeque<String>()
    for (p in parts) {
      if (p == "..") {
        if (stack.isNotEmpty()) stack.removeLast()
      } else {
        stack.addLast(p)
      }
    }
    return stack.joinToString("/")
  }

  private suspend fun runRealShell(
    command: String,
    project: ServerProjectEntity?,
    subDir: String,
  ): TerminalCommandOutput {
    val projDir =
      project?.let { sandboxManager.getProjectDir(it) } ?: sandboxManager.rootDir
    val workDir =
      runCatching { sandboxManager.resolveSafe(projDir, subDir) }.getOrDefault(projDir)
    val res = AndroidShellRunner.runCommand(command, projDir, workDir)
    return TerminalCommandOutput(
      command = command,
      stdout = res.stdout,
      stderr = res.stderr,
      exitCode = if (res.success) 0 else 1,
    )
  }

  private fun handleLs(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val targetSub = resolveRel(subDir, arg)
      val items = sandboxManager.listFiles(dir, targetSub)
      if (items.isEmpty()) "(directorio vacío)"
      else
        items.joinToString("\n") {
          val kind = if (it.isDirectory) "[DIR]" else "${it.sizeBytes}B"
          "${kind.padEnd(8)} ${it.name}"
        }
    }

  private fun handleCd(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
    onUpdateSubDir: (String) -> Unit,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val next = resolveRel(subDir, arg ?: "")
      val resolved = sandboxManager.resolveSafe(dir, next)
      if (!resolved.exists() || !resolved.isDirectory) {
        throw IllegalArgumentException("Directorio no existe: $next")
      }
      onUpdateSubDir(next)
      "Directorio actual: ~/${project?.slug}/${next}".trimEnd('/')
    }

  private fun handleMkdir(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val name = arg ?: throw IllegalArgumentException("Uso: mkdir <nombre>")
      val dir = requireProjectDir(project)
      val target = sandboxManager.resolveSafe(dir, resolveRel(subDir, name))
      target.mkdirs()
      "Carpeta creada: ${resolveRel(subDir, name)}"
    }

  private fun handleTouch(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val name = arg ?: throw IllegalArgumentException("Uso: touch <archivo>")
      val dir = requireProjectDir(project)
      val rel = resolveRel(subDir, name)
      val target = sandboxManager.resolveSafe(dir, rel)
      if (!target.exists()) sandboxManager.writeTextFile(dir, rel, "")
      "Archivo listo: $rel"
    }

  private fun handleCat(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val name = arg ?: throw IllegalArgumentException("Uso: cat <archivo>")
      val dir = requireProjectDir(project)
      sandboxManager.readTextFile(dir, resolveRel(subDir, name))
    }

  private fun handleWrite(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val file = args.firstOrNull() ?: throw IllegalArgumentException("Uso: write <archivo> <contenido>")
      val rawContent = args.drop(1).joinToString(" ")
      val content = rawContent.replace("\\n", "\n").replace("\\t", "    ")
      val dir = requireProjectDir(project)
      val rel = resolveRel(subDir, file)
      sandboxManager.writeTextFile(dir, rel, content)
      "Guardado $rel (${content.length} caracteres)"
    }

  private fun handleRm(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    arg: String?,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val name = arg ?: throw IllegalArgumentException("Uso: rm <archivo_o_carpeta>")
      val dir = requireProjectDir(project)
      val rel = resolveRel(subDir, name)
      if (sandboxManager.deleteEntry(dir, rel)) "Eliminado: $rel" else "No encontrado: $rel"
    }

  private fun handleCp(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      if (args.size < 2) throw IllegalArgumentException("Uso: cp <origen> <destino>")
      val dir = requireProjectDir(project)
      val src = sandboxManager.resolveSafe(dir, resolveRel(subDir, args[0]))
      val dst = sandboxManager.resolveSafe(dir, resolveRel(subDir, args[1]))
      src.copyRecursively(dst, overwrite = true)
      "Copiado ${args[0]} -> ${args[1]}"
    }

  private fun handleMv(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      if (args.size < 2) throw IllegalArgumentException("Uso: mv <origen> <destino>")
      val dir = requireProjectDir(project)
      val src = sandboxManager.resolveSafe(dir, resolveRel(subDir, args[0]))
      val dst = sandboxManager.resolveSafe(dir, resolveRel(subDir, args[1]))
      if (!src.renameTo(dst)) throw IllegalStateException("No se pudo mover ${args[0]}")
      "Movido ${args[0]} -> ${args[1]}"
    }

  private fun handleGrep(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      if (args.size < 2) throw IllegalArgumentException("Uso: grep <texto> <archivo>")
      val dir = requireProjectDir(project)
      val content = sandboxManager.readTextFile(dir, resolveRel(subDir, args[1]))
      val matches =
        content.lines().mapIndexedNotNull { idx, line ->
          if (line.contains(args[0], ignoreCase = true)) "${idx + 1}: $line" else null
        }
      if (matches.isEmpty()) "Sin coincidencias." else matches.joinToString("\n")
    }

  private fun handleZip(cmd: String, project: ServerProjectEntity?, arg: String?): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val outName = (arg ?: "${project?.slug ?: "proyecto"}.zip").let {
        if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip"
      }
      val bytes = sandboxManager.exportProjectToZipBytes(dir)
      sandboxManager.resolveSafe(dir, outName).writeBytes(bytes)
      "Empaquetado $outName (${bytes.size} bytes)"
    }

  private fun handleUnzip(cmd: String, project: ServerProjectEntity?, arg: String?): TerminalCommandOutput =
    runSafe(cmd) {
      val name = arg ?: throw IllegalArgumentException("Uso: unzip <archivo.zip>")
      val dir = requireProjectDir(project)
      val bytes = sandboxManager.readBytesFile(dir, name)
      val imported = sandboxManager.importZipBytes(bytes, name.removeSuffix(".zip"), localNodeId, false)
      "Extraído en proyecto '${imported.name}' (${imported.sizeBytes} bytes)"
    }

  private fun handlePython(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val code =
        if (args.firstOrNull() == "-c") {
          args.drop(1).joinToString(" ")
        } else {
          val file = args.firstOrNull() ?: throw IllegalArgumentException("Uso: python <archivo.py> | python -c \"código\"")
          sandboxManager.readTextFile(dir, resolveRel(subDir, file))
        }
      val bridge = DefaultPythonHostBridge(localNodeId, dir, sandboxManager, sqliteManager)
      val res = pythonInterpreter.execute(code, bridge)
      if (!res.success) throw IllegalStateException(res.stderr)
      buildString {
        if (res.stdout.isNotBlank()) appendLine(res.stdout)
        append("(Python OK en ${res.durationMs} ms)")
      }.trimEnd()
    }

  private suspend fun handleJs(
    cmd: String,
    project: ServerProjectEntity?,
    subDir: String,
    args: List<String>,
  ): TerminalCommandOutput {
    return try {
      val dir = requireProjectDir(project)
      val code =
        if (args.firstOrNull() == "-e") {
          args.drop(1).joinToString(" ")
        } else {
          val file = args.firstOrNull() ?: return err(cmd, "Uso: js <archivo.js> | js -e \"código\"")
          sandboxManager.readTextFile(dir, resolveRel(subDir, file))
        }
      val res = jsRunner.evaluateScript(code, dir, sandboxManager, sqliteManager, localNodeId)
      if (res.success) {
        val text =
          listOf(res.stdout, res.returnValue).filter { it.isNotBlank() }.joinToString("\n")
            .ifBlank { "(JS OK en ${res.durationMs} ms)" }
        ok(cmd, text)
      } else {
        err(cmd, res.stderr)
      }
    } catch (t: Throwable) {
      err(cmd, t.message ?: "Error JS")
    }
  }

  private fun handleSqlite(
    cmd: String,
    project: ServerProjectEntity?,
    args: List<String>,
  ): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val sql = args.joinToString(" ").trim()
      if (sql.isEmpty()) throw IllegalArgumentException("Uso: sqlite SELECT * FROM tabla;")
      val res = sqliteManager.executeSql(dir, sql)
      if (!res.success) throw IllegalStateException(res.error ?: "Error SQL")
      res.toPrettyText()
    }

  private fun handleTables(cmd: String, project: ServerProjectEntity?): TerminalCommandOutput =
    runSafe(cmd) {
      val dir = requireProjectDir(project)
      val tables = sqliteManager.listTables(dir)
      if (tables.isEmpty()) "Sin tablas en data.db" else tables.joinToString("\n") { "• $it" }
    }

  private suspend fun handleServers(cmd: String): TerminalCommandOutput {
    val servers = dao.getServersSnapshot()
    if (servers.isEmpty()) return ok(cmd, "No hay servidores creados.")
    val text =
      servers.joinToString("\n") { s ->
        val st = if (s.status == VirtualServerStatus.RUNNING.name) "ACTIVO" else s.status
        ":${s.virtualPort}  [$st]  ${s.name} (${s.domainAlias})  req=${s.requestCount}"
      }
    return ok(cmd, text)
  }

  private suspend fun handleCurl(cmd: String, rawTarget: String?): TerminalCommandOutput {
    val target = rawTarget ?: return err(cmd, "Uso: curl :8080/api/status | curl <nodeId>:8080/api/status")
    return try {
      val res =
        if (target.startsWith(":")) {
          val portPart = target.removePrefix(":").substringBefore('/')
          val port = portPart.toInt()
          val path = "/" + target.substringAfter('/', "").trimStart('/')
          httpRouter.handleRequest(VirtualHttpRequest("GET", port, path))
        } else if (target.contains(":")) {
          val nodePart = target.substringBefore(':')
          val rest = target.substringAfter(':')
          val port = rest.substringBefore('/').toInt()
          val path = "/" + rest.substringAfter('/', "").trimStart('/')
          onRemoteHttp(nodePart, port, path)
        } else {
          return err(cmd, "Formato esperado: :8080/ruta o <nodo>:8080/ruta")
        }
      ok(cmd, "HTTP ${res.statusCode} (${res.contentType})\n${res.bodyText}")
    } catch (t: Throwable) {
      err(cmd, t.message ?: "Error en petición virtual")
    }
  }

  private suspend fun handleBots(cmd: String): TerminalCommandOutput {
    val allBots = dao.getAllBotsSnapshot()
    return if (allBots.isEmpty()) {
      ok(cmd, "No hay bots configurados.")
    } else {
      ok(
        cmd,
        allBots.joinToString("\n") {
          val st = if (it.enabled) "ACTIVO" else "PAUSADO"
          "• ${it.name} [$st • ${it.triggerType}] script=${it.scriptFile} ejecuciones=${it.runCount}"
        },
      )
    }
  }

  private suspend fun handleRunBot(cmd: String, query: String?): TerminalCommandOutput {
    val q = query ?: return err(cmd, "Uso: run-bot <nombre_o_id>")
    val bot =
      dao.getAllBotsSnapshot().firstOrNull {
        it.botId == q || it.name.contains(q, ignoreCase = true)
      } ?: return err(cmd, "Bot no encontrado: $q")
    val res = botEngine.executeBot(bot)
    return if (res.success) ok(cmd, res.stdout.ifBlank { "Bot ejecutado OK" })
    else err(cmd, res.stderr)
  }

  private fun handlePeers(cmd: String): TerminalCommandOutput {
    val peers = getActivePeers()
    if (peers.isEmpty()) return ok(cmd, "Sin nodos Bluetooth conectados actualmente.")
    val text =
      peers.joinToString("\n") { p ->
        val rtt = p.rttMs?.let { "${it}ms" } ?: "-"
        val enc = if (p.isEncrypted) "AES-GCM" else "Plano"
        "• ${p.name} (${p.nodeId.take(8).ifBlank { p.address }}) [$enc] RTT=$rtt"
      }
    return ok(cmd, text)
  }

  private inline fun runSafe(cmd: String, block: () -> String): TerminalCommandOutput =
    try {
      ok(cmd, block())
    } catch (t: Throwable) {
      err(cmd, t.message ?: "Error")
    }

  private fun ok(cmd: String, text: String) = TerminalCommandOutput(cmd, text, "", 0)

  private fun err(cmd: String, err: String) = TerminalCommandOutput(cmd, "", err, 1)

  private fun tokenizeArgs(line: String): List<String> {
    val out = ArrayList<String>()
    val cur = StringBuilder()
    var quote: Char? = null
    for (ch in line) {
      when {
        quote != null -> {
          if (ch == quote) quote = null else cur.append(ch)
        }
        ch == '"' || ch == '\'' -> quote = ch
        ch.isWhitespace() -> {
          if (cur.isNotEmpty()) {
            out.add(cur.toString())
            cur.clear()
          }
        }
        else -> cur.append(ch)
      }
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
  }

  private fun helpText(): String =
    """
    Comandos disponibles en BlueServer Terminal:
    • Shell real (/system/bin/sh): ls -la, cd, pwd, mkdir -p, touch, cat, rm, cp, mv, grep, find, head, tail, wc, echo > archivo, tuberías (|), sh script.sh, uname -a, date, df -h, sha256sum, base64
    • Motores: python <file.py>, js <file.js>, sh <file.sh>, sqlite "<SQL>", tables, deps
    • Escritura rápida y ZIP: write <archivo> <contenido>, zip [nombre], unzip <archivo.zip>
    • Servidores & Bots: servers, ps, start <puerto>, stop <puerto>, curl :8080/api/status, bots, run-bot <nombre>
    • Clúster Bluetooth: peers, cluster, elect, transfer-leader <nodeId>, sync-projects, remote <nodeId> <cmd>
    • Teléfono: sysinfo, battery, storage, vibrate [ms], volume [get|up|down|mute|media N], flashlight [on|off|toggle], clipboard [read|copy TXT], tts "TXT", notify "T" "M", open-settings [bt|wifi|app]
    • Control App: app status, app nav <destino>, app bt <scan|wait|connect|disconnect>, app chat <contacto> "msg", app sos "msg", app sync
    • IA Local: ai <pregunta o instrucción> | clear, help
    """.trimIndent()
}
