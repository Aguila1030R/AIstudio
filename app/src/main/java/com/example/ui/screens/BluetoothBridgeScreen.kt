package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluetooth.BluetoothAvailability
import com.example.bridge.BridgeConnectionLog
import com.example.bridge.BridgeEdge
import com.example.bridge.BridgeMessageDirection
import com.example.bridge.BridgeMessageRecord
import com.example.bridge.BridgeMessageStatus
import com.example.bridge.BridgeMode
import com.example.bridge.BridgeNodeInfo
import com.example.bridge.BridgePendingJoinRequest
import com.example.bridge.BridgeRouteCase
import com.example.bridge.BridgeRoutePreview
import com.example.bridge.BridgeUiState
import com.example.ui.designsystem.BlueCollapsibleSection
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
import com.example.ui.theme.StatusDisconnectedContainer
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.StatusWaitingContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun BluetoothBridgeScreen(
  state: BridgeUiState,
  availability: BluetoothAvailability,
  snackbarHostState: SnackbarHostState,
  onBack: () -> Unit,
  onChangeMode: (BridgeMode) -> Unit,
  onRespondJoinRequest: (requestId: String, accepted: Boolean) -> Unit,
  onRevokeAuthorizedPeer: (nodeId: String) -> Unit,
  onClearAuthorizedPeers: () -> Unit,
  onRequestBridgeParticipation: (bridgeNodeId: String) -> Unit,
  onPreviewRoute: (recipientNodeId: String) -> BridgeRoutePreview,
  onGetUnauthorizedManualBridges: () -> List<BridgeNodeInfo>,
  onSendMessage: (recipientNodeId: String, text: String, ttlMinutes: Int) -> Unit,
  onRefreshTopology: () -> Unit,
  onGoToBluetoothScan: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val remoteNodes = remember(state.nodes) { state.nodes.filter { !it.isLocal } }
  var selectedRecipientId by remember(remoteNodes) {
    mutableStateOf(
      remoteNodes.firstOrNull { it.publicKeyBase64.isNotBlank() }?.nodeId
        ?: remoteNodes.firstOrNull()?.nodeId
    )
  }
  var messageDraft by remember { mutableStateOf("") }
  var selectedTtlMinutes by remember { mutableIntStateOf(state.ttlMinutes) }
  var logsExpanded by remember { mutableStateOf(false) }
  var limitsExpanded by remember { mutableStateOf(false) }

  val nodesById = remember(state.nodes) { state.nodes.associateBy { it.nodeId } }
  val activePreview =
    remember(selectedRecipientId, state.nodes, state.edges, state.mode, state.authorizedRequesters) {
      selectedRecipientId?.let { onPreviewRoute(it) }
    }
  val unauthorizedManualBridges =
    remember(state.nodes, state.edges, state.authorizedRequesters) {
      onGetUnauthorizedManualBridges()
    }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier.fillMaxSize()
          .padding(innerPadding)
          .background(
            Brush.verticalGradient(
              colors = listOf(Color(0xFF0C162A), MidnightBackground, MidnightBackground)
            )
          ),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 680.dp).testTag("bridge_lazy_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Header
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("bridge_back_button")) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Volver",
                tint = Color.White,
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Bluetooth Puente",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
              )
              Text(
                text = "Red multisalto cifrada E2E • Solo Bluetooth",
                style = MaterialTheme.typography.bodySmall,
                color = CyanAccent,
              )
            }
            IconButton(
              onClick = onRefreshTopology,
              modifier = Modifier.testTag("bridge_refresh_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "Actualizar topología",
                tint = ElectricBlueBright,
              )
            }
          }
        }

        // Bluetooth status + 3-state Mode Selector
        item {
          BridgeModeControlCard(
            state = state,
            availability = availability,
            onChangeMode = onChangeMode,
            onGoToBluetoothScan = onGoToBluetoothScan,
          )
        }

        // Counters grid
        item {
          BridgeCountersGrid(state = state)
        }

        // Incoming MANUAL join requests
        if (state.pendingJoinRequests.isNotEmpty()) {
          item {
            BridgeSectionHeader("Solicitudes de puente pendientes", state.pendingJoinRequests.size)
          }
          items(state.pendingJoinRequests, key = { "req_${it.requestId}" }) { req ->
            PendingJoinRequestCard(
              request = req,
              onAccept = { onRespondJoinRequest(req.requestId, true) },
              onReject = { onRespondJoinRequest(req.requestId, false) },
            )
          }
        }

        // Authorized peers in MANUAL mode
        if (state.authorizedRequesters.isNotEmpty()) {
          item {
            Surface(
              modifier = Modifier.fillMaxWidth().testTag("bridge_authorized_card"),
              shape = RoundedCornerShape(18.dp),
              color = MidnightSurface,
              border = BorderStroke(1.dp, StatusWaiting.copy(alpha = 0.45f)),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "Autorizados (Manual): ${state.authorizedRequesters.size}",
                    style = MaterialTheme.typography.titleSmall,
                    color = StatusWaiting,
                    fontWeight = FontWeight.SemiBold,
                  )
                  TextButton(onClick = onClearAuthorizedPeers) {
                    Icon(
                      imageVector = Icons.Rounded.DeleteSweep,
                      contentDescription = null,
                      tint = StatusDisconnected,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Revocar todos", color = StatusDisconnected)
                  }
                }
                state.authorizedRequesters.forEach { auth ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(auth.displayName, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                      Text(
                        shortNode(auth.nodeId),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                      )
                    }
                    TextButton(onClick = { onRevokeAuthorizedPeer(auth.nodeId) }) {
                      Text("Revocar", color = StatusDisconnected)
                    }
                  }
                }
              }
            }
          }
        }

        // Network Topology Map (Real devices and real links)
        item {
          BridgeTopologyMapCard(
            nodes = state.nodes,
            edges = state.edges,
            highlightedPath = activePreview?.path.orEmpty(),
            onGoToBluetoothScan = onGoToBluetoothScan,
          )
        }

        // Unauthorized Manual Bridges you can ask to join
        if (unauthorizedManualBridges.isNotEmpty()) {
          item {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(18.dp),
              color = MidnightSurface,
              border = BorderStroke(1.dp, StatusWaiting.copy(alpha = 0.4f)),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = "Puentes en modo MANUAL detectados",
                  style = MaterialTheme.typography.titleSmall,
                  color = StatusWaiting,
                )
                unauthorizedManualBridges.forEach { bridge ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(bridge.displayName, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                      Text(
                        "${shortNode(bridge.nodeId)} • requiere permiso del usuario",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                      )
                    }
                    OutlinedButton(
                      onClick = { onRequestBridgeParticipation(bridge.nodeId) },
                      border = BorderStroke(1.dp, StatusWaiting),
                      modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                      Text("Solicitar", color = StatusWaiting)
                    }
                  }
                }
              }
            }
          }
        }

        // Send Encrypted Multi-Hop Message Card
        item {
          BridgeComposerCard(
            remoteNodes = remoteNodes,
            nodesById = nodesById,
            selectedRecipientId = selectedRecipientId,
            onSelectRecipient = { selectedRecipientId = it },
            routePreview = activePreview,
            messageDraft = messageDraft,
            onMessageDraftChange = { messageDraft = it },
            selectedTtlMinutes = selectedTtlMinutes,
            onSelectTtl = { selectedTtlMinutes = it },
            onSend = {
              val recipient = selectedRecipientId ?: return@BridgeComposerCard
              onSendMessage(recipient, messageDraft, selectedTtlMinutes)
              messageDraft = ""
            },
          )
        }

        // Messages history
        item {
          BridgeSectionHeader("Tráfico cifrado y confirmaciones ACK", state.messages.size)
        }
        if (state.messages.isEmpty()) {
          item {
            BridgeEmptyCard(
              "Aún no hay mensajes enviados, recibidos ni retransmitidos en Bluetooth Puente. " +
                "Cada mensaje se cifra en el emisor con ECDH P-256 + AES-256-GCM y solo se marca " +
                "entregado al recibir el ACK real del destinatario."
            )
          }
        } else {
          items(state.messages.take(30), key = { "msg_${it.messageId}_${it.direction}" }) { rec ->
            BridgeMessageRecordCard(record = rec, nodesById = nodesById)
          }
        }

        // Connection history (progressive disclosure)
        item {
          BlueCollapsibleSection(
            title = "Historial de enlaces y eventos",
            count = state.connectionLogs.size,
            summary =
              if (state.connectionLogs.isEmpty()) "Sin eventos registrados en esta sesión"
              else "Toca para inspeccionar ${state.connectionLogs.size} evento(s)",
            expanded = logsExpanded,
            onToggle = { logsExpanded = !logsExpanded },
            headerTestTag = "bridge_logs_toggle",
          ) {
            if (state.connectionLogs.isEmpty()) {
              Text(
                text = "Sin eventos registrados todavía en esta sesión.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            } else {
              state.connectionLogs.take(20).forEach { log ->
                BridgeLogRow(log = log)
              }
            }
          }
        }

        // Honest Android/Bluetooth hardware limits (collapsible to keep screen calm)
        item {
          BlueCollapsibleSection(
            title = "Límites reales de hardware y Android",
            summary = "Solo Bluetooth • sin límite artificial de saltos",
            expanded = limitsExpanded,
            onToggle = { limitsExpanded = !limitsExpanded },
            headerTestTag = "bridge_limits_toggle",
          ) {
            BridgeLimitsCard()
          }
        }
      }
    }
  }
}

