package com.example.ui.screens.server

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.blueserver.BlueServerCoordinator
import com.example.blueserver.BlueServerJsBridge
import com.example.blueserver.BlueServerPreviewWebViewClient
import com.example.blueserver.ClusterNodeInfo
import com.example.blueserver.ProjectSandboxManager
import com.example.blueserver.ProjectSqliteManager
import com.example.blueserver.ScriptExecutionResult
import com.example.blueserver.TerminalCommandOutput
import com.example.blueserver.VirtualHttpRequest
import com.example.blueserver.VirtualHttpResponse
import com.example.bluetooth.ActivePeerUi
import com.example.data.local.AutomationBotEntity
import com.example.data.local.BotTriggerType
import com.example.data.local.ServerProjectEntity
import com.example.data.local.VirtualServerEntity
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun TerminalSubTabView(
  projects: List<ServerProjectEntity>,
  activeProject: ServerProjectEntity?,
  currentSubDir: String,
  history: List<TerminalCommandOutput>,
  onSelectProject: (String) -> Unit,
  onRunCommand: (String) -> Unit,
  onClearTerminal: () -> Unit,
  onOpenAiTab: (() -> Unit)? = null,
) {
  var commandInput by remember { mutableStateOf("") }
  val quickCmds =
    listOf(
      "help",
      "sysinfo",
      "battery",
      "app status",
      "ls",
      "ps",
      "tables",
      "peers",
      "cluster",
      "ai ¿Qué puedo hacer aquí?",
      "clear",
    )

  Column(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      projects.forEach { p ->
        FilterChip(
          selected = p.projectId == activeProject?.projectId,
          onClick = { onSelectProject(p.projectId) },
          label = { Text(p.name, maxLines = 1) },
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (onOpenAiTab != null) {
        Surface(
          onClick = onOpenAiTab,
          shape = RoundedCornerShape(10.dp),
          color = ElectricBlueContainer,
          border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.6f)),
        ) {
          Text(
            text = "BlueAI",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
          )
        }
      }
      quickCmds.forEach { qc ->
        Surface(
          onClick = {
            if (qc == "clear") onClearTerminal() else onRunCommand(qc)
          },
          shape = RoundedCornerShape(10.dp),
          color = MidnightSurfaceHigh,
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Text(
            text = qc,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            color = CyanAccent,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
          )
        }
      }
    }

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color(0xFF050811),
      border = BorderStroke(1.dp, MidnightOutline),
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("terminal_output_surface"),
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        reverseLayout = false,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (history.isEmpty()) {
          item {
            Text(
              text =
                "BlueServer Terminal listo en ~/${activeProject?.slug ?: "proyecto"}.\nPrueba 'help', 'ls', 'python main.py', 'sqlite \"SELECT 1;\"' o 'remote <nodo> ls'.",
              fontFamily = FontFamily.Monospace,
              fontSize = 12.sp,
              color = TextMuted,
            )
          }
        } else {
          items(history) { item ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "$ ${item.command}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = CyanAccent,
              )
              if (item.stdout.isNotBlank()) {
                Text(
                  text = item.stdout,
                  fontFamily = FontFamily.Monospace,
                  fontSize = 12.sp,
                  color = Color.White,
                )
              }
              if (item.stderr.isNotBlank()) {
                Text(
                  text = item.stderr,
                  fontFamily = FontFamily.Monospace,
                  fontSize = 12.sp,
                  color = StatusDisconnected,
                )
              }
            }
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val promptPrefix = "~/${activeProject?.slug ?: "srv"}${if (currentSubDir.isBlank()) "" else "/$currentSubDir"} $"
      OutlinedTextField(
        value = commandInput,
        onValueChange = { commandInput = it },
        singleLine = true,
        placeholder = { Text("$promptPrefix comando", fontFamily = FontFamily.Monospace) },
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions =
          KeyboardActions(
            onSend = {
              val cmd = commandInput.trim()
              if (cmd.isNotEmpty()) {
                onRunCommand(cmd)
                commandInput = ""
              }
            }
          ),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MidnightSurface,
            unfocusedContainerColor = MidnightSurface,
            focusedBorderColor = ElectricBlue,
            unfocusedBorderColor = MidnightOutline,
          ),
        modifier = Modifier.weight(1f).testTag("terminal_command_input"),
      )
      Button(
        onClick = {
          val cmd = commandInput.trim()
          if (cmd.isNotEmpty()) {
            onRunCommand(cmd)
            commandInput = ""
          }
        },
        modifier = Modifier.height(52.dp).testTag("terminal_run_button"),
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) {
        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Ejecutar comando")
      }
    }
  }
}

