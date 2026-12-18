package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothDeviceUi
import com.example.data.local.FileTransferEntity
import com.example.remotecontrol.PendingIncomingRemoteRequest
import com.example.remotecontrol.RemoteCapability
import com.example.remotecontrol.RemoteControlUiState
import com.example.remotecontrol.RemoteDeviceInfoFieldPolicy
import com.example.remotecontrol.RemoteRole
import com.example.remotecontrol.RemoteSafDuplicatePolicy
import com.example.remotecontrol.RemoteSubTab
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteControlScreen(
  state: RemoteControlUiState,
  availability: BluetoothAvailability,
  isDiscovering: Boolean,
  activePeers: List<ActivePeerUi>,
  pairedDevices: List<BluetoothDeviceUi>,
  discoveredDevices: List<BluetoothDeviceUi>,
  transfers: List<FileTransferEntity>,
  snackbarHostState: SnackbarHostState,
  onBack: () -> Unit,
  onSelectSubTab: (RemoteSubTab) -> Unit,
  onStartDiscovery: () -> Unit,
  onStopDiscovery: () -> Unit,
  onStartWaiting: () -> Unit,
  onConnectDevice: (String, String) -> Unit,
  onDisconnectPeer: (String) -> Unit,
  onSelectTargetPeer: (ActivePeerUi) -> Unit,
  onToggleRequestedCapability: (RemoteCapability) -> Unit,
  onRequestRemoteSession: (RemoteRole) -> Unit,
  onRevokeLocalCapability: (RemoteCapability) -> Unit,
  onStopAllRemote: () -> Unit,
  onStartScreenShare: () -> Unit,
  onStopScreenShare: () -> Unit,
  onSendRemoteInput: (String, Float, Float, Float, Float, String) -> Unit,
  onPickAuthorizedSafFolder: () -> Unit,
  onSendPickedSafFile: () -> Unit,
  onBrowseRemoteSaf: (String) -> Unit,
  onPullRemoteSafFile: (String) -> Unit,
  onChangeDuplicatePolicy: (RemoteSafDuplicatePolicy) -> Unit,
  onPauseTransfer: (String) -> Unit,
  onResumeTransfer: (String) -> Unit,
  onCancelTransfer: (String) -> Unit,
  onRefreshCameras: () -> Unit,
  onSelectLens: (String) -> Unit,
  onCapturePhoto: () -> Unit,
  onRequestDeviceInfo: () -> Unit,
  onUpdateDeviceInfoPolicy: ((RemoteDeviceInfoFieldPolicy) -> RemoteDeviceInfoFieldPolicy) -> Unit,
) {
  BackHandler(onBack = onBack)

  Scaffold(
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MidnightSurface),
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("rc_back_button")) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
          }
        },
        title = {
          Column {
            Text("Control Remoto Bluetooth", style = MaterialTheme.typography.titleMedium)
            Text(
              text = if (state.isPeerConnected) "${state.targetPeerName} • ${state.localRole.label}" else "Sin sesión activa",
              style = MaterialTheme.typography.labelSmall,
              color = if (state.isPeerConnected) CyanAccent else TextMuted,
            )
          }
        },
        actions = {
          Button(
            onClick = onStopAllRemote,
            colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.padding(end = 8.dp).height(48.dp).testTag("rc_stop_all_button"),
          ) {
            Icon(Icons.Rounded.StopCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Detener", color = Color.White)
          }
        },
      )
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      // Explicit privacy indicator whenever camera or screen is actively shared locally
      if (state.isSharingLocalScreen || state.cameraState.isSharingLocally) {
        Surface(
          color = StatusWaiting.copy(alpha = 0.16f),
          border = BorderStroke(1.dp, StatusWaiting),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = if (state.isSharingLocalScreen) Icons.Rounded.ScreenShare else Icons.Rounded.CameraAlt,
              contentDescription = null,
              tint = StatusWaiting,
            )
            Text(
              text =
                buildString {
                  if (state.isSharingLocalScreen) append("Compartiendo pantalla con ${state.targetPeerName}. ")
                  if (state.cameraState.isSharingLocally) append("Cámara en uso remoto por ${state.targetPeerName}.")
                },
              style = MaterialTheme.typography.labelSmall,
              color = StatusWaiting,
            )
          }
        }
      }

      // Workspace sub-tabs
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      ) {
        RemoteSubTab.entries.forEach { tab ->
          FilterChip(
            selected = state.selectedSubTab == tab,
            onClick = { onSelectSubTab(tab) },
            label = { Text(tab.label) },
            modifier = Modifier.height(48.dp).testTag("rc_tab_${tab.name.lowercase()}"),
          )
        }
      }

      when (state.selectedSubTab) {
        RemoteSubTab.SESSION ->
          RemoteSessionPanel(
            state = state,
            availability = availability,
            isDiscovering = isDiscovering,
            activePeers = activePeers,
            pairedDevices = pairedDevices,
            discoveredDevices = discoveredDevices,
            onStartDiscovery = onStartDiscovery,
            onStopDiscovery = onStopDiscovery,
            onStartWaiting = onStartWaiting,
            onConnectDevice = onConnectDevice,
            onDisconnectPeer = onDisconnectPeer,
            onSelectTargetPeer = onSelectTargetPeer,
            onToggleRequestedCapability = onToggleRequestedCapability,
            onRequestRemoteSession = onRequestRemoteSession,
            onRevokeLocalCapability = onRevokeLocalCapability,
          )
        RemoteSubTab.SCREEN_CONTROL ->
          RemoteScreenAndTouchPanel(
            state = state,
            onStartScreenShare = onStartScreenShare,
            onStopScreenShare = onStopScreenShare,
            onSendInput = onSendRemoteInput,
          )
        RemoteSubTab.FILES ->
          RemoteFilesSafPanel(
            state = state,
            transfers = transfers,
            onPickAuthorizedSafFolder = onPickAuthorizedSafFolder,
            onSendPickedSafFile = onSendPickedSafFile,
            onBrowseRemoteSaf = onBrowseRemoteSaf,
            onPullRemoteSafFile = onPullRemoteSafFile,
            onChangeDuplicatePolicy = onChangeDuplicatePolicy,
            onPauseTransfer = onPauseTransfer,
            onResumeTransfer = onResumeTransfer,
            onCancelTransfer = onCancelTransfer,
          )
        RemoteSubTab.CAMERA ->
          RemoteCameraPanel(
            state = state,
            onRefreshCameras = onRefreshCameras,
            onSelectLens = onSelectLens,
            onCapturePhoto = onCapturePhoto,
          )
        RemoteSubTab.DEVICE_INFO ->
          RemoteDeviceInfoPanel(
            state = state,
            onRequestDeviceInfo = onRequestDeviceInfo,
            onUpdatePolicy = onUpdateDeviceInfoPolicy,
          )
      }
    }
  }
}