@Composable
private fun BridgeModeControlCard(
  state: BridgeUiState,
  availability: BluetoothAvailability,
  onChangeMode: (BridgeMode) -> Unit,
  onGoToBluetoothScan: () -> Unit,
) {
  val btOk = availability == BluetoothAvailability.READY
  val modeAccent =
    when (state.mode) {
      BridgeMode.OFF -> TextMuted
      BridgeMode.ON -> StatusConnected
      BridgeMode.MANUAL -> StatusWaiting
    }
  val modeBg =
    when (state.mode) {
      BridgeMode.OFF -> MidnightSurfaceHigh
      BridgeMode.ON -> StatusConnectedContainer.copy(alpha = 0.65f)
      BridgeMode.MANUAL -> StatusWaitingContainer.copy(alpha = 0.65f)
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("bridge_mode_card"),
    shape = RoundedCornerShape(20.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.55f)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Bluetooth,
            contentDescription = null,
            tint = if (btOk) CyanAccent else StatusDisconnected,
            modifier = Modifier.size(20.dp),
          )
          Column {
            Text(
              text = if (btOk) "Bluetooth listo • ${state.counters.activeDirectLinksCount} enlace(s) directo(s)"
              else "Bluetooth no listo (${availability.name})",
              style = MaterialTheme.typography.labelMedium,
              color = if (btOk) Color.White else StatusDisconnected,
            )
            Text(
              text = "ID local: ${shortNode(state.localNodeId)}",
              style = MaterialTheme.typography.labelSmall,
              color = TextMuted,
            )
          }
        }
        Surface(
          shape = RoundedCornerShape(50),
          color = modeBg,
          border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.7f)),
        ) {
          Text(
            text = state.mode.labelEs.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = modeAccent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
          )
        }
      }

      // 3-state segmented mode selector
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        BridgeMode.entries.forEach { mode ->
          val selected = state.mode == mode
          val accent =
            when (mode) {
              BridgeMode.OFF -> TextSecondary
              BridgeMode.ON -> StatusConnected
              BridgeMode.MANUAL -> StatusWaiting
            }
          val tag =
            when (mode) {
              BridgeMode.OFF -> "bridge_mode_off"
              BridgeMode.ON -> "bridge_mode_on"
              BridgeMode.MANUAL -> "bridge_mode_manual"
            }
          Surface(
            onClick = { onChangeMode(mode) },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(tag),
            shape = RoundedCornerShape(14.dp),
            color = if (selected) accent.copy(alpha = 0.22f) else MidnightSurfaceHigh,
            border =
              BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else MidnightOutline,
              ),
          ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp)) {
              Text(
                text = mode.labelEs,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) accent else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      Text(
        text = state.mode.shortDescEs,
        style = MaterialTheme.typography.bodySmall,
        color = TextSecondary,
      )

      if (state.counters.activeDirectLinksCount == 0) {
        OutlinedButton(
          onClick = onGoToBluetoothScan,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.6f)),
        ) {
          Icon(
            imageVector = Icons.Rounded.Bluetooth,
            contentDescription = null,
            tint = ElectricBlueBright,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text("Ir a buscar o esperar dispositivos", color = ElectricBlueBright)
        }
      }
    }
  }
}

