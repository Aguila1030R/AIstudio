package com.example.ui.screens.server

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.blueserver.ClusterNodeRole
import com.example.blueserver.ClusterOverviewUi
import com.example.bluetooth.BlueChatPacket
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerLogLevel
import com.example.data.local.ServerProjectEntity
import com.example.data.local.ServerRuntimeType
import com.example.data.local.VirtualServerEntity
import com.example.data.local.VirtualServerStatus
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun ServersSubTabView(
  projects: List<ServerProjectEntity>,
  servers: List<VirtualServerEntity>,
  logs: List<ServerLogEntity>,
  onCreateProject: (name: String, runtime: ServerRuntimeType) -> Unit,
  onImportZipProject: () -> Unit,
  onExportProjectZip: (ServerProjectEntity) -> Unit,
  onSendProjectZipBluetooth: (ServerProjectEntity) -> Unit,
  onDeleteProject: (String) -> Unit,
  onCreateServer: (name: String, projectId: String, port: Int, alias: String, allowRemote: Boolean) -> Unit,
  onToggleServer: (VirtualServerEntity) -> Unit,
  onToggleServerRemote: (VirtualServerEntity) -> Unit,
  onDeleteServer: (String) -> Unit,
  onOpenInPreview: (VirtualServerEntity) -> Unit,
  onOpenInRunner: (String) -> Unit,
  onClearLogs: () -> Unit,
) {
  var showCreateProjectDialog by remember { mutableStateOf(false) }
  var showCreateServerDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = { showCreateServerDialog = true },
          enabled = projects.isNotEmpty(),
          modifier = Modifier.weight(1f).testTag("new_virtual_server_button"),
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Nuevo servidor")
        }
        OutlinedButton(
          onClick = { showCreateProjectDialog = true },
          modifier = Modifier.weight(1f).testTag("new_server_project_button"),
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Text("Nuevo proyecto")
        }
      }
      Spacer(Modifier.height(8.dp))
      OutlinedButton(
        onClick = onImportZipProject,
        modifier = Modifier.fillMaxWidth().testTag("import_zip_project_button"),
        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.4f)),
      ) {
        Icon(
          Icons.Rounded.FolderZip,
          contentDescription = null,
          tint = CyanAccent,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text("Importar proyecto .ZIP (Web / JS / Python / SQLite)", color = CyanAccent)
      }
    }

    item {
      Text(
        text = "SERVIDORES VIRTUALES (${servers.size})",
        style = MaterialTheme.typography.labelLarge,
        color = ElectricBlueBright,
      )
    }

    if (servers.isEmpty()) {
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurface,
          border = BorderStroke(1.dp, MidnightOutline),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Aún no hay servidores. Crea un proyecto y asígnale un puerto virtual.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(16.dp),
          )
        }
      }
    } else {
      items(servers, key = { it.serverId }) { srv ->
        val running = srv.status == VirtualServerStatus.RUNNING.name
        val proj = projects.firstOrNull { it.projectId == srv.projectId }
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurface,
          border =
            BorderStroke(
              1.dp,
              if (running) StatusConnected.copy(alpha = 0.45f) else MidnightOutline,
            ),
          modifier = Modifier.fillMaxWidth().testTag("virtual_server_card_${srv.virtualPort}"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ElectricBlueContainer,
                  ) {
                    Text(
                      text = ":${srv.virtualPort}",
                      fontFamily = FontFamily.Monospace,
                      fontWeight = FontWeight.Bold,
                      color = CyanAccent,
                      style = MaterialTheme.typography.labelMedium,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                  }
                  Text(
                    text = srv.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Text(
                  text = "${srv.domainAlias} • ${proj?.name ?: "Proyecto"} • ${srv.requestCount} req",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (running) StatusConnectedContainer else MidnightSurfaceHigh,
              ) {
                Text(
                  text = if (running) "Activo" else "Detenido",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (running) StatusConnected else TextMuted,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Acceso remoto por Bluetooth",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
              Switch(
                checked = srv.allowRemoteBluetooth,
                onCheckedChange = { onToggleServerRemote(srv) },
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { onToggleServer(srv) },
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = if (running) StatusDisconnected else StatusConnected,
                  ),
                modifier = Modifier.weight(1f).testTag("toggle_server_${srv.virtualPort}"),
              ) {
                Icon(
                  imageVector = if (running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (running) "Detener" else "Iniciar")
              }
              OutlinedButton(
                onClick = { onOpenInPreview(srv) },
                border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ver")
              }
              IconButton(onClick = { onDeleteServer(srv.serverId) }) {
                Icon(
                  Icons.Rounded.DeleteOutline,
                  contentDescription = "Eliminar servidor",
                  tint = TextMuted,
                )
              }
            }
          }
        }
      }
    }

    item {
      Text(
        text = "PROYECTOS EN SANDBOX (${projects.size})",
        style = MaterialTheme.typography.labelLarge,
        color = ElectricBlueBright,
      )
    }

    items(projects, key = { it.projectId }) { proj ->
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(proj.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
              Text(
                text = "${proj.runtimeType} • ${proj.entryFile} • ${(proj.sizeBytes / 1024L).coerceAtLeast(1L)} KB${if (proj.isReplicated) " • Replicado" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            }
            IconButton(onClick = { onDeleteProject(proj.projectId) }) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar proyecto", tint = TextMuted)
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { onOpenInRunner(proj.projectId) },
              modifier = Modifier.weight(1f),
              border = BorderStroke(1.dp, MidnightOutline),
            ) {
              Text("Abrir código", maxLines = 1)
            }
            OutlinedButton(
              onClick = { onExportProjectZip(proj) },
              modifier = Modifier.weight(1f),
              border = BorderStroke(1.dp, MidnightOutline),
            ) {
              Text("Exportar ZIP", maxLines = 1)
            }
            OutlinedButton(
              onClick = { onSendProjectZipBluetooth(proj) },
              modifier = Modifier.weight(1f),
              border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.45f)),
            ) {
              Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(15.dp), tint = CyanAccent)
              Spacer(Modifier.width(4.dp))
              Text("Enviar BT", color = CyanAccent, maxLines = 1)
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
          text = "REGISTRO DE EVENTOS (${logs.size})",
          style = MaterialTheme.typography.labelLarge,
          color = ElectricBlueBright,
        )
        if (logs.isNotEmpty()) {
          TextButton(onClick = onClearLogs) { Text("Limpiar") }
        }
      }
    }

    items(logs.take(15), key = { it.id }) { log ->
      val color =
        when (log.level) {
          ServerLogLevel.ERROR.name -> StatusDisconnected
          ServerLogLevel.SUCCESS.name -> StatusConnected
          ServerLogLevel.WARN.name -> StatusWaiting
          else -> TextSecondary
        }
      Text(
        text = "[${log.source}] ${log.message}",
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.bodySmall,
        color = color,
      )
    }
  }

  if (showCreateProjectDialog) {
    CreateProjectDialog(
      onDismiss = { showCreateProjectDialog = false },
      onConfirm = { name, runtime ->
        showCreateProjectDialog = false
        onCreateProject(name, runtime)
      },
    )
  }

  if (showCreateServerDialog && projects.isNotEmpty()) {
    CreateVirtualServerDialog(
      projects = projects,
      existingPorts = servers.map { it.virtualPort }.toSet(),
      onDismiss = { showCreateServerDialog = false },
      onConfirm = { name, pid, port, alias, allowRemote ->
        showCreateServerDialog = false
        onCreateServer(name, pid, port, alias, allowRemote)
      },
    )
  }
}

