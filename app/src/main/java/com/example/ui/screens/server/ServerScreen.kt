package com.example.ui.screens.server

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.blueserver.AiChatMessage
import com.example.blueserver.BlueServerCoordinator
import com.example.blueserver.ClusterOverviewUi
import com.example.blueserver.LocalLlmUiState
import com.example.blueserver.ScriptExecutionResult
import com.example.blueserver.TerminalCommandOutput
import com.example.blueserver.VirtualHttpResponse
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.data.local.AutomationBotEntity
import com.example.data.local.BotTriggerType
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerProjectEntity
import com.example.data.local.ServerRuntimeType
import com.example.data.local.VirtualServerEntity
import com.example.data.local.VirtualServerStatus
import com.example.ui.BlueServerSubTab
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun ServerScreen(
  selectedSubTab: BlueServerSubTab,
  projects: List<ServerProjectEntity>,
  servers: List<VirtualServerEntity>,
  bots: List<AutomationBotEntity>,
  logs: List<ServerLogEntity>,
  clusterOverview: ClusterOverviewUi,
  activePeers: List<ActivePeerUi>,
  terminalHistory: List<TerminalCommandOutput>,
  aiMessages: List<AiChatMessage> = emptyList(),
  aiAutoExecuteTerminal: Boolean = true,
  localLlmState: LocalLlmUiState = LocalLlmUiState(),
  selectedProjectId: String?,
  currentSubDir: String,
  lastRunnerResult: ScriptExecutionResult?,
  lastClusterTaskResult: BlueChatPacket.ClusterTaskResult?,
  serverCoordinator: BlueServerCoordinator,
  onSelectSubTab: (BlueServerSubTab) -> Unit,
  onSelectProject: (String) -> Unit,
  onCreateProject: (name: String, runtime: ServerRuntimeType) -> Unit,
  onImportZipProject: () -> Unit,
  onExportProjectZip: (ServerProjectEntity) -> Unit,
  onSendProjectZipBluetooth: (ServerProjectEntity) -> Unit,
  onDeleteProject: (String) -> Unit,
  onCreateServer: (name: String, projectId: String, port: Int, alias: String, allowRemote: Boolean) -> Unit,
  onToggleServer: (VirtualServerEntity) -> Unit,
  onToggleServerRemote: (VirtualServerEntity) -> Unit,
  onDeleteServer: (String) -> Unit,
  onRunTerminalCommand: (String) -> Unit,
  onClearTerminal: () -> Unit,
  onSendAiPrompt: (String) -> Unit = {},
  onToggleAiAutoExecute: (Boolean) -> Unit = {},
  onRunAiSuggestedCommand: (String) -> Unit = {},
  onClearAiChat: () -> Unit = {},
  onSelectLlmOption: (String) -> Unit = {},
  onToggleLlmPreferGpu: (Boolean) -> Unit = {},
  onDownloadLlmModel: () -> Unit = {},
  onCancelLlmDownload: () -> Unit = {},
  onImportLlmFile: () -> Unit = {},
  onLoadLlmFile: (String) -> Unit = {},
  onUnloadLlm: () -> Unit = {},
  onDeleteLlmFile: (String) -> Unit = {},
  onRunProjectFile: (project: ServerProjectEntity, fileName: String, content: String?) -> Unit,
  onCreateNewProjectFile: (project: ServerProjectEntity, fileName: String, content: String) -> Unit,
  onCreateBot: (projectId: String, name: String, trigger: BotTriggerType, filter: String, script: String, intervalSec: Int) -> Unit,
  onToggleBot: (AutomationBotEntity) -> Unit,
  onRunBotNow: (AutomationBotEntity) -> Unit,
  onDeleteBot: (String) -> Unit,
  onElectLeader: () -> Unit,
  onTransferLeader: (String) -> Unit,
  onSyncProjectsToCluster: () -> Unit,
  onDispatchClusterTask: (runtime: String, code: String, slug: String) -> Unit,
  onCallVirtualApi: suspend (remoteNodeId: String?, port: Int, method: String, path: String, body: String) -> VirtualHttpResponse,
  onClearLogs: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeProject =
    projects.firstOrNull { it.projectId == selectedProjectId } ?: projects.firstOrNull()
  val runningCount = servers.count { it.status == VirtualServerStatus.RUNNING.name }

  var previewTargetPort by remember {
    mutableStateOf(servers.firstOrNull()?.virtualPort ?: 8080)
  }
  var previewTargetRemoteNode by remember { mutableStateOf<String?>(null) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
      // Compact Header with Cluster Role & Active Servers Pill
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "BlueServer",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text =
              if (clusterOverview.isLocalLeader) {
                "Coordinador lógico • $runningCount servidor(es) activo(s)"
              } else {
                "Líder: ${clusterOverview.leaderName} • $runningCount activo(s)"
              },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = if (runningCount > 0) StatusConnectedContainer else MidnightSurface,
          border =
            BorderStroke(
              1.dp,
              if (runningCount > 0) StatusConnected.copy(alpha = 0.45f) else MidnightOutline,
            ),
        ) {
          Text(
            text = "${clusterOverview.nodes.size} nodo(s)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (runningCount > 0) StatusConnected else TextMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
          )
        }
      }

      // 6 Sub-Tabs Selector
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        ServerSubTabChip(
          label = "Servidores",
          icon = Icons.Rounded.Dns,
          selected = selectedSubTab == BlueServerSubTab.SERVERS,
          tag = "server_tab_servers",
          onClick = { onSelectSubTab(BlueServerSubTab.SERVERS) },
        )
        ServerSubTabChip(
          label = "Terminal",
          icon = Icons.Rounded.Terminal,
          selected = selectedSubTab == BlueServerSubTab.TERMINAL,
          tag = "server_tab_terminal",
          onClick = { onSelectSubTab(BlueServerSubTab.TERMINAL) },
        )
        ServerSubTabChip(
          label = "Ejecutor",
          icon = Icons.Rounded.Code,
          selected = selectedSubTab == BlueServerSubTab.RUNNER,
          tag = "server_tab_runner",
          onClick = { onSelectSubTab(BlueServerSubTab.RUNNER) },
        )
        ServerSubTabChip(
          label = "Vista Previa",
          icon = Icons.Rounded.Preview,
          selected = selectedSubTab == BlueServerSubTab.PREVIEW,
          tag = "server_tab_preview",
          onClick = { onSelectSubTab(BlueServerSubTab.PREVIEW) },
        )
        ServerSubTabChip(
          label = "Clúster",
          icon = Icons.Rounded.Hub,
          selected = selectedSubTab == BlueServerSubTab.CLUSTER,
          tag = "server_tab_cluster",
          onClick = { onSelectSubTab(BlueServerSubTab.CLUSTER) },
        )
        ServerSubTabChip(
          label = "Asistente IA",
          icon = Icons.Rounded.AutoAwesome,
          selected = selectedSubTab == BlueServerSubTab.AI,
          tag = "server_tab_ai",
          onClick = { onSelectSubTab(BlueServerSubTab.AI) },
        )
      }

      Spacer(modifier = Modifier.height(8.dp))

      when (selectedSubTab) {
        BlueServerSubTab.SERVERS ->
          ServersSubTabView(
            projects = projects,
            servers = servers,
            logs = logs,
            onCreateProject = onCreateProject,
            onImportZipProject = onImportZipProject,
            onExportProjectZip = onExportProjectZip,
            onSendProjectZipBluetooth = onSendProjectZipBluetooth,
            onDeleteProject = onDeleteProject,
            onCreateServer = onCreateServer,
            onToggleServer = onToggleServer,
            onToggleServerRemote = onToggleServerRemote,
            onDeleteServer = onDeleteServer,
            onOpenInPreview = { srv ->
              onSelectProject(srv.projectId)
              previewTargetPort = srv.virtualPort
              previewTargetRemoteNode = null
              onSelectSubTab(BlueServerSubTab.PREVIEW)
            },
            onOpenInRunner = { projectId ->
              onSelectProject(projectId)
              onSelectSubTab(BlueServerSubTab.RUNNER)
            },
            onClearLogs = onClearLogs,
          )
        BlueServerSubTab.TERMINAL ->
          TerminalSubTabView(
            projects = projects,
            activeProject = activeProject,
            currentSubDir = currentSubDir,
            history = terminalHistory,
            onSelectProject = onSelectProject,
            onRunCommand = onRunTerminalCommand,
            onClearTerminal = onClearTerminal,
            onOpenAiTab = { onSelectSubTab(BlueServerSubTab.AI) },
          )
        BlueServerSubTab.RUNNER ->
          RunnerAndBotsSubTabView(
            projects = projects,
            activeProject = activeProject,
            bots = bots,
            lastResult = lastRunnerResult,
            sandboxManager = serverCoordinator.sandboxManager,
            sqliteManager = serverCoordinator.sqliteManager,
            onSelectProject = onSelectProject,
            onRunFile = onRunProjectFile,
            onCreateNewFile = onCreateNewProjectFile,
            onCreateBot = onCreateBot,
            onToggleBot = onToggleBot,
            onRunBotNow = onRunBotNow,
            onDeleteBot = onDeleteBot,
            onOpenPreviewForProject = { proj ->
              onSelectProject(proj.projectId)
              val srv = servers.firstOrNull { it.projectId == proj.projectId }
              if (srv != null) previewTargetPort = srv.virtualPort
              previewTargetRemoteNode = null
              onSelectSubTab(BlueServerSubTab.PREVIEW)
            },
          )
        BlueServerSubTab.PREVIEW ->
          PreviewSubTabView(
            projects = projects,
            servers = servers,
            activeProject = activeProject,
            activePeers = activePeers,
            clusterNodes = clusterOverview.nodes,
            initialPort = previewTargetPort,
            initialRemoteNode = previewTargetRemoteNode,
            serverCoordinator = serverCoordinator,
            onSelectProject = onSelectProject,
            onCallVirtualApi = onCallVirtualApi,
          )
        BlueServerSubTab.CLUSTER ->
          ClusterSubTabView(
            overview = clusterOverview,
            projects = projects,
            lastTaskResult = lastClusterTaskResult,
            onElectLeader = onElectLeader,
            onTransferLeader = onTransferLeader,
            onSyncProjects = onSyncProjectsToCluster,
            onDispatchTask = onDispatchClusterTask,
            onOpenRemotePreview = { nodeId, port ->
              previewTargetRemoteNode = nodeId
              previewTargetPort = port
              onSelectSubTab(BlueServerSubTab.PREVIEW)
            },
          )
        BlueServerSubTab.AI ->
          AiAssistantSubTabView(
            messages = aiMessages,
            autoExecuteTerminal = aiAutoExecuteTerminal,
            llmState = localLlmState,
            onToggleAutoExecute = onToggleAiAutoExecute,
            onSendPrompt = onSendAiPrompt,
            onRunSuggestedCommand = onRunAiSuggestedCommand,
            onClearChat = onClearAiChat,
            onSelectLlmOption = onSelectLlmOption,
            onToggleLlmPreferGpu = onToggleLlmPreferGpu,
            onDownloadLlmModel = onDownloadLlmModel,
            onCancelLlmDownload = onCancelLlmDownload,
            onImportLlmFile = onImportLlmFile,
            onLoadLlmFile = onLoadLlmFile,
            onUnloadLlm = onUnloadLlm,
            onDeleteLlmFile = onDeleteLlmFile,
          )
      }
    }
  }
}

@Composable
private fun ServerSubTabChip(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  tag: String,
  onClick: () -> Unit,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    modifier = Modifier.testTag(tag),
    label = { Text(label, maxLines = 1) },
    leadingIcon = {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
      )
    },
    colors =
      FilterChipDefaults.filterChipColors(
        containerColor = MidnightSurface,
        labelColor = TextSecondary,
        iconColor = TextSecondary,
        selectedContainerColor = ElectricBlueContainer,
        selectedLabelColor = Color.White,
        selectedLeadingIconColor = CyanAccent,
      ),
    border =
      FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MidnightOutline,
        selectedBorderColor = ElectricBlueBright,
      ),
  )
}