@Composable
fun RemoteControlConsentDialog(
  request: PendingIncomingRemoteRequest,
  onRespond: (accepted: Boolean, granted: Set<RemoteCapability>) -> Unit,
) {
  val selections = remember(request.requestId) {
    mutableStateMapOf<RemoteCapability, Boolean>().apply {
      request.requestedCapabilities.forEach { put(it, true) }
    }
  }

  AlertDialog(
    onDismissRequest = { onRespond(false, emptySet()) },
    containerColor = MidnightSurfaceHigh,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CyanAccent)
        Text("Solicitud Control Remoto")
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "${request.peerName} (${request.peerAddress}) solicita acceso por Bluetooth (${request.desiredRemoteRole.label}). Aprueba solo lo que quieras compartir:",
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
        )
        request.requestedCapabilities.forEach { cap ->
          val checked = selections[cap] ?: false
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(
              checked = checked,
              onCheckedChange = { selections[cap] = it },
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(cap.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
              Text(cap.description, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
          }
        }
      }
    },
    confirmButton = {
      val granted = selections.filterValues { it }.keys.toSet()
      Button(
        onClick = { onRespond(true, granted) },
        enabled = granted.isNotEmpty(),
        colors = ButtonDefaults.buttonColors(containerColor = StatusConnected),
        modifier = Modifier.testTag("rc_approve_consent_button"),
      ) {
        Text("Autorizar (${granted.size})", color = Color.White)
      }
    },
    dismissButton = {
      TextButton(
        onClick = { onRespond(false, emptySet()) },
        modifier = Modifier.testTag("rc_reject_consent_button"),
      ) {
        Text("Rechazar", color = StatusDisconnected)
      }
    },
  )
}
