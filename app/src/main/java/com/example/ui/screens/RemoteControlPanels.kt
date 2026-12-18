package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.StopScreenShare
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothDeviceUi
import com.example.data.local.FileTransferEntity
import com.example.data.local.FileTransferStatus
import com.example.remotecontrol.RemoteCameraController
import com.example.remotecontrol.RemoteCapability
import com.example.remotecontrol.RemoteControlUiState
import com.example.remotecontrol.RemoteDeviceInfoFieldPolicy
import com.example.remotecontrol.RemoteRole
import com.example.remotecontrol.RemoteSafDuplicatePolicy
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteSessionPanel(
  state: RemoteControlUiState,
  availability: BluetoothAvailability,
  isDiscovering: Boolean,
  activePeers: List<ActivePeerUi>,
  pairedDevices: List<BluetoothDeviceUi>,
  discoveredDevices: List<BluetoothDeviceUi>,
  onStartDiscovery: () -> Unit,
  onStopDiscovery: () -> Unit,
  onStartWaiting: () -> Unit,
  onConnectDevice: (String, String) -> Unit,
  onDisconnectPeer: (String) -> Unit,
  onSelectTargetPeer: (ActivePeerUi) -> Unit,
  onToggleRequestedCapability: (RemoteCapability) -> Unit,
  onRequestRemoteSession: (RemoteRole) -> Unit,
  onRevokeLocalCapability: (RemoteCapability) -> Unit,
  modifier: Modifier = Modifier,
) {
  var desiredRole by remember { mutableStateOf(RemoteRole.BIDIRECTIONAL) }

  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // Status & Bluetooth availability banner
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, if (state.isPeerConnected) StatusConnected.copy(alpha = 0.5f) else MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
              imageVector = if (state.isPeerConnected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
              contentDescription = null,
              tint = if (state.isPeerConnected) StatusConnected else ElectricBlueBright,
            )
            Text(
              text = if (state.isPeerConnected) "Enlace Bluetooth E2E: ${state.targetPeerName}" else "Solo Bluetooth (sin internet/Wi-Fi)",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
            )
          }
          Text(state.statusMessage, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
          if (state.isPeerConnected) {
            Text(
              text = "Rol: ${state.localRole.label} • Cifrado: ${if (state.isLinkEncrypted) "AES-256-GCM" else "Pendiente"} • RTT: ${state.linkRttMs ?: "—"} ms",
              style = MaterialTheme.typography.labelSmall,
              color = CyanAccent,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = { if (isDiscovering) onStopDiscovery() else onStartDiscovery() },
              enabled = availability == BluetoothAvailability.READY,
              modifier = Modifier.weight(1f).height(48.dp).testTag("rc_search_bluetooth_button"),
            ) {
              Text(if (isDiscovering) "Detener búsqueda" else "Buscar cercano", maxLines = 1)
            }
            OutlinedButton(
              onClick = onStartWaiting,
              enabled = availability == BluetoothAvailability.READY,
              modifier = Modifier.weight(1f).height(48.dp).testTag("rc_wait_bluetooth_button"),
            ) {
              Text("Esperar enlace", maxLines = 1)
            }
          }
        }
      }
    }

    // Active connected peers & paired/discovered fallback
    item {
      Text(
        text = "Dispositivos Bluetooth conectados (${activePeers.size})",
        style = MaterialTheme.typography.titleSmall,
      )
    }

    if (activePeers.isEmpty()) {
      val candidates = (discoveredDevices + pairedDevices).distinctBy { it.address }.take(6)
      if (candidates.isEmpty()) {
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "Pulsa \"Buscar cercano\" o \"Esperar enlace\" para emparejar y conectar dos teléfonos por Bluetooth.",
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
              modifier = Modifier.padding(14.dp),
            )
          }
        }
      } else {
        items(candidates, key = { "cand_${it.address}" }) { dev ->
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(dev.name, style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "${dev.address}${dev.rssi?.let { " • $it dBm" } ?: ""}",
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                )
              }
              Button(
                onClick = { onConnectDevice(dev.address, dev.name) },
                modifier = Modifier.height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
              ) {
                Text("Conectar", color = Color.White)
              }
            }
          }
        }
      }
    } else {
      items(activePeers, key = { "peer_${it.address}" }) { peer ->
        val selected = state.targetPeerAddress == peer.address
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = if (selected) ElectricBlueContainer.copy(alpha = 0.45f) else MidnightSurface,
          border = BorderStroke(1.dp, if (selected) ElectricBlueBright else MidnightOutline),
          modifier = Modifier.fillMaxWidth().clickable { onSelectTargetPeer(peer) },
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(peer.name, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${peer.address} • ${if (peer.isEncrypted) "Cifrado" else "Abierto"}",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) CyanAccent else TextSecondary,
              )
            }
            OutlinedButton(
              onClick = { onDisconnectPeer(peer.address) },
              modifier = Modifier.height(48.dp),
            ) {
              Text("Desconectar")
            }
          }
        }
      }
    }

    // Request permissions & role card
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Solicitar acceso remoto al par", style = MaterialTheme.typography.titleSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(RemoteRole.CONTROLLER, RemoteRole.BIDIRECTIONAL).forEach { r ->
              FilterChip(
                selected = desiredRole == r,
                onClick = { desiredRole = r },
                label = { Text(r.label) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
          RemoteCapability.entries.forEach { cap ->
            val checked = cap in state.requestedCapabilities
            Row(
              modifier = Modifier.fillMaxWidth().clickable { onToggleRequestedCapability(cap) },
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(checked = checked, onCheckedChange = { onToggleRequestedCapability(cap) })
              Column(modifier = Modifier.weight(1f)) {
                Text(cap.label, style = MaterialTheme.typography.bodyMedium)
                Text(cap.description, style = MaterialTheme.typography.labelSmall, color = TextMuted)
              }
            }
          }
          Button(
            onClick = { onRequestRemoteSession(desiredRole) },
            enabled = state.isPeerConnected && !state.isRequestPending,
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("rc_request_session_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          ) {
            Icon(Icons.Rounded.Security, contentDescription = null, tint = Color.White)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              if (state.isRequestPending) "Esperando aprobación del par…" else "Solicitar permisos al par",
              color = Color.White,
            )
          }
        }
      }
    }

    // Independent revocation of local permissions granted to peer
    if (state.grantedToRemote.isNotEmpty()) {
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurfaceHigh,
          border = BorderStroke(1.dp, StatusWaiting.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "Permisos que ESTE teléfono compartió (revocables):",
              style = MaterialTheme.typography.titleSmall,
              color = StatusWaiting,
            )
            state.grantedToRemote.forEach { cap ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(cap.label, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                  onClick = { onRevokeLocalCapability(cap) },
                  modifier = Modifier.height(48.dp),
                ) {
                  Text("Revocar", color = StatusDisconnected)
                }
              }
            }
          }
        }
      }
    }

    if (state.auditLog.isNotEmpty()) {
      item { Text("Registro de sesión y errores", style = MaterialTheme.typography.titleSmall) }
      items(state.auditLog.take(8)) { log ->
        Text(
          text = "• [${log.category}] ${log.message}",
          style = MaterialTheme.typography.labelSmall,
          color = if (log.isError) StatusDisconnected else TextSecondary,
        )
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreenAndTouchPanel(
  state: RemoteControlUiState,
  onStartScreenShare: () -> Unit,
  onStopScreenShare: () -> Unit,
  onSendInput: (actionType: String, xNorm: Float, yNorm: Float, endX: Float, endY: Float, payload: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
  var dragStart by remember { mutableStateOf(Offset.Zero) }
  var dragEnd by remember { mutableStateOf(Offset.Zero) }
  var quickCmd by remember { mutableStateOf("") }

  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // Local MediaProjection share trigger
    item {
      val localAllowed = RemoteCapability.SCREEN in state.grantedToRemote
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Compartir MI pantalla por Bluetooth", style = MaterialTheme.typography.titleSmall)
          Text(
            text = "Calidad adaptativa actual: ${state.localStreamProfile.modeLabel} • ${state.localStreamProfile.targetFps} FPS • Descartados: ${state.droppedScreenFrames}",
            style = MaterialTheme.typography.labelSmall,
            color = CyanAccent,
          )
          Button(
            onClick = { if (state.isSharingLocalScreen) onStopScreenShare() else onStartScreenShare() },
            enabled = state.isPeerConnected && (localAllowed || state.isSharingLocalScreen),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("rc_toggle_screen_share_button"),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = if (state.isSharingLocalScreen) StatusDisconnected else ElectricBlue
              ),
          ) {
            Icon(
              imageVector = if (state.isSharingLocalScreen) Icons.Rounded.StopScreenShare else Icons.Rounded.ScreenShare,
              contentDescription = null,
              tint = Color.White,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text =
                when {
                  state.isSharingLocalScreen -> "Detener transmisión de pantalla"
                  !localAllowed -> "Requiere autorizar Pantalla al par"
                  else -> "Autorizar e iniciar MediaProjection"
                },
              color = Color.White,
            )
          }
        }
      }
    }

    // Remote screen viewer + touch/gesture canvas
    item {
      val canSeeScreen = RemoteCapability.SCREEN in state.grantedByRemote
      val decodedBitmap =
        remember(state.remoteScreenJpegBytes) {
          state.remoteScreenJpegBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
          }
        }

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Pantalla remota y panel táctil", style = MaterialTheme.typography.titleSmall)
            if (state.isViewingRemoteScreen) {
              Text(
                "${state.remoteScreenWidth}x${state.remoteScreenHeight} • ${state.remoteScreenFps}fps • Q${state.remoteScreenQuality}",
                style = MaterialTheme.typography.labelSmall,
                color = CyanAccent,
              )
            }
          }

          Box(
            modifier =
              Modifier.fillMaxWidth()
                .aspectRatio(9f / 14f)
                .background(Color(0xFF070B14), RoundedCornerShape(12.dp))
                .onSizeChanged { canvasSize = it }
                .pointerInput(state.grantedByRemote) {
                  detectTapGestures(
                    onTap = { pos ->
                      val w = canvasSize.width.coerceAtLeast(1).toFloat()
                      val h = canvasSize.height.coerceAtLeast(1).toFloat()
                      onSendInput("TAP", pos.x / w, pos.y / h, pos.x / w, pos.y / h, "")
                    },
                    onLongPress = { pos ->
                      val w = canvasSize.width.coerceAtLeast(1).toFloat()
                      val h = canvasSize.height.coerceAtLeast(1).toFloat()
                      onSendInput("LONG_PRESS", pos.x / w, pos.y / h, pos.x / w, pos.y / h, "")
                    },
                  )
                }
                .pointerInput(state.grantedByRemote) {
                  detectDragGestures(
                    onDragStart = { start ->
                      dragStart = start
                      dragEnd = start
                    },
                    onDrag = { change, _ ->
                      dragEnd = change.position
                    },
                    onDragEnd = {
                      val w = canvasSize.width.coerceAtLeast(1).toFloat()
                      val h = canvasSize.height.coerceAtLeast(1).toFloat()
                      onSendInput(
                        "SWIPE",
                        dragStart.x / w,
                        dragStart.y / h,
                        dragEnd.x / w,
                        dragEnd.y / h,
                        "",
                      )
                    },
                  )
                }
                .testTag("rc_touch_canvas"),
            contentAlignment = Alignment.Center,
          ) {
            if (decodedBitmap != null) {
              Image(
                bitmap = decodedBitmap.asImageBitmap(),
                contentDescription = "Pantalla remota en vivo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(20.dp),
              ) {
                Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = TextMuted, modifier = Modifier.size(34.dp))
                Text(
                  text =
                    if (canSeeScreen) "Esperando primer fotograma adaptativo por Bluetooth… Puedes tocar o deslizar aquí para enviar el puntero."
                    else "El par remoto aún no está compartiendo su pantalla. El panel táctil funciona dentro de BlueChat cuando autorice Control in-app.",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }
            }
          }

          if (!state.lastInputFeedback.isNullOrBlank()) {
            Text(
              text = state.lastInputFeedback,
              style = MaterialTheme.typography.labelSmall,
              color = StatusWaiting,
            )
          }

          // Supported in-app navigation + transparent OS limit disclosure
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
              "Inicio" to "nav home",
              "Chats" to "nav chat",
              "BlueNet" to "nav bluenet",
              "Servidor" to "nav server",
              "Terminal" to "nav terminal",
            ).forEach { (label, cmd) ->
              OutlinedButton(
                onClick = { onSendInput("NAV_TAB", 0.5f, 0.5f, 0.5f, 0.5f, cmd) },
                enabled = RemoteCapability.INPUT in state.grantedByRemote,
                modifier = Modifier.height(48.dp),
              ) {
                Text(label)
              }
            }
          }

          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = quickCmd,
              onValueChange = { quickCmd = it },
              label = { Text("Comando terminal remoto") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = {
                val cmd = quickCmd.trim()
                if (cmd.isNotEmpty()) {
                  onSendInput("TERMINAL_CMD", 0.5f, 0.5f, 0.5f, 0.5f, cmd)
                  quickCmd = ""
                }
              },
              enabled = RemoteCapability.INPUT in state.grantedByRemote,
            ) {
              Icon(Icons.Rounded.Send, contentDescription = "Enviar comando", tint = ElectricBlueBright)
            }
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurfaceHigh,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Rounded.Info, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(18.dp))
              Text(
                text = "Nota Android / Google Play: sin AccessibilityService, el control táctil y de acciones opera sobre BlueChat, puntero visual y Terminal. Gestos sobre apps externas muestran la restricción y alternativa compatible.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteFilesSafPanel(
  state: RemoteControlUiState,
  transfers: List<FileTransferEntity>,
  onPickAuthorizedSafFolder: () -> Unit,
  onSendPickedSafFile: () -> Unit,
  onBrowseRemoteSaf: (String) -> Unit,
  onPullRemoteSafFile: (String) -> Unit,
  onChangeDuplicatePolicy: (RemoteSafDuplicatePolicy) -> Unit,
  onPauseTransfer: (String) -> Unit,
  onResumeTransfer: (String) -> Unit,
  onCancelTransfer: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Explorador Storage Access Framework (SAF)", style = MaterialTheme.typography.titleSmall)
          Text(
            text = state.localAuthorizedSafName?.let { "Carpeta local autorizada: $it (${state.localSafEntries.size} elementos)" }
              ?: "Solo se comparten carpetas autorizadas explícitamente por SAF.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = onPickAuthorizedSafFolder,
              modifier = Modifier.weight(1f).height(48.dp).testTag("rc_pick_saf_folder_button"),
            ) {
              Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Autorizar carpeta", maxLines = 1)
            }
            Button(
              onClick = onSendPickedSafFile,
              enabled = state.isPeerConnected,
              modifier = Modifier.weight(1f).height(48.dp).testTag("rc_send_saf_file_button"),
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            ) {
              Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Enviar archivo", color = Color.White, maxLines = 1)
            }
          }
          Text("Política ante duplicados:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RemoteSafDuplicatePolicy.entries.forEach { policy ->
              FilterChip(
                selected = state.safDuplicatePolicy == policy,
                onClick = { onChangeDuplicatePolicy(policy) },
                label = { Text(policy.label) },
                modifier = Modifier.height(48.dp),
              )
            }
          }
        }
      }
    }

    // Remote SAF directory browser
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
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
              Text(
                text = "Carpeta remota: ${state.remoteSafRootName ?: "Sin listar"}",
                style = MaterialTheme.typography.titleSmall,
              )
              if (state.remoteSafPath.isNotBlank()) {
                Text("/${state.remoteSafPath}", style = MaterialTheme.typography.labelSmall, color = CyanAccent)
              }
            }
            OutlinedButton(
              onClick = { onBrowseRemoteSaf("") },
              enabled = state.isPeerConnected && RemoteCapability.FILES in state.grantedByRemote,
              modifier = Modifier.height(48.dp),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Explorar")
            }
          }
          if (!state.safError.isNullOrBlank()) {
            Text(state.safError, style = MaterialTheme.typography.bodySmall, color = StatusDisconnected)
          }
        }
      }
    }

    items(state.remoteSafEntries, key = { "rsaf_${it.relativePath}" }) { entry ->
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = if (entry.isDirectory) Icons.Rounded.FolderOpen else Icons.Rounded.InsertDriveFile,
            contentDescription = null,
            tint = if (entry.isDirectory) CyanAccent else ElectricBlueBright,
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyMedium)
            if (!entry.isDirectory) {
              Text("${entry.sizeBytes / 1024} KB", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
          }
          Button(
            onClick = {
              if (entry.isDirectory) onBrowseRemoteSaf(entry.relativePath)
              else onPullRemoteSafFile(entry.relativePath)
            },
            modifier = Modifier.height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          ) {
            Text(if (entry.isDirectory) "Abrir" else "Traer", color = Color.White)
          }
        }
      }
    }

    item {
      Text("Transferencias Bluetooth con SHA-256 (${transfers.size})", style = MaterialTheme.typography.titleSmall)
    }

    items(transfers.take(10), key = { "xfer_${it.transferId}" }) { xfer ->
      val progress =
        if (xfer.totalBytes > 0L) (xfer.transferredBytes.toFloat() / xfer.totalBytes.toFloat()).coerceIn(0f, 1f)
        else 0f
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
              Text(xfer.fileName, style = MaterialTheme.typography.bodyMedium)
              Text(
                "${xfer.status} • ${(progress * 100).toInt()}% • SHA-256 ${xfer.sha256.take(8)}…",
                style = MaterialTheme.typography.labelSmall,
                color = if (xfer.status == FileTransferStatus.COMPLETED) StatusConnected else TextSecondary,
              )
            }
            if (xfer.status == FileTransferStatus.TRANSFERRING || xfer.status == FileTransferStatus.QUEUED) {
              IconButton(onClick = { onPauseTransfer(xfer.transferId) }) {
                Icon(Icons.Rounded.Pause, contentDescription = "Pausar", tint = StatusWaiting)
              }
            } else if (xfer.status == FileTransferStatus.PAUSED || xfer.status == FileTransferStatus.FAILED) {
              IconButton(onClick = { onResumeTransfer(xfer.transferId) }) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Reanudar", tint = StatusConnected)
              }
            }
            if (xfer.status != FileTransferStatus.COMPLETED && xfer.status != FileTransferStatus.CANCELLED) {
              IconButton(onClick = { onCancelTransfer(xfer.transferId) }) {
                Icon(Icons.Rounded.Cancel, contentDescription = "Cancelar", tint = StatusDisconnected)
              }
            }
          }
          LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteCameraPanel(
  state: RemoteControlUiState,
  onRefreshCameras: () -> Unit,
  onSelectLens: (String) -> Unit,
  onCapturePhoto: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val camState = state.cameraState
  val photoBitmap =
    remember(camState.lastPhotoBase64) {
      camState.lastPhotoBase64?.let { b64 ->
        RemoteCameraController.decodeBase64(b64)?.let { bytes ->
          runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
      }
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Cámara remota autorizada (Camera2)", style = MaterialTheme.typography.titleSmall)
          Text(
            text = "Por privacidad de Android, la app debe permanecer visible en primer plano en el teléfono que comparte cámara y siempre muestra qué dispositivo la utiliza.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val lenses = camState.availableCameras.ifEmpty { listOf("BACK", "FRONT") }
            lenses.forEach { lens ->
              FilterChip(
                selected = camState.selectedLens == lens,
                onClick = { onSelectLens(lens) },
                label = { Text(if (lens == "FRONT") "Frontal" else "Trasera") },
                modifier = Modifier.height(48.dp),
              )
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = onRefreshCameras,
              enabled = state.isPeerConnected && RemoteCapability.CAMERA in state.grantedByRemote,
              modifier = Modifier.weight(1f).height(48.dp),
            ) {
              Text("Listar cámaras")
            }
            Button(
              onClick = onCapturePhoto,
              enabled = state.isPeerConnected && RemoteCapability.CAMERA in state.grantedByRemote,
              modifier = Modifier.weight(1f).height(48.dp).testTag("rc_capture_camera_button"),
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            ) {
              Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color.White)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Capturar foto", color = Color.White)
            }
          }
          if (!camState.lastError.isNullOrBlank()) {
            Text(camState.lastError, style = MaterialTheme.typography.bodySmall, color = StatusDisconnected)
          }
        }
      }
    }

    if (photoBitmap != null) {
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurface,
          border = BorderStroke(1.dp, StatusConnected.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusConnected, modifier = Modifier.size(18.dp))
              Text(
                "Foto guardada en origen (${camState.lastPhotoSavedName}) • ${camState.lastCaptureWidth}x${camState.lastCaptureHeight}",
                style = MaterialTheme.typography.labelSmall,
                color = CyanAccent,
              )
            }
            Image(
              bitmap = photoBitmap.asImageBitmap(),
              contentDescription = "Foto remota capturada",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxWidth().height(280.dp),
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

@Composable
fun RemoteDeviceInfoPanel(
  state: RemoteControlUiState,
  onRequestDeviceInfo: () -> Unit,
  onUpdatePolicy: ((RemoteDeviceInfoFieldPolicy) -> RemoteDeviceInfoFieldPolicy) -> Unit,
  modifier: Modifier = Modifier,
) {
  val remoteInfo = state.remoteDeviceInfo
  val policy = state.deviceInfoPolicy

  LazyColumn(
    modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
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
            Text("Telemetría del dispositivo remoto", style = MaterialTheme.typography.titleSmall)
            Button(
              onClick = onRequestDeviceInfo,
              enabled = state.isPeerConnected && RemoteCapability.DEVICE_INFO in state.grantedByRemote,
              modifier = Modifier.height(48.dp).testTag("rc_refresh_device_info_button"),
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
            ) {
              Text("Consultar", color = Color.White)
            }
          }
          if (remoteInfo == null) {
            Text(
              "Aún no hay lectura remota autorizada.",
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
            )
          } else {
            InfoRow("Nombre", remoteInfo.deviceName)
            InfoRow(
              "Batería",
              remoteInfo.batteryPercent?.let { "$it% (${if (remoteInfo.isCharging == true) "Cargando" else "En batería"})" }
                ?: "No compartido",
              icon = Icons.Rounded.BatteryChargingFull,
            )
            InfoRow(
              "Modelo",
              if (remoteInfo.manufacturer != null || remoteInfo.model != null)
                "${remoteInfo.manufacturer.orEmpty()} ${remoteInfo.model.orEmpty()}".trim()
              else "No compartido",
            )
            InfoRow(
              "Android",
              remoteInfo.androidVersion?.let { "Android $it (SDK ${remoteInfo.sdkInt ?: 0})" } ?: "No compartido",
            )
            InfoRow("Bluetooth", remoteInfo.bluetoothState ?: "No compartido")
            InfoRow("Sesión remota", remoteInfo.sessionStatus ?: "No compartido")
          }
        }
      }
    }

    // Local device sharing policy toggles
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Qué información comparte ESTE teléfono", style = MaterialTheme.typography.titleSmall)
          PolicyToggleRow("Nivel y carga de batería", policy.shareBattery) { v ->
            onUpdatePolicy { it.copy(shareBattery = v) }
          }
          PolicyToggleRow("Fabricante y modelo", policy.shareHardwareModel) { v ->
            onUpdatePolicy { it.copy(shareHardwareModel = v) }
          }
          PolicyToggleRow("Versión de Android", policy.shareAndroidVersion) { v ->
            onUpdatePolicy { it.copy(shareAndroidVersion = v) }
          }
          PolicyToggleRow("Estado de Bluetooth", policy.shareBluetoothDetails) { v ->
            onUpdatePolicy { it.copy(shareBluetoothDetails = v) }
          }
          PolicyToggleRow("Nombre del dispositivo", policy.shareDeviceName) { v ->
            onUpdatePolicy { it.copy(shareDeviceName = v) }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
  }
}

@Composable
private fun InfoRow(
  label: String,
  value: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      if (icon != null) Icon(icon, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
      Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
    Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun PolicyToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