@Composable
private fun BridgeCountersGrid(state: BridgeUiState) {
  val c = state.counters
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatTile("Cercanos", c.nearbyDevicesCount.toString(), CyanAccent, Modifier.weight(1f))
      StatTile("Puentes", c.participatingBridgesCount.toString(), StatusConnected, Modifier.weight(1f))
      StatTile("Enviados", c.sentCount.toString(), ElectricBlueBright, Modifier.weight(1f))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatTile("Retransmitidos", c.relayedCount.toString(), ElectricBlue, Modifier.weight(1f))
      StatTile("Entregados", c.deliveredCount.toString(), StatusConnected, Modifier.weight(1f))
      StatTile("Pendientes", c.pendingCount.toString(), StatusWaiting, Modifier.weight(1f))
    }
  }
}

@Composable
private fun StatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(14.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, MidnightOutline),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        color = color,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun PendingJoinRequestCard(
  request: BridgePendingJoinRequest,
  onAccept: () -> Unit,
  onReject: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("bridge_pending_request_card"),
    shape = RoundedCornerShape(18.dp),
    color = StatusWaitingContainer.copy(alpha = 0.7f),
    border = BorderStroke(1.dp, StatusWaiting.copy(alpha = 0.65f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.NotificationsActive,
          contentDescription = null,
          tint = StatusWaiting,
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${request.requesterName} solicita usar este puente",
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "ID: ${shortNode(request.requesterNodeId)} • No leerás su contenido cifrado",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
          )
        }
      }
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
          onClick = onReject,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bridge_reject_request_btn"),
          border = BorderStroke(1.dp, StatusDisconnected),
        ) {
          Icon(Icons.Rounded.Close, contentDescription = null, tint = StatusDisconnected, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Rechazar", color = StatusDisconnected)
        }
        Button(
          onClick = onAccept,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("bridge_accept_request_btn"),
          colors = ButtonDefaults.buttonColors(containerColor = StatusConnected),
        ) {
          Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Aceptar", color = Color.Black, fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

@Composable
private fun BridgeTopologyMapCard(
  nodes: List<BridgeNodeInfo>,
  edges: List<BridgeEdge>,
  highlightedPath: List<String>,
  onGoToBluetoothScan: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("bridge_topology_map"),
    shape = RoundedCornerShape(20.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, MidnightOutline),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Rounded.Hub, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(20.dp))
          Text(
            text = "Mapa real de la red",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
          )
        }
        Text(
          text = "${nodes.size} nodo(s) • ${edges.size} enlace(s)",
          style = MaterialTheme.typography.labelSmall,
          color = TextSecondary,
        )
      }

      val routeEdges =
        remember(highlightedPath) {
          buildSet {
            for (i in 0 until highlightedPath.size - 1) {
              val a = highlightedPath[i]
              val b = highlightedPath[i + 1]
              add(if (a < b) "$a|$b" else "$b|$a")
            }
          }
        }

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(210.dp)
            .background(Color(0xFF070E1A), RoundedCornerShape(14.dp))
            .padding(8.dp),
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          val cx = size.width / 2f
          val cy = size.height / 2f
          val maxR = min(size.width, size.height) * 0.41f

          // Concentric subtle range rings
          drawCircle(
            color = MidnightOutline.copy(alpha = 0.4f),
            radius = maxR * 0.55f,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))),
          )
          drawCircle(
            color = MidnightOutline.copy(alpha = 0.25f),
            radius = maxR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 10f))),
          )

          val positions = mutableMapOf<String, Offset>()
          val local = nodes.firstOrNull { it.isLocal }
          if (local != null) positions[local.nodeId] = Offset(cx, cy)

          val hop1 = nodes.filter { !it.isLocal && it.hopDistance == 1 }
          val hop2Plus = nodes.filter { !it.isLocal && it.hopDistance >= 2 }

          hop1.forEachIndexed { idx, node ->
            val angle = (2.0 * PI * idx / hop1.size.coerceAtLeast(1)) - PI / 2.0
            val r = maxR * 0.55f
            positions[node.nodeId] = Offset(cx + (cos(angle) * r).toFloat(), cy + (sin(angle) * r).toFloat())
          }
          hop2Plus.forEachIndexed { idx, node ->
            val angle = (2.0 * PI * idx / hop2Plus.size.coerceAtLeast(1)) - PI / 4.0
            val r = if (node.hopDistance == Int.MAX_VALUE) maxR * 1.05f else maxR
            positions[node.nodeId] = Offset(cx + (cos(angle) * r).toFloat(), cy + (sin(angle) * r).toFloat())
          }

          // Draw real edges
          edges.forEach { edge ->
            val p1 = positions[edge.fromNodeId] ?: return@forEach
            val p2 = positions[edge.toNodeId] ?: return@forEach
            val key =
              if (edge.fromNodeId < edge.toNodeId) "${edge.fromNodeId}|${edge.toNodeId}"
              else "${edge.toNodeId}|${edge.fromNodeId}"
            val inRoute = key in routeEdges
            drawLine(
              color = if (inRoute) CyanAccent else ElectricBlue.copy(alpha = 0.45f),
              start = p1,
              end = p2,
              strokeWidth = if (inRoute) 5f else 2.5f,
            )
          }

          // Draw nodes
          nodes.forEach { node ->
            val pos = positions[node.nodeId] ?: return@forEach
            val fill =
              when {
                node.isLocal -> CyanAccent
                node.mode == BridgeMode.ON -> StatusConnected
                node.mode == BridgeMode.MANUAL -> StatusWaiting
                else -> TextMuted
              }
            val onRoute = node.nodeId in highlightedPath
            if (onRoute || node.isLocal) {
              drawCircle(color = fill.copy(alpha = 0.22f), radius = 24f, center = pos)
            }
            drawCircle(color = fill, radius = if (node.isLocal) 14f else 11f, center = pos)
            drawCircle(color = Color.White, radius = if (node.isLocal) 14f else 11f, center = pos, style = Stroke(width = 2f))
          }
        }

        if (nodes.size <= 1) {
          Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(
              text = "Solo tu dispositivo está visible en este momento.",
              style = MaterialTheme.typography.labelSmall,
              color = TextSecondary,
            )
            TextButton(onClick = onGoToBluetoothScan) {
              Text("Conectar otro teléfono por Bluetooth", color = CyanAccent)
            }
          }
        }
      }

      // Legend
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        LegendDot(CyanAccent, "Tú")
        LegendDot(StatusConnected, "Prendido")
        LegendDot(StatusWaiting, "Manual")
        LegendDot(TextMuted, "Apagado")
        LegendDot(CyanAccent, "Ruta activa", isLine = true)
      }

      // Node list chips showing real names & hop distance
      if (nodes.size > 1) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          nodes.filter { !it.isLocal }.forEach { node ->
            val modeColor =
              when (node.mode) {
                BridgeMode.ON -> StatusConnected
                BridgeMode.MANUAL -> StatusWaiting
                BridgeMode.OFF -> TextMuted
              }
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "${node.displayName} (${shortNode(node.nodeId)})",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              val hopLabel =
                if (node.hopDistance == Int.MAX_VALUE) "Fuera de ruta"
                else "${node.hopDistance} salto(s)"
              Text(
                text = "${node.mode.labelEs} • $hopLabel",
                style = MaterialTheme.typography.labelSmall,
                color = modeColor,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LegendDot(color: Color, label: String, isLine: Boolean = false) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    if (isLine) {
      Box(modifier = Modifier.width(14.dp).height(3.dp).background(color, RoundedCornerShape(2.dp)))
    } else {
      Box(modifier = Modifier.size(9.dp).background(color, CircleShape))
    }
    Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
  }
}