@Composable
fun RunnerAndBotsSubTabView(
  projects: List<ServerProjectEntity>,
  activeProject: ServerProjectEntity?,
  bots: List<AutomationBotEntity>,
  lastResult: ScriptExecutionResult?,
  sandboxManager: ProjectSandboxManager,
  sqliteManager: ProjectSqliteManager,
  onSelectProject: (String) -> Unit,
  onRunFile: (project: ServerProjectEntity, fileName: String, content: String?) -> Unit,
  onCreateNewFile: (project: ServerProjectEntity, fileName: String, content: String) -> Unit,
  onCreateBot: (projectId: String, name: String, trigger: BotTriggerType, filter: String, script: String, intervalSec: Int) -> Unit,
  onToggleBot: (AutomationBotEntity) -> Unit,
  onRunBotNow: (AutomationBotEntity) -> Unit,
  onDeleteBot: (String) -> Unit,
) {
  val files =
    remember(activeProject?.projectId, activeProject?.updatedAt) {
      activeProject?.let { sandboxManager.listAllRelativeFiles(sandboxManager.getProjectDir(it)) }
        ?: emptyList()
    }
  var selectedFile by remember(activeProject?.projectId) {
    mutableStateOf(activeProject?.entryFile ?: files.firstOrNull().orEmpty())
  }
  var editorText by remember(activeProject?.projectId, selectedFile, activeProject?.updatedAt) {
    mutableStateOf(
      if (activeProject != null && selectedFile.isNotBlank()) {
        runCatching {
          sandboxManager.readTextFile(sandboxManager.getProjectDir(activeProject), selectedFile)
        }.getOrDefault("")
      } else ""
    )
  }
  var showNewFileDialog by remember { mutableStateOf(false) }
  var showNewBotDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        projects.forEach { p ->
          FilterChip(
            selected = p.projectId == activeProject?.projectId,
            onClick = { onSelectProject(p.projectId) },
            label = { Text(p.name) },
          )
        }
      }
    }

    if (activeProject != null) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          files.forEach { f ->
            FilterChip(
              selected = f == selectedFile,
              onClick = { selectedFile = f },
              label = { Text(f, fontFamily = FontFamily.Monospace) },
            )
          }
          OutlinedButton(
            onClick = { showNewFileDialog = true },
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyanAccent)
            Spacer(Modifier.width(4.dp))
            Text("Archivo", color = CyanAccent)
          }
        }
      }

      item {
        OutlinedTextField(
          value = editorText,
          onValueChange = { editorText = it },
          label = { Text("Código ($selectedFile)") },
          textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color.White),
          minLines = 7,
          maxLines = 14,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = Color(0xFF050811),
              unfocusedContainerColor = Color(0xFF050811),
              focusedBorderColor = ElectricBlue,
              unfocusedBorderColor = MidnightOutline,
            ),
          modifier = Modifier.fillMaxWidth().testTag("runner_code_editor"),
        )
        Spacer(Modifier.height(8.dp))
        Button(
          onClick = {
            if (selectedFile.isNotBlank()) {
              onRunFile(activeProject, selectedFile, editorText)
            }
          },
          modifier = Modifier.fillMaxWidth().testTag("runner_execute_button"),
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("Guardar y ejecutar ($selectedFile)")
        }
      }

      if (lastResult != null) {
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MidnightSurface,
            border =
              BorderStroke(
                1.dp,
                if (lastResult.success) StatusConnected.copy(alpha = 0.5f) else StatusDisconnected,
              ),
            modifier = Modifier.fillMaxWidth().testTag("runner_output_card"),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                text =
                  if (lastResult.success) "Ejecución OK (${lastResult.durationMs}ms)"
                  else "Error (${lastResult.durationMs}ms)",
                style = MaterialTheme.typography.labelMedium,
                color = if (lastResult.success) StatusConnected else StatusDisconnected,
              )
              if (lastResult.stdout.isNotBlank()) {
                Text(
                  text = lastResult.stdout,
                  fontFamily = FontFamily.Monospace,
                  style = MaterialTheme.typography.bodySmall,
                  color = Color.White,
                )
              }
              if (lastResult.returnValue.isNotBlank()) {
                Text(
                  text = "Retorno: ${lastResult.returnValue}",
                  fontFamily = FontFamily.Monospace,
                  style = MaterialTheme.typography.bodySmall,
                  color = CyanAccent,
                )
              }
              if (lastResult.stderr.isNotBlank()) {
                Text(
                  text = lastResult.stderr,
                  fontFamily = FontFamily.Monospace,
                  style = MaterialTheme.typography.bodySmall,
                  color = StatusDisconnected,
                )
              }
            }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "BOTS AUTOMATIZADOS (${bots.size})",
          style = MaterialTheme.typography.labelLarge,
          color = ElectricBlueBright,
        )
        if (activeProject != null) {
          OutlinedButton(
            onClick = { showNewBotDialog = true },
            modifier = Modifier.testTag("new_bot_button"),
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.45f)),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyanAccent)
            Spacer(Modifier.width(4.dp))
            Text("Nuevo Bot", color = CyanAccent)
          }
        }
      }
    }

    items(bots, key = { it.botId }) { bot ->
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(bot.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
              Text(
                text = "${bot.triggerType} • ${bot.scriptFile} • ${bot.runCount} ejecuciones",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            }
            Switch(checked = bot.enabled, onCheckedChange = { onToggleBot(bot) })
          }
          if (bot.lastOutput.isNotBlank()) {
            Text(
              text = bot.lastOutput,
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
              color = CyanAccent,
              maxLines = 2,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { onRunBotNow(bot) },
              modifier = Modifier.weight(1f),
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            ) {
              Text("Probar ahora")
            }
            IconButton(onClick = { onDeleteBot(bot.botId) }) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar bot", tint = TextMuted)
            }
          }
        }
      }
    }
  }

  if (showNewFileDialog && activeProject != null) {
    var fileName by remember { mutableStateOf("script.py") }
    AlertDialog(
      onDismissRequest = { showNewFileDialog = false },
      containerColor = MidnightSurface,
      title = { Text("Crear archivo en ${activeProject.name}", color = Color.White) },
      text = {
        OutlinedTextField(
          value = fileName,
          onValueChange = { fileName = it },
          label = { Text("Nombre (ej. api.py, app.js, query.sql)") },
          singleLine = true,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            val clean = fileName.trim()
            if (clean.isNotBlank()) {
              val template = "# Nuevo archivo $clean\n"
              onCreateNewFile(activeProject, clean, template)
              selectedFile = clean
              editorText = template
            }
            showNewFileDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) { Text("Crear") }
      },
      dismissButton = { TextButton(onClick = { showNewFileDialog = false }) { Text("Cancelar") } },
    )
  }

  if (showNewBotDialog && activeProject != null) {
    var botName by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf(BotTriggerType.ON_BLUECHAT_MESSAGE) }
    var filter by remember { mutableStateOf("hola") }
    var scriptFile by remember { mutableStateOf(files.firstOrNull { it.endsWith(".py") || it.endsWith(".js") } ?: "bot.py") }

    AlertDialog(
      onDismissRequest = { showNewBotDialog = false },
      containerColor = MidnightSurface,
      title = { Text("Nuevo Bot Automatizado", color = Color.White) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = botName,
            onValueChange = { botName = it },
            label = { Text("Nombre del bot") },
            singleLine = true,
          )
          BotTriggerType.entries.forEach { t ->
            FilterChip(
              selected = trigger == t,
              onClick = { trigger = t },
              label = { Text(t.label) },
            )
          }
          OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            label = { Text("Filtro / palabra clave (opcional)") },
            singleLine = true,
          )
          OutlinedTextField(
            value = scriptFile,
            onValueChange = { scriptFile = it },
            label = { Text("Archivo (.py o .js)") },
            singleLine = true,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onCreateBot(
              activeProject.projectId,
              botName.ifBlank { "Bot ${trigger.label}" },
              trigger,
              filter,
              scriptFile,
              60,
            )
            showNewBotDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) { Text("Crear") }
      },
      dismissButton = { TextButton(onClick = { showNewBotDialog = false }) { Text("Cancelar") } },
    )
  }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun PreviewSubTabView(
  servers: List<VirtualServerEntity>,
  activeProject: ServerProjectEntity?,
  activePeers: List<ActivePeerUi>,
  clusterNodes: List<ClusterNodeInfo>,
  initialPort: Int,
  initialRemoteNode: String?,
  serverCoordinator: BlueServerCoordinator,
  onCallVirtualApi: suspend (remoteNodeId: String?, port: Int, method: String, path: String, body: String) -> VirtualHttpResponse,
) {
  val scope = rememberCoroutineScope()
  var selectedPort by remember(initialPort) { mutableIntStateOf(initialPort) }
  var selectedRemoteNodeId by remember(initialRemoteNode) { mutableStateOf(initialRemoteNode) }
  var previewMode by remember { mutableStateOf("WEB") } // WEB | API | SQLITE
  var reloadNonce by remember { mutableIntStateOf(0) }
  val consoleLogs = remember { mutableStateListOf<String>() }

  var apiMethod by remember { mutableStateOf("GET") }
  var apiPath by remember { mutableStateOf("/api/status") }
  var apiBody by remember { mutableStateOf("") }
  var apiResponseText by remember { mutableStateOf("Pulsa Consultar para probar la ruta local o Bluetooth.") }

  var sqlQuery by remember { mutableStateOf("SELECT name FROM sqlite_master WHERE type='table';") }
  var sqlOutput by remember { mutableStateOf("") }

  Column(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // Source selector: Local server ports + Remote connected cluster ports
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      servers.forEach { srv ->
        val selected = selectedRemoteNodeId == null && selectedPort == srv.virtualPort
        FilterChip(
          selected = selected,
          onClick = {
            selectedRemoteNodeId = null
            selectedPort = srv.virtualPort
            reloadNonce++
          },
          label = { Text("Local :${srv.virtualPort}") },
        )
      }
      clusterNodes
        .filter { !it.isLocal }
        .forEach { node ->
          val ports = if (node.activePorts.isEmpty()) listOf(8080) else node.activePorts
          ports.forEach { port ->
            val selected = selectedRemoteNodeId == node.nodeId && selectedPort == port
            FilterChip(
              selected = selected,
              onClick = {
                selectedRemoteNodeId = node.nodeId
                selectedPort = port
                reloadNonce++
              },
              label = { Text("${node.displayName} :$port") },
            )
          }
        }
    }

    // Mode selector: WEB / API / SQLITE
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      listOf("WEB" to "Web", "API" to "API JSON", "SQLITE" to "SQLite").forEach { (key, label) ->
        FilterChip(
          selected = previewMode == key,
          onClick = { previewMode = key },
          label = { Text(label) },
        )
      }
      Spacer(Modifier.weight(1f))
      IconButton(onClick = { reloadNonce++ }) {
        Icon(Icons.Rounded.Refresh, contentDescription = "Recargar vista", tint = CyanAccent)
      }
    }

    when (previewMode) {
      "WEB" -> {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MidnightBackground,
          border = BorderStroke(1.dp, MidnightOutline),
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("preview_webview_container"),
        ) {
          val projDir =
            activeProject?.let { serverCoordinator.sandboxManager.getProjectDir(it) }
              ?: serverCoordinator.sandboxManager.rootDir
          val latestProjDir by rememberUpdatedState(projDir)
          val latestPort by rememberUpdatedState(selectedPort)
          val renderKey = "${selectedRemoteNodeId.orEmpty()}|$selectedPort|$reloadNonce"
          AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
              WebView(ctx).apply {
                layoutParams =
                  ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                  )
                setBackgroundColor(android.graphics.Color.parseColor("#080D18"))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                addJavascriptInterface(
                  BlueServerJsBridge(
                    projectDirProvider = { latestProjDir },
                    sandboxManager = serverCoordinator.sandboxManager,
                    sqliteManager = serverCoordinator.sqliteManager,
                    localNodeId = "local",
                    onLog = { consoleLogs.add(it) },
                    onApiCall = { m, p, b ->
                      kotlinx.coroutines.runBlocking {
                        serverCoordinator.httpRouter.handleRequest(
                          VirtualHttpRequest(m, latestPort, p, b)
                        ).bodyText
                      }
                    },
                  ),
                  "BlueServer",
                )
                webChromeClient =
                  object : WebChromeClient() {
                    override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                      if (cm != null) consoleLogs.add("[JS] ${cm.message()}")
                      return true
                    }
                  }
                webViewClient =
                  BlueServerPreviewWebViewClient(
                    port = selectedPort,
                    remoteNodeId = selectedRemoteNodeId,
                    localRouter = serverCoordinator.httpRouter,
                    remoteFetcher = { nid, port, path ->
                      serverCoordinator.fetchRemoteHttp(nid, port, "GET", path)
                    },
                  )
                tag = renderKey
                loadUrl("https://blueserver.local/?r=$reloadNonce")
              }
            },
            update = { webView ->
              if (webView.tag != renderKey) {
                webView.webViewClient =
                  BlueServerPreviewWebViewClient(
                    port = selectedPort,
                    remoteNodeId = selectedRemoteNodeId,
                    localRouter = serverCoordinator.httpRouter,
                    remoteFetcher = { nid, port, path ->
                      serverCoordinator.fetchRemoteHttp(nid, port, "GET", path)
                    },
                  )
                webView.tag = renderKey
                webView.loadUrl("https://blueserver.local/?r=$reloadNonce")
              }
            },
          )
        }
        if (consoleLogs.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF050811),
            border = BorderStroke(1.dp, MidnightOutline),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = consoleLogs.takeLast(3).joinToString("\n"),
              fontFamily = FontFamily.Monospace,
              fontSize = 11.sp,
              color = CyanAccent,
              modifier = Modifier.padding(8.dp),
            )
          }
        }
      }

      "API" -> {
        Column(
          modifier = Modifier.weight(1f).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("GET", "POST").forEach { m ->
              FilterChip(
                selected = apiMethod == m,
                onClick = { apiMethod = m },
                label = { Text(m) },
              )
            }
          }
          OutlinedTextField(
            value = apiPath,
            onValueChange = { apiPath = it },
            label = { Text("Ruta (ej. /api/status o /api/sqlite)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          if (apiMethod == "POST") {
            OutlinedTextField(
              value = apiBody,
              onValueChange = { apiBody = it },
              label = { Text("Cuerpo JSON (ej. {\"sql\":\"SELECT 1\"})") },
              minLines = 2,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          Button(
            onClick = {
              scope.launch {
                val res =
                  onCallVirtualApi(selectedRemoteNodeId, selectedPort, apiMethod, apiPath, apiBody)
                apiResponseText = "HTTP ${res.statusCode} (${res.contentType})\n${res.bodyText}"
              }
            },
            modifier = Modifier.fillMaxWidth().testTag("preview_api_send_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          ) {
            Text(
              if (selectedRemoteNodeId == null) "Consultar local :$selectedPort"
              else "Consultar por Bluetooth :$selectedPort"
            )
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF050811),
            border = BorderStroke(1.dp, MidnightOutline),
            modifier = Modifier.weight(1f).fillMaxWidth(),
          ) {
            Text(
              text = apiResponseText,
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
              color = Color.White,
              modifier = Modifier.padding(12.dp),
            )
          }
        }
      }

      else -> {
        LaunchedEffect(activeProject?.projectId, reloadNonce) {
          if (activeProject != null) {
            val dir = serverCoordinator.sandboxManager.getProjectDir(activeProject)
            val res = serverCoordinator.sqliteManager.executeSql(dir, sqlQuery)
            sqlOutput = if (res.success) res.toPrettyText() else (res.error ?: "Error SQL")
          }
        }
        Column(
          modifier = Modifier.weight(1f).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = sqlQuery,
            onValueChange = { sqlQuery = it },
            label = { Text("Consulta SQLite en ${activeProject?.name ?: "proyecto"}") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
          )
          Button(
            onClick = {
              if (activeProject != null) {
                val dir = serverCoordinator.sandboxManager.getProjectDir(activeProject)
                val res = serverCoordinator.sqliteManager.executeSql(dir, sqlQuery)
                sqlOutput = if (res.success) res.toPrettyText() else (res.error ?: "Error SQL")
              }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          ) {
            Text("Ejecutar SQL")
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF050811),
            border = BorderStroke(1.dp, MidnightOutline),
            modifier = Modifier.weight(1f).fillMaxWidth(),
          ) {
            Text(
              text = sqlOutput.ifBlank { "Sin resultados aún." },
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
              color = CyanAccent,
              modifier = Modifier.padding(12.dp),
            )
          }
        }
      }
    }
  }
}