@Composable
fun ClusterSubTabView(
  overview: ClusterOverviewUi,
  projects: List<ServerProjectEntity>,
  lastTaskResult: BlueChatPacket.ClusterTaskResult?,
  onElectLeader: () -> Unit,
  onTransferLeader: (String) -> Unit,
  onSyncProjects: () -> Unit,
  onDispatchTask: (runtime: String, code: String, slug: String) -> Unit,
  onOpenRemotePreview: (nodeId: String, port: Int) -> Unit,
) {
  var showTaskDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = ElectricBlueContainer,
        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag("cluster_leader_card"),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "SERVIDOR PRINCIPAL DISTRIBUIDO",
            style = MaterialTheme.typography.labelMedium,
            color = CyanAccent,
          )
          Text(
            text =
              "Coordinador actual: ${overview.leaderName.ifBlank { "Este dispositivo" }} (#${overview.leaderTerm})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
          )
          Text(
            text =
              if (overview.lastFailoverReason.isNotBlank()) overview.lastFailoverReason
              else "Elección automática activa por batería, RAM, almacenamiento y latencia Bluetooth.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = onElectLeader,
              modifier = Modifier.weight(1f).testTag("cluster_elect_button"),
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            ) {
              Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Re-elegir líder", maxLines = 1)
            }
            OutlinedButton(
              onClick = onSyncProjects,
              modifier = Modifier.weight(1f).testTag("cluster_sync_projects_button"),
              border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
            ) {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp), tint = CyanAccent)
              Spacer(Modifier.width(4.dp))
              Text("Replicar ZIPs", color = CyanAccent, maxLines = 1)
            }
          }
          OutlinedButton(
            onClick = { showTaskDialog = true },
            modifier = Modifier.fillMaxWidth().testTag("cluster_dispatch_task_button"),
            border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.5f)),
          ) {
            Text("Ejecutar tarea distribuida en el nodo más capaz")
          }
        }
      }
    }

    if (lastTaskResult != null) {
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MidnightSurface,
          border =
            BorderStroke(
              1.dp,
              if (lastTaskResult.success) StatusConnected.copy(alpha = 0.5f) else StatusDisconnected,
            ),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text =
                "Resultado tarea distribuida (${lastTaskResult.workerNodeId.take(8)}) • ${lastTaskResult.durationMs}ms",
              style = MaterialTheme.typography.labelMedium,
              color = if (lastTaskResult.success) StatusConnected else StatusDisconnected,
            )
            Text(
              text = (lastTaskResult.stdout.ifBlank { lastTaskResult.stderr }).ifBlank { "OK" },
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
              color = Color.White,
            )
          }
        }
      }
    }

    item {
      Text(
        text = "JERARQUÍA Y RECURSOS DEL CLÚSTER (${overview.nodes.size})",
        style = MaterialTheme.typography.labelLarge,
        color = ElectricBlueBright,
      )
    }

    items(overview.nodes, key = { it.nodeId }) { node ->
      val isLeader = node.role == ClusterNodeRole.COORDINATOR
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border =
          BorderStroke(
            1.dp,
            if (isLeader) CyanAccent.copy(alpha = 0.55f) else MidnightOutline,
          ),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${node.displayName}${if (node.isLocal) " (Tú)" else ""}",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
              )
              Text(
                text =
                  "Bat ${node.batteryPercent}%${if (node.isCharging) "⚡" else ""} • RAM ${node.freeRamMb}MB • Disco ${node.freeStorageMb}MB • RTT ${node.rttMs}ms",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            }
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = if (isLeader) ElectricBlueContainer else MidnightSurfaceHigh,
            ) {
              Text(
                text = "${node.role.label} • ${node.capabilityScore}pts",
                style = MaterialTheme.typography.labelSmall,
                color = if (isLeader) CyanAccent else TextSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }

          LinearProgressIndicator(
            progress = { (node.capabilityScore / 100f).coerceIn(0.05f, 1f) },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = if (isLeader) CyanAccent else ElectricBlue,
            trackColor = MidnightBackground,
          )

          if (node.activePorts.isNotEmpty() || !node.isLocal) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              node.activePorts.forEach { port ->
                OutlinedButton(
                  onClick = {
                    if (!node.isLocal) onOpenRemotePreview(node.nodeId, port)
                  },
                  enabled = !node.isLocal,
                  border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.4f)),
                ) {
                  Text(":$port", fontFamily = FontFamily.Monospace, color = CyanAccent)
                }
              }
              Spacer(Modifier.weight(1f))
              if (!node.isLocal && !isLeader) {
                TextButton(onClick = { onTransferLeader(node.nodeId) }) {
                  Text("Hacer líder")
                }
              }
            }
          }
        }
      }
    }
  }

  if (showTaskDialog) {
    DispatchTaskDialog(
      projects = projects,
      onDismiss = { showTaskDialog = false },
      onConfirm = { runtime, code, slug ->
        showTaskDialog = false
        onDispatchTask(runtime, code, slug)
      },
    )
  }
}