@Composable
private fun BridgeComposerCard(
  remoteNodes: List<BridgeNodeInfo>,
  nodesById: Map<String, BridgeNodeInfo>,
  selectedRecipientId: String?,
  onSelectRecipient: (String) -> Unit,
  routePreview: BridgeRoutePreview?,
  messageDraft: String,
  onMessageDraftChange: (String) -> Unit,
  selectedTtlMinutes: Int,
  onSelectTtl: (Int) -> Unit,
  onSend: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("bridge_composer_card"),
    shape = RoundedCornerShape(20.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(20.dp))
        Text(
          text = "Enviar mensaje cifrado multisalto",
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          fontWeight = FontWeight.SemiBold,
        )
      }

      if (remoteNodes.isEmpty()) {
        Text(
          text = "Conecta al menos otro teléfono con BlueChat para descubrir nodos y enrutar mensajes cifrados.",
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
        )
      } else {
        Text("Destinatario:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          remoteNodes.forEach { node ->
            val selected = node.nodeId == selectedRecipientId
            FilterChip(
              selected = selected,
              onClick = { onSelectRecipient(node.nodeId) },
              label = { Text(node.displayName) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = ElectricBlueContainer,
                  selectedLabelColor = CyanAccent,
                ),
            )
          }
        }

        // Route reachability preview (Case A / B / C / Unreachable)
        if (routePreview != null) {
          val routeColor =
            when (routePreview.routeCase) {
              BridgeRouteCase.DIRECT -> StatusConnected
              BridgeRouteCase.SINGLE_BRIDGE -> CyanAccent
              BridgeRouteCase.MULTI_HOP -> ElectricBlueBright
              BridgeRouteCase.NONE -> StatusDisconnected
            }
          val pathText =
            if (routePreview.path.isNotEmpty()) {
              routePreview.path.joinToString(" → ") { id ->
                val info = nodesById[id]
                if (info?.isLocal == true) "Tú" else (info?.displayName ?: shortNode(id))
              }
            } else {
              "No existe una cadena de puentes activos hasta este destinatario."
            }
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = routeColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, routeColor.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Route, contentDescription = null, tint = routeColor, modifier = Modifier.size(18.dp))
              Column {
                Text(
                  text = "${routePreview.routeCase.labelEs} • ${routePreview.relayCount} puente(s)",
                  style = MaterialTheme.typography.labelMedium,
                  color = routeColor,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(text = pathText, style = MaterialTheme.typography.bodySmall, color = Color.White)
              }
            }
          }
        }

        // TTL selector
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text("Caduca:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
          listOf(5, 15, 30, 60).forEach { mins ->
            FilterChip(
              selected = selectedTtlMinutes == mins,
              onClick = { onSelectTtl(mins) },
              label = { Text("${mins}m") },
            )
          }
        }

        OutlinedTextField(
          value = messageDraft,
          onValueChange = onMessageDraftChange,
          modifier = Modifier.fillMaxWidth().testTag("bridge_message_input"),
          placeholder = { Text("Escribe un mensaje privado (cifrado E2E)…") },
          maxLines = 4,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = CyanAccent,
              unfocusedBorderColor = MidnightOutline,
              focusedTextColor = Color.White,
              unfocusedTextColor = Color.White,
            ),
        )

        Button(
          onClick = onSend,
          enabled = selectedRecipientId != null && messageDraft.isNotBlank(),
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bridge_send_button"),
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          shape = RoundedCornerShape(14.dp),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Send,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text("Cifrar y enviar", color = Color.White, fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}

@Composable
private fun BridgeMessageRecordCard(
  record: BridgeMessageRecord,
  nodesById: Map<String, BridgeNodeInfo>,
) {
  val statusColor =
    when (record.status) {
      BridgeMessageStatus.DELIVERED, BridgeMessageStatus.RECEIVED -> StatusConnected
      BridgeMessageStatus.RELAYED -> CyanAccent
      BridgeMessageStatus.IN_TRANSIT, BridgeMessageStatus.PENDING -> StatusWaiting
      BridgeMessageStatus.UNREACHABLE, BridgeMessageStatus.EXPIRED, BridgeMessageStatus.REJECTED ->
        StatusDisconnected
    }
  val dirLabel =
    when (record.direction) {
      BridgeMessageDirection.OUTGOING -> "Saliente → ${record.recipientName}"
      BridgeMessageDirection.INCOMING -> "Entrante ← ${record.senderName}"
      BridgeMessageDirection.RELAYED -> "Puente: ${record.senderName} → ${record.recipientName}"
    }
  val routeLabel =
    record.routePath.joinToString(" → ") { id ->
      val info = nodesById[id]
      if (info?.isLocal == true) "Tú" else (info?.displayName ?: shortNode(id))
    }

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = dirLabel,
          style = MaterialTheme.typography.labelLarge,
          color = Color.White,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.weight(1f),
        )
        Surface(
          shape = RoundedCornerShape(50),
          color = statusColor.copy(alpha = 0.16f),
        ) {
          Text(
            text = record.status.labelEs,
            style = MaterialTheme.typography.labelSmall,
            color = statusColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }
      Text(
        text = record.previewText,
        style = MaterialTheme.typography.bodyMedium,
        color = if (record.direction == BridgeMessageDirection.RELAYED) CyanAccent else TextSecondary,
      )
      if (routeLabel.isNotBlank()) {
        Text(
          text = "Ruta: $routeLabel (${record.hopCount} salto(s))",
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
      }
      if (record.note.isNotBlank()) {
        Text(
          text = "${record.note} • ${formatTime(record.createdAtMs)}",
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
      }
    }
  }
}

@Composable
private fun BridgeLogRow(log: BridgeConnectionLog) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, MidnightOutline),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.Security,
        contentDescription = null,
        tint = ElectricBlueBright,
        modifier = Modifier.size(16.dp).padding(top = 2.dp),
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(log.event, style = MaterialTheme.typography.labelMedium, color = Color.White)
          Text(formatTime(log.timestampMs), style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        Text(log.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
      }
    }
  }
}

@Composable
private fun BridgeLimitsCard() {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Icon(
      imageVector = Icons.Rounded.Info,
      contentDescription = null,
      tint = ElectricBlueBright,
      modifier = Modifier.size(18.dp),
    )
    Text(
      text =
        "• Solo Bluetooth (RFCOMM + descubrimiento BLE). No usa Wi-Fi, Wi-Fi Direct, datos móviles ni servidores.\n" +
          "• Cada enlace simultáneo Bluetooth Classic en Android es limitado (la app permite hasta 3 pares directos por nodo); " +
          "sin embargo, en cadena (A→B→C→D→E…) cada puente intermedio solo necesita 2 conexiones y no hay límite artificial de 2–3 saltos.\n" +
          "• El ahorro de batería/Doze de Android puede pausar sockets en segundo plano si el servicio activo se desactiva.",
      style = MaterialTheme.typography.bodySmall,
      color = TextSecondary,
    )
  }
}

@Composable
private fun BridgeSectionHeader(title: String, count: Int) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color = Color.White,
      fontWeight = FontWeight.SemiBold,
    )
    Text(text = count.toString(), style = MaterialTheme.typography.labelMedium, color = CyanAccent)
  }
}

@Composable
private fun BridgeEmptyCard(text: String) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, MidnightOutline),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = TextSecondary,
      modifier = Modifier.padding(14.dp),
    )
  }
}

private fun shortNode(id: String): String =
  if (id.length <= 8) id.uppercase() else "${id.take(4)}…${id.takeLast(4)}".uppercase()

private fun formatTime(tsMs: Long): String =
  runCatching { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(tsMs)) }
    .getOrDefault("--:--")