@Composable
private fun CreateProjectDialog(
  onDismiss: () -> Unit,
  onConfirm: (name: String, runtime: ServerRuntimeType) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var runtime by remember { mutableStateOf(ServerRuntimeType.WEB) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurface,
    title = { Text("Nuevo proyecto", color = Color.White) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nombre del proyecto") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Motor inicial:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        ServerRuntimeType.entries.forEach { option ->
          FilterChip(
            selected = runtime == option,
            onClick = { runtime = option },
            label = { Text(option.label) },
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.ifBlank { "Proyecto ${runtime.label}" }, runtime) },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) { Text("Crear") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
  )
}

@Composable
private fun CreateVirtualServerDialog(
  projects: List<ServerProjectEntity>,
  existingPorts: Set<Int>,
  onDismiss: () -> Unit,
  onConfirm: (name: String, projectId: String, port: Int, alias: String, allowRemote: Boolean) -> Unit,
) {
  val suggestedPort = generateSequence(8081) { it + 1 }.first { it !in existingPorts }
  var name by remember { mutableStateOf("") }
  var portText by remember { mutableStateOf(suggestedPort.toString()) }
  var alias by remember { mutableStateOf("srv-$suggestedPort.local") }
  var selectedProjectId by remember { mutableStateOf(projects.first().projectId) }
  var allowRemote by remember { mutableStateOf(true) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurface,
    title = { Text("Crear servidor virtual", color = Color.White) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nombre del servidor") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = portText,
          onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
          label = { Text("Puerto virtual (1024-65535)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = alias,
          onValueChange = { alias = it },
          label = { Text("Alias local (ej. api.local)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Proyecto:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        projects.take(4).forEach { p ->
          FilterChip(
            selected = selectedProjectId == p.projectId,
            onClick = { selectedProjectId = p.projectId },
            label = { Text(p.name, maxLines = 1) },
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Permitir acceso Bluetooth", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
          Switch(checked = allowRemote, onCheckedChange = { allowRemote = it })
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val port = portText.toIntOrNull() ?: suggestedPort
          onConfirm(name.ifBlank { "Servidor :$port" }, selectedProjectId, port, alias, allowRemote)
        },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) { Text("Iniciar") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
  )
}

@Composable
private fun DispatchTaskDialog(
  projects: List<ServerProjectEntity>,
  onDismiss: () -> Unit,
  onConfirm: (runtime: String, code: String, slug: String) -> Unit,
) {
  var runtime by remember { mutableStateOf("PYTHON") }
  var code by remember {
    mutableStateOf("import math\nprint('Calculado en nodo:', math.sqrt(2025))")
  }
  val slug = projects.firstOrNull()?.slug.orEmpty()

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurface,
    title = { Text("Delegar tarea al clúster", color = Color.White) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("PYTHON", "JS", "SQLITE").forEach { rt ->
            FilterChip(
              selected = runtime == rt,
              onClick = {
                runtime = rt
                code =
                  when (rt) {
                    "PYTHON" -> "import math\nprint('Calculado en nodo:', math.sqrt(2025))"
                    "JS" -> "JSON.stringify({ ok: true, ts: Date.now() })"
                    else -> "SELECT sqlite_version() AS version;"
                  }
              },
              label = { Text(rt) },
            )
          }
        }
        OutlinedTextField(
          value = code,
          onValueChange = { code = it },
          label = { Text("Código o consulta SQL") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(runtime, code, slug) },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) { Text("Enviar tarea") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
  )
}
