package com.example

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.bluenet.BlueSearchEngine
import com.example.bluetooth.BlueChatNotifications
import com.example.bluetooth.BluetoothPermissions
import com.example.bluetooth.ConnectionState
import com.example.data.local.ContactEntity
import com.example.data.local.ServerProjectEntity
import com.example.security.QrCodeHelper
import com.example.ui.BlueChatViewModel
import com.example.ui.BlueNetSubTab
import com.example.ui.MainTab
import com.example.ui.BlueServerSubTab
import com.example.ui.components.QrPairingScannerDialog
import com.example.ui.modules.AppModuleId
import com.example.ui.modules.AppModuleRegistry
import com.example.ui.modules.AppModuleSnapshot
import com.example.ui.screens.BlueNetScreen
import com.example.ui.screens.BluetoothBridgeScreen
import com.example.ui.screens.CallsAndWalkieScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MapCoverageScreen
import com.example.ui.screens.ModulesHubScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.QuickShareScreen
import com.example.ui.screens.RemoteControlConsentDialog
import com.example.ui.screens.RemoteControlScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TermsAgreementScreen
import com.example.ui.screens.ToolsDirectoryScreen
import com.example.ui.screens.server.ServerScreen
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Map
import com.example.comms.CallPhase
import com.example.ui.theme.BlueChatTheme
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

  private val viewModel: BlueChatViewModel by viewModels {
    val app = application as BlueChatApplication
    BlueChatViewModel.Factory(
      application = application,
      repository = app.chatRepository,
      blueNetRepository = app.blueNetRepository,
      blueNetDao = app.database.blueNetDao(),
      identityManager = app.nodeIdentityManager,
      bluetoothManager = app.bluetoothManager,
      searchEngine = BlueSearchEngine(app.database.blueNetDao()),
      serverCoordinator = app.blueServerCoordinator,
      remoteControlCoordinator = app.remoteControlCoordinator,
      bridgeCoordinator = app.bluetoothBridgeCoordinator,
      walkieTalkieEngine = app.walkieTalkieEngine,
      callManager = app.callManager,
      nearbyShareManager = app.nearbyShareManager,
      locationCoverageTracker = app.locationCoverageTracker,
    )
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleNotificationIntent(intent)

    setContent {
      BlueChatTheme {
        val userName by viewModel.userName.collectAsStateWithLifecycle()
        val profileAvatarPath by viewModel.profileAvatarPath.collectAsStateWithLifecycle()
        val profileColorIndex by viewModel.profileColorIndex.collectAsStateWithLifecycle()
        val autoReconnectEnabled by viewModel.autoReconnectEnabled.collectAsStateWithLifecycle()
        val autoFlushQueueOnReconnect by
          viewModel.autoFlushQueueOnReconnect.collectAsStateWithLifecycle()
        val meshSyncEnabled by viewModel.meshSyncEnabled.collectAsStateWithLifecycle()
        val requireEncryptedLinks by viewModel.requireEncryptedLinks.collectAsStateWithLifecycle()
        val meshMaxHops by viewModel.meshMaxHops.collectAsStateWithLifecycle()
        val foregroundServiceEnabled by
          viewModel.foregroundServiceEnabled.collectAsStateWithLifecycle()
        val bleRadarEnabled by viewModel.bleRadarEnabled.collectAsStateWithLifecycle()
        val allowRemoteClusterExecution by
          viewModel.allowRemoteClusterExecution.collectAsStateWithLifecycle()

        val serverProjects by viewModel.serverProjects.collectAsStateWithLifecycle()
        val virtualServers by viewModel.virtualServers.collectAsStateWithLifecycle()
        val automationBots by viewModel.automationBots.collectAsStateWithLifecycle()
        val serverLogs by viewModel.serverLogs.collectAsStateWithLifecycle()
        val clusterOverview by viewModel.clusterOverview.collectAsStateWithLifecycle()
        val selectedServerSubTab by viewModel.selectedServerSubTab.collectAsStateWithLifecycle()
        val selectedServerProjectId by viewModel.selectedServerProjectId.collectAsStateWithLifecycle()
        val terminalSubDir by viewModel.terminalSubDir.collectAsStateWithLifecycle()
        val terminalHistory by viewModel.terminalHistory.collectAsStateWithLifecycle()
        val aiMessages by viewModel.aiMessages.collectAsStateWithLifecycle()
        val aiAutoExecuteTerminal by viewModel.aiAutoExecuteTerminal.collectAsStateWithLifecycle()
        val localLlmState by viewModel.localLlmState.collectAsStateWithLifecycle()
        val lastRunnerResult by viewModel.lastRunnerResult.collectAsStateWithLifecycle()
        val lastClusterTaskResult by viewModel.lastClusterTaskResult.collectAsStateWithLifecycle()

        val availability by viewModel.availability.collectAsStateWithLifecycle()
        val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
        val activePeerSessions by viewModel.activePeerSessions.collectAsStateWithLifecycle()
        val reconnectStatus by viewModel.reconnectStatus.collectAsStateWithLifecycle()
        val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
        val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
        val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
        val bleRadarActive by viewModel.bleRadarActive.collectAsStateWithLifecycle()
        val bleRadarNodes by viewModel.bleRadarNodes.collectAsStateWithLifecycle()
        val conversations by viewModel.conversations.collectAsStateWithLifecycle()
        val totalUnreadCount by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
        val contacts by viewModel.contacts.collectAsStateWithLifecycle()
        val filteredContacts by viewModel.filteredContacts.collectAsStateWithLifecycle()
        val contactSearchQuery by viewModel.contactSearchQuery.collectAsStateWithLifecycle()
        val pairingQrUri by viewModel.pairingQrUri.collectAsStateWithLifecycle()

        val isRecordingVoice by viewModel.isRecordingVoice.collectAsStateWithLifecycle()
        val playingVoiceMessageId by viewModel.playingVoiceMessageId.collectAsStateWithLifecycle()

        val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
        val selectedBlueNetSubTab by viewModel.selectedBlueNetSubTab.collectAsStateWithLifecycle()
        val showSettings by viewModel.showSettings.collectAsStateWithLifecycle()
        val showRemoteControl by viewModel.showRemoteControl.collectAsStateWithLifecycle()
        val remoteControlState by viewModel.remoteControlState.collectAsStateWithLifecycle()
        val showBridge by viewModel.showBridge.collectAsStateWithLifecycle()
        val showModulesHub by viewModel.showModulesHub.collectAsStateWithLifecycle()
        val showQuickShare by viewModel.showQuickShare.collectAsStateWithLifecycle()
        val pinnedModuleIds by viewModel.pinnedModuleIds.collectAsStateWithLifecycle()
        val bridgeUiState by viewModel.bridgeUiState.collectAsStateWithLifecycle()
        val termsAccepted by viewModel.termsAccepted.collectAsStateWithLifecycle()
        val coverageShareEnabled by viewModel.coverageShareEnabled.collectAsStateWithLifecycle()
        val coverageEndpointUrl by viewModel.coverageEndpointUrl.collectAsStateWithLifecycle()
        val walkieState by viewModel.walkieState.collectAsStateWithLifecycle()
        val callState by viewModel.callState.collectAsStateWithLifecycle()
        val nearbyShareState by viewModel.nearbyShareState.collectAsStateWithLifecycle()
        val coverageState by viewModel.coverageState.collectAsStateWithLifecycle()
        val totalQueuedMessagesCount by viewModel.totalQueuedMessagesCount.collectAsStateWithLifecycle()
        val allFileTransfers by viewModel.fileTransfers.collectAsStateWithLifecycle()
        val activeChatPeer by viewModel.activeChatPeer.collectAsStateWithLifecycle()
        val activeMessages by viewModel.activeMessages.collectAsStateWithLifecycle()
        val activePeerTransfers by viewModel.activePeerTransfers.collectAsStateWithLifecycle()
        val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
        val activePeerContact by viewModel.activePeerContact.collectAsStateWithLifecycle()

        val nodes by viewModel.nodes.collectAsStateWithLifecycle()
        val filteredPublications by viewModel.filteredPublications.collectAsStateWithLifecycle()
        val selectedRoomFilter by viewModel.selectedRoomFilter.collectAsStateWithLifecycle()
        val availableRooms by viewModel.availableRooms.collectAsStateWithLifecycle()
        val webPages by viewModel.webPages.collectAsStateWithLifecycle()
        val meshPacketCount by viewModel.meshPacketCount.collectAsStateWithLifecycle()
        val currentBlueWebDomain by viewModel.currentBlueWebDomain.collectAsStateWithLifecycle()
        val blueWebReloadNonce by viewModel.blueWebReloadNonce.collectAsStateWithLifecycle()
        val blueSearchQuery by viewModel.blueSearchQuery.collectAsStateWithLifecycle()
        val blueSearchResults by viewModel.blueSearchResults.collectAsStateWithLifecycle()

        val snackbarHostState = remember { SnackbarHostState() }
        val uiScope = rememberCoroutineScope()

        var pendingPhotoTargetAddress by remember { mutableStateOf<String?>(null) }
        var sendPhotoToActiveChat by remember { mutableStateOf(false) }
        var showMultiRecipientDialog by remember { mutableStateOf(false) }
        var pendingMultiRecipientTargets by remember { mutableStateOf<List<ContactEntity>>(emptyList()) }
        var showQrScannerDialog by remember { mutableStateOf(false) }
        var hasCameraPermission by remember {
          mutableStateOf(BluetoothPermissions.hasCameraPermission(this))
        }
        var pendingHtmlImageCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
        var pendingAudioAction by remember { mutableStateOf<(() -> Unit)?>(null) }
        var pendingCameraAction by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

        LaunchedEffect(Unit) {
          viewModel.events.collect { message -> snackbarHostState.showSnackbar(message) }
        }

        val notificationPermissionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
          ) {}

        LaunchedEffect(Unit) {
          if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
              !BlueChatNotifications.canPostNotifications(this@MainActivity)
          ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          }
        }

        val recordAudioPermissionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
          ) { granted ->
            val action = pendingAudioAction
            pendingAudioAction = null
            if (granted) {
              action?.invoke()
            } else {
              uiScope.launch {
                snackbarHostState.showSnackbar("Permiso de micrófono necesario para audio.")
              }
            }
          }

        val locationPermissionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
          ) {
            viewModel.startForegroundLocation()
            viewModel.refreshCoverageAndBroadcast()
          }

        val wifiDirectPermissionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
          ) {
            viewModel.startWifiDirectDiscovery()
          }

        val wifiDirectFileLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.sendFileWifiDirect(uri)
            }
          }

        val quickShareFileLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.nearbyShareManager.launchQuickShareChooser(
                this@MainActivity,
                uri,
                contentResolver.getType(uri) ?: "*/*",
              )
            }
          }

        val cameraPermissionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
          ) { granted ->
            hasCameraPermission = granted
            val action = pendingCameraAction
            pendingCameraAction = null
            if (action != null) {
              action.invoke(granted)
            } else if (!granted) {
              uiScope.launch {
                snackbarHostState.showSnackbar(
                  "Sin permiso de cámara. Puedes elegir una imagen QR desde galería."
                )
              }
            }
          }

        val qrImagePickerLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
          ) { uri ->
            if (uri != null) {
              uiScope.launch {
                val decoded =
                  withContext(Dispatchers.IO) {
                    decodeBitmapFromUri(uri, maxSidePx = 1024)?.let { bmp ->
                      try {
                        QrCodeHelper.decodeQrFromBitmap(bmp)
                      } finally {
                        bmp.recycle()
                      }
                    }
                  }
                if (decoded.isNullOrBlank()) {
                  snackbarHostState.showSnackbar("No se detectó un código QR válido en la imagen.")
                } else {
                  viewModel
                    .importPairingQr(decoded, connectIfMacValid = true)
                    .onSuccess { showQrScannerDialog = false }
                    .onFailure { err ->
                      snackbarHostState.showSnackbar(err.message ?: "QR inválido.")
                    }
                }
              }
            }
          }

        val htmlImagePickerLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
          ) { uri ->
            val callback = pendingHtmlImageCallback
            pendingHtmlImageCallback = null
            if (uri != null && callback != null) {
              uiScope.launch {
                val base64Tag =
                  withContext(Dispatchers.IO) {
                    decodeBitmapFromUri(uri, maxSidePx = 360)?.let { bmp ->
                      try {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 65, out)
                        val bytes = out.toByteArray()
                        if (bytes.size <= 45_000) {
                          val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                          "<img src=\"data:image/jpeg;base64,$b64\" alt=\"Imagen BlueWeb\" style=\"max-width:100%;border-radius:10px;margin:8px 0;\"/>"
                        } else null
                      } finally {
                        bmp.recycle()
                      }
                    }
                  }
                if (base64Tag != null) {
                  callback(base64Tag)
                } else {
                  snackbarHostState.showSnackbar("La imagen elegida supera el tamaño compacto BlueWeb.")
                }
              }
            }
          }

        val backupExportLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
          ) { uri ->
            if (uri != null) {
              viewModel.exportBackup(uri)
            }
          }

        val backupImportLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.importBackup(uri)
            }
          }

        var pendingExportServerProject by remember { mutableStateOf<ServerProjectEntity?>(null) }

        val serverZipImportLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.importServerZip(uri)
            }
          }

        val serverZipExportLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/zip")
          ) { uri ->
            val proj = pendingExportServerProject
            pendingExportServerProject = null
            if (uri != null && proj != null) {
              viewModel.exportServerProjectZip(proj, uri)
            }
          }

        val localLlmImportLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.importLocalLlmUri(uri)
            }
          }

        val mediaProjectionLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
          ) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
              viewModel.startLocalScreenProjection(res.resultCode, data)
            } else {
              uiScope.launch {
                snackbarHostState.showSnackbar("Permiso de captura de pantalla cancelado.")
              }
            }
          }

        val remoteSafTreeLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree()
          ) { uri ->
            if (uri != null) {
              viewModel.authorizeLocalSafFolder(uri)
            }
          }

        val remoteSafFilePickerLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              viewModel.sendRemotePickedSafFile(uri)
            }
          }

        val photoPickerLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
          ) { uri ->
            if (uri != null) {
              if (sendPhotoToActiveChat) {
                viewModel.sendFileToActivePeer(uri)
              } else {
                val targetAddress = pendingPhotoTargetAddress
                if (targetAddress == null) {
                  viewModel.updateProfileAvatar(uri)
                } else {
                  viewModel.updateContactAvatar(targetAddress, uri)
                }
              }
            }
            sendPhotoToActiveChat = false
            pendingPhotoTargetAddress = null
          }

        val documentPickerLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
          ) { uri ->
            if (uri != null) {
              val multiTargets = pendingMultiRecipientTargets
              if (multiTargets.isNotEmpty()) {
                viewModel.sendFileToMultipleContacts(uri, multiTargets)
              } else {
                viewModel.sendFileToActivePeer(uri)
              }
            }
            pendingMultiRecipientTargets = emptyList()
          }

        val permissionsLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
          ) {
            viewModel.refreshBluetoothState()
          }

        val enableBluetoothLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
          ) {
            viewModel.refreshBluetoothState()
          }

        val discoverableLauncher =
          rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
          ) {
            viewModel.startWaitingForConnection()
          }

        val requestPermissionsAction = {
          permissionsLauncher.launch(BluetoothPermissions.requiredPermissions())
        }

        val enableBluetoothAction = {
          val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
          enableBluetoothLauncher.launch(intent)
        }

        val waitConnectionAction = {
          if (BluetoothPermissions.hasAllRequiredPermissions(this)) {
            val discoverableIntent =
              Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
              }
            discoverableLauncher.launch(discoverableIntent)
          } else {
            requestPermissionsAction()
          }
        }

        val launchPhotoPickerForProfile = {
          sendPhotoToActiveChat = false
          pendingPhotoTargetAddress = null
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
          )
        }

        val launchPhotoPickerForContact: (String) -> Unit = { address ->
          sendPhotoToActiveChat = false
          pendingPhotoTargetAddress = address
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
          )
        }

        val launchPhotoPickerForChat = {
          sendPhotoToActiveChat = true
          pendingPhotoTargetAddress = null
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
          )
        }

        val launchDocumentPickerForChat = {
          pendingMultiRecipientTargets = emptyList()
          documentPickerLauncher.launch(arrayOf("application/pdf", "text/*", "image/*", "*/*"))
        }

        val startVoiceAction = {
          if (BluetoothPermissions.hasRecordAudioPermission(this)) {
            viewModel.startVoiceRecording()
          } else {
            pendingAudioAction = { viewModel.startVoiceRecording() }
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
          }
          Unit
        }

        fun startCallWithPermissions(addr: String, name: String, isVideo: Boolean) {
          if (!BluetoothPermissions.hasRecordAudioPermission(this)) {
            pendingAudioAction = { startCallWithPermissions(addr, name, isVideo) }
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
          } else if (isVideo && !BluetoothPermissions.hasCameraPermission(this)) {
            pendingCameraAction = { granted ->
              if (granted) {
                viewModel.startCall(addr, name, true)
              } else {
                uiScope.launch {
                  snackbarHostState.showSnackbar("Permiso de cámara necesario para videollamada.")
                }
              }
            }
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
          } else {
            viewModel.startCall(addr, name, isVideo)
          }
        }

        fun acceptCallWithPermissions(isVideoCall: Boolean) {
          if (!BluetoothPermissions.hasRecordAudioPermission(this)) {
            pendingAudioAction = { acceptCallWithPermissions(isVideoCall) }
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
          } else if (isVideoCall && !BluetoothPermissions.hasCameraPermission(this)) {
            pendingCameraAction = { _ ->
              viewModel.acceptCall()
            }
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
          } else {
            viewModel.acceptCall()
          }
        }

        val openQrScannerAction = {
          hasCameraPermission = BluetoothPermissions.hasCameraPermission(this)
          showQrScannerDialog = true
        }

        val appModuleSpecs =
          remember(
            activePeerSessions.size,
            remoteControlState.grantedByRemote.size,
            remoteControlState.grantedToRemote.size,
            remoteControlState.targetPeerName,
            bridgeUiState.mode,
            bridgeUiState.pendingJoinRequests.size,
            bridgeUiState.counters.nearbyDevicesCount,
            bleRadarActive,
            bleRadarNodes.size,
            virtualServers.size,
            contacts.size,
            filteredPublications.size,
            localLlmState.isModelReady,
          ) {
            AppModuleRegistry.buildModules(
              AppModuleSnapshot(
                activePeerCount = activePeerSessions.size,
                remoteControlActive =
                  remoteControlState.grantedByRemote.isNotEmpty() ||
                    remoteControlState.grantedToRemote.isNotEmpty(),
                remotePeerName = remoteControlState.targetPeerName,
                bridgeModeLabel = bridgeUiState.mode.labelEs,
                bridgePendingRequestsCount = bridgeUiState.pendingJoinRequests.size,
                bridgeActiveNodesCount = bridgeUiState.counters.nearbyDevicesCount,
                bleRadarActive = bleRadarActive,
                bleRadarNodesCount = bleRadarNodes.size,
                serversCount = virtualServers.size,
                contactsCount = contacts.size,
                meshPostsCount = filteredPublications.size,
                localAiLoaded = localLlmState.isModelReady,
              )
            )
          }

        val openModuleAction: (AppModuleId) -> Unit = { moduleId ->
          viewModel.closeModulesHub()
          when (moduleId) {
            AppModuleId.REMOTE_CONTROL -> viewModel.openRemoteControl()
            AppModuleId.BRIDGE -> viewModel.openBridge()
            AppModuleId.BLE_RADAR -> viewModel.selectTab(MainTab.HOME)
            AppModuleId.BLUENET -> {
              viewModel.selectTab(MainTab.BLUENET)
              viewModel.selectBlueNetSubTab(BlueNetSubTab.POSTS)
            }
            AppModuleId.BLUEWEB -> {
              viewModel.selectTab(MainTab.BLUENET)
              viewModel.selectBlueNetSubTab(BlueNetSubTab.BLUEWEB)
            }
            AppModuleId.SERVER -> {
              viewModel.selectTab(MainTab.SERVER)
              viewModel.selectServerSubTab(BlueServerSubTab.SERVERS)
            }
            AppModuleId.TERMINAL -> {
              viewModel.selectTab(MainTab.SERVER)
              viewModel.selectServerSubTab(BlueServerSubTab.TERMINAL)
            }
            AppModuleId.LOCAL_AI -> {
              viewModel.selectTab(MainTab.SERVER)
              viewModel.selectServerSubTab(BlueServerSubTab.AI)
            }
            AppModuleId.CONTACTS -> viewModel.selectTab(MainTab.CONTACTS)
            AppModuleId.PROFILE -> viewModel.selectTab(MainTab.PROFILE)
            AppModuleId.SETTINGS -> viewModel.openSettings()
          }
        }

        if (!termsAccepted) {
          TermsAgreementScreen(onAccept = viewModel::acceptTerms)
          return@BlueChatTheme
        }

        val destinationKey =
          when {
            activeChatPeer != null -> "chat"
            showBridge -> "bridge"
            showRemoteControl -> "remote_control"
            showQuickShare -> "quick_share"
            showModulesHub -> "modules_hub"
            showSettings -> "settings"
            else -> "tabs"
          }

        Box(modifier = Modifier.fillMaxSize()) {
          AnimatedContent(
            targetState = destinationKey,
          transitionSpec = {
            if (targetState != "tabs") {
              (slideInHorizontally { it / 3 } + fadeIn()).togetherWith(
                slideOutHorizontally { -it / 4 } + fadeOut()
              )
            } else {
              (slideInHorizontally { -it / 3 } + fadeIn()).togetherWith(
                slideOutHorizontally { it / 4 } + fadeOut()
              )
            }
          },
          label = "rootTransition",
        ) { destination ->
          when (destination) {
            "chat" -> {
              val peer = activeChatPeer
              if (peer != null) {
                val resolvedPeerName =
                  activePeerContact?.displayName?.takeIf { it.isNotBlank() }
                    ?: activeConversation?.peerName
                    ?: peer.name
                val peerSession = activePeerSessions.firstOrNull { it.address == peer.address }
                val effectiveConnectionState =
                  if (peerSession != null) {
                    ConnectionState.Connected(
                      peerAddress = peerSession.address,
                      peerName = resolvedPeerName,
                      peerNodeId = peerSession.nodeId,
                      isEncrypted = peerSession.isEncrypted,
                      isVerified = peerSession.isVerified,
                    )
                  } else {
                    connectionState
                  }

                ChatScreen(
                  peerAddress = peer.address,
                  peerName = resolvedPeerName,
                  peerAvatarPath = activePeerContact?.avatarPath,
                  peerColorIndex = activePeerContact?.avatarColorIndex ?: 0,
                  isSavedContact = activePeerContact != null,
                  messages = activeMessages,
                  connectionState = effectiveConnectionState,
                  reconnectStatus = reconnectStatus,
                  autoFlushEnabled = autoFlushQueueOnReconnect,
                  snackbarHostState = snackbarHostState,
                  onBack = viewModel::closeChat,
                  onSendMessage = { text -> viewModel.sendMessage(text) },
                  onRetryMessage = viewModel::retryMessage,
                  onFlushQueued = { viewModel.flushQueuedMessages(peer.address) },
                  onDeleteMessage = viewModel::deleteMessage,
                  onSaveAsContact = {
                    viewModel.saveOrUpdateContact(peer.address, resolvedPeerName)
                    uiScope.launch {
                      snackbarHostState.showSnackbar("$resolvedPeerName guardado en contactos")
                    }
                  },
                  onDisconnect = { viewModel.disconnectPeer(peer.address) },
                  onReconnect = { viewModel.reconnectToPeer(peer.address, resolvedPeerName) },
                  onCancelAutoReconnect = viewModel::cancelAutoReconnect,
                  onWaitConnection = waitConnectionAction,
                  peerTransfers = activePeerTransfers,
                  isEncryptedSession = peerSession?.isEncrypted == true,
                  onPickPhotoToSend = launchPhotoPickerForChat,
                  onPickDocumentToSend = launchDocumentPickerForChat,
                  onOpenMultiRecipientPicker = { showMultiRecipientDialog = true },
                  onCancelFileTransfer = viewModel::cancelFileTransfer,
                  onRetryFileTransfer = viewModel::retryOrResumeFileTransfer,
                  onSendReplyMessage = { text, replyId, replyPreview ->
                    viewModel.sendMessage(text, replyId, replyPreview)
                  },
                  onTogglePinMessage = viewModel::togglePinMessage,
                  isRecordingVoice = isRecordingVoice,
                  playingVoiceMessageId = playingVoiceMessageId,
                  onStartVoiceRecording = startVoiceAction,
                  onStopAndSendVoiceRecording = viewModel::stopAndSendVoiceRecording,
                  onCancelVoiceRecording = viewModel::cancelVoiceRecording,
                  onTogglePlayVoiceNote = viewModel::togglePlayVoiceNote,
                )
              }
            }
            "settings" -> {
              SettingsScreen(
                autoReconnectEnabled = autoReconnectEnabled,
                autoFlushQueueOnReconnect = autoFlushQueueOnReconnect,
                availability = availability,
                connectionState = connectionState,
                localAdapterName = viewModel.getLocalAdapterName(),
                contactsCount = contacts.size,
                conversationsCount = conversations.size,
                onBack = viewModel::closeSettings,
                onToggleAutoReconnect = viewModel::setAutoReconnectEnabled,
                onToggleAutoFlushQueue = viewModel::setAutoFlushQueueOnReconnect,
                onRequestPermissions = requestPermissionsAction,
                onDisconnect = viewModel::disconnect,
                onClearAllHistory = viewModel::clearAllHistory,
                meshSyncEnabled = meshSyncEnabled,
                requireEncryptedLinks = requireEncryptedLinks,
                meshMaxHops = meshMaxHops,
                meshPacketCount = meshPacketCount,
                onToggleMeshSync = viewModel::setMeshSyncEnabled,
                onToggleRequireEncryption = viewModel::setRequireEncryptedLinks,
                onChangeMeshMaxHops = viewModel::setMeshMaxHops,
                onClearMeshCache = viewModel::clearMeshCache,
                foregroundServiceEnabled = foregroundServiceEnabled,
                bleRadarEnabled = bleRadarEnabled,
                onToggleForegroundService = viewModel::setForegroundServiceEnabled,
                onToggleBleRadar = viewModel::setBleRadarEnabled,
                onExportBackup = {
                  val fileName = "bluechat_backup_${System.currentTimeMillis() / 1000L}.json"
                  backupExportLauncher.launch(fileName)
                },
                onImportBackup = {
                  backupImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                allowRemoteClusterExecution = allowRemoteClusterExecution,
                onToggleAllowRemoteCluster = viewModel::setAllowRemoteClusterExecution,
              )
            }
            "remote_control" -> {
              RemoteControlScreen(
                state = remoteControlState,
                availability = availability,
                isDiscovering = isDiscovering,
                activePeers = activePeerSessions,
                pairedDevices = pairedDevices,
                discoveredDevices = discoveredDevices,
                transfers = allFileTransfers,
                snackbarHostState = snackbarHostState,
                onBack = viewModel::closeRemoteControl,
                onSelectSubTab = viewModel::selectRemoteSubTab,
                onStartDiscovery = viewModel::startDiscovery,
                onStopDiscovery = viewModel::stopDiscovery,
                onStartWaiting = waitConnectionAction,
                onConnectDevice = viewModel::connectToDevice,
                onDisconnectPeer = viewModel::disconnectPeer,
                onSelectTargetPeer = viewModel::selectRemoteTargetPeer,
                onToggleRequestedCapability = viewModel::toggleRemoteCapability,
                onRequestRemoteSession = viewModel::requestRemoteSession,
                onRevokeLocalCapability = viewModel::revokeRemoteCapability,
                onStopAllRemote = viewModel::stopAllRemoteControl,
                onStartScreenShare = {
                  val mpm = getSystemService(MediaProjectionManager::class.java)
                  if (mpm != null) {
                    mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
                  }
                },
                onStopScreenShare = viewModel::stopLocalScreenProjection,
                onSendRemoteInput = viewModel::sendRemoteInput,
                onPickAuthorizedSafFolder = { remoteSafTreeLauncher.launch(null) },
                onSendPickedSafFile = { remoteSafFilePickerLauncher.launch(arrayOf("*/*")) },
                onBrowseRemoteSaf = viewModel::requestRemoteSafBrowse,
                onPullRemoteSafFile = viewModel::requestPullRemoteSafFile,
                onChangeDuplicatePolicy = viewModel::setSafDuplicatePolicy,
                onPauseTransfer = viewModel::pauseFileTransfer,
                onResumeTransfer = viewModel::retryOrResumeFileTransfer,
                onCancelTransfer = viewModel::cancelFileTransfer,
                onRefreshCameras = viewModel::requestRemoteCameraList,
                onSelectLens = viewModel::selectRemoteCameraLens,
                onCapturePhoto = viewModel::requestRemoteCameraCapture,
                onRequestDeviceInfo = viewModel::requestRemoteDeviceInfo,
                onUpdateDeviceInfoPolicy = viewModel::updateRemoteDeviceInfoPolicy,
              )
            }
            "bridge" -> {
              BluetoothBridgeScreen(
                state = bridgeUiState,
                availability = availability,
                snackbarHostState = snackbarHostState,
                onBack = viewModel::closeBridge,
                onChangeMode = viewModel::setBridgeMode,
                onRespondJoinRequest = viewModel::respondToBridgeJoinRequest,
                onRevokeAuthorizedPeer = viewModel::revokeBridgeAuthorizedPeer,
                onClearAuthorizedPeers = viewModel::clearAllBridgeAuthorizedPeers,
                onRequestBridgeParticipation = viewModel::requestBridgeParticipation,
                onPreviewRoute = viewModel::previewBridgeRoute,
                onGetUnauthorizedManualBridges = viewModel::getUnauthorizedManualBridges,
                onSendMessage = viewModel::sendBridgeEncryptedMessage,
                onRefreshTopology = viewModel::refreshBridgeTopology,
                onGoToBluetoothScan = {
                  viewModel.closeBridge()
                  viewModel.selectTab(MainTab.HOME)
                },
              )
            }
            "quick_share" -> {
              QuickShareScreen(
                state = nearbyShareState,
                onStartDiscovery = {
                  if (BluetoothPermissions.hasWifiDirectPermission(this@MainActivity)) {
                    viewModel.startWifiDirectDiscovery()
                  } else {
                    wifiDirectPermissionLauncher.launch(BluetoothPermissions.wifiDirectPermissions())
                  }
                },
                onConnectPeer = viewModel::connectWifiDirectPeer,
                onDisconnectGroup = viewModel::disconnectWifiDirectGroup,
                onSendWifiDirectFile = { wifiDirectFileLauncher.launch(arrayOf("*/*")) },
                onLaunchQuickShare = { quickShareFileLauncher.launch(arrayOf("*/*")) },
                onBack = viewModel::closeQuickShare,
              )
            }
            "modules_hub" -> {
              ModulesHubScreen(
                modules = appModuleSpecs,
                pinnedIds = pinnedModuleIds,
                onTogglePin = viewModel::togglePinModule,
                onOpenModule = openModuleAction,
                onBack = viewModel::closeModulesHub,
              )
            }
            else -> {
              BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 720.dp
                Row(modifier = Modifier.fillMaxSize()) {
                  if (useNavigationRail) {
                    BlueChatNavigationRail(
                      selectedTab = selectedTab,
                      totalUnreadCount = totalUnreadCount,
                      onSelectTab = viewModel::selectTab,
                    )
                  }

                  Scaffold(
                    containerColor = MidnightBackground,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                      if (!useNavigationRail) {
                        BlueChatBottomBar(
                          selectedTab = selectedTab,
                          totalUnreadCount = totalUnreadCount,
                          onSelectTab = viewModel::selectTab,
                        )
                      }
                    },
                  ) { innerPadding ->
                    when (selectedTab) {
                      MainTab.HOME -> {
                        HomeScreen(
                          userName = userName,
                          profileAvatarPath = profileAvatarPath,
                          profileColorIndex = profileColorIndex,
                          availability = availability,
                          connectionState = connectionState,
                          reconnectStatus = reconnectStatus,
                          isDiscovering = isDiscovering,
                          pairedDevices = pairedDevices,
                          discoveredDevices = discoveredDevices,
                          conversations = conversations,
                          contacts = contacts,
                          queuedMessagesCount = totalQueuedMessagesCount,
                          onFlushAllQueued = viewModel::flushAllQueuedMessages,
                          onOpenProfile = { viewModel.selectTab(MainTab.PROFILE) },
                          onRequestPermissions = requestPermissionsAction,
                          onEnableBluetooth = enableBluetoothAction,
                          onStartDiscovery = viewModel::startDiscovery,
                          onStopDiscovery = viewModel::stopDiscovery,
                          onStartWaiting = waitConnectionAction,
                          onStopWaiting = viewModel::stopWaitingForConnection,
                          onConnectDevice = { device ->
                            viewModel.connectToDevice(device.address, device.name)
                          },
                          onSaveDeviceAsContact = { device ->
                            viewModel.saveOrUpdateContact(device.address, device.name)
                            uiScope.launch {
                              snackbarHostState.showSnackbar("${device.name} guardado en contactos")
                            }
                          },
                          onRetryReconnectNow = viewModel::reconnectToPeer,
                          onCancelAutoReconnect = viewModel::cancelAutoReconnect,
                          onOpenChat = viewModel::openChat,
                          onDisconnect = viewModel::disconnect,
                          onDeleteConversation = viewModel::deleteConversation,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.MAP -> {
                        MapCoverageScreen(
                          coverageState = coverageState,
                          bridgeNodes = bridgeUiState.nodes,
                          coverageShareEnabled = coverageShareEnabled,
                          coverageEndpointUrl = coverageEndpointUrl,
                          onToggleCoverageShare = viewModel::setCoverageShareEnabled,
                          onUpdateEndpointUrl = viewModel::setCoverageEndpointUrl,
                          onRequestLocationPermission = {
                            locationPermissionLauncher.launch(BluetoothPermissions.locationPermissions())
                          },
                          onRefresh = {
                            if (BluetoothPermissions.hasLocationPermission(this@MainActivity)) {
                              viewModel.startForegroundLocation()
                            }
                            viewModel.refreshCoverageAndBroadcast()
                          },
                          onOpenBridge = viewModel::openBridge,
                          onCloudAuthChanged = viewModel::refreshCloudAuthState,
                          onRemovePublishedPin = viewModel::removeCoveragePinFromWorldMap,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.CALLS -> {
                        CallsAndWalkieScreen(
                          walkieState = walkieState,
                          callState = callState,
                          activePeers = activePeerSessions,
                          onSelectWalkieChannel = viewModel::selectWalkieChannel,
                          onStartPushToTalk = {
                            if (BluetoothPermissions.hasRecordAudioPermission(this@MainActivity)) {
                              viewModel.startWalkieTalkie()
                            } else {
                              pendingAudioAction = {
                                uiScope.launch {
                                  snackbarHostState.showSnackbar(
                                    "Micrófono listo: mantén presionado para hablar."
                                  )
                                }
                              }
                              recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                          },
                          onStopPushToTalk = viewModel::stopWalkieTalkie,
                          onStartCall = { addr, name, isVideo ->
                            startCallWithPermissions(addr, name, isVideo)
                          },
                          onAcceptCall = {
                            acceptCallWithPermissions(callState.isVideo)
                          },
                          onRejectCall = viewModel::rejectCall,
                          onHangupCall = viewModel::hangupCall,
                          onToggleMute = viewModel::toggleCallMute,
                          onToggleCamera = {
                            if (!callState.isCameraEnabled && !BluetoothPermissions.hasCameraPermission(this@MainActivity)) {
                              pendingCameraAction = { granted ->
                                if (granted) {
                                  viewModel.toggleCallCamera()
                                } else {
                                  uiScope.launch {
                                    snackbarHostState.showSnackbar("Permiso de cámara denegado.")
                                  }
                                }
                              }
                              cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            } else {
                              viewModel.toggleCallCamera()
                            }
                          },
                          onSwitchCamera = viewModel::switchCallCamera,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.TOOLS -> {
                        ToolsDirectoryScreen(
                          queuedMessagesCount = totalQueuedMessagesCount,
                          bridgeModeLabel = bridgeUiState.mode.labelEs,
                          activePeersCount = activePeerSessions.size,
                          onFlushQueue = viewModel::flushAllQueuedMessages,
                          onOpenQuickShare = viewModel::openQuickShare,
                          onOpenBlueNet = {
                            viewModel.selectTab(MainTab.BLUENET)
                            viewModel.selectBlueNetSubTab(BlueNetSubTab.POSTS)
                          },
                          onOpenBridge = viewModel::openBridge,
                          onOpenRemoteControl = viewModel::openRemoteControl,
                          onOpenServer = {
                            viewModel.selectTab(MainTab.SERVER)
                            viewModel.selectServerSubTab(BlueServerSubTab.SERVERS)
                          },
                          onOpenLocalAi = {
                            viewModel.selectTab(MainTab.SERVER)
                            viewModel.selectServerSubTab(BlueServerSubTab.AI)
                          },
                          onOpenContacts = { viewModel.selectTab(MainTab.CONTACTS) },
                          onOpenProfile = { viewModel.selectTab(MainTab.PROFILE) },
                          onOpenSettings = viewModel::openSettings,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.BLUENET -> {
                        BackHandler { viewModel.selectTab(MainTab.TOOLS) }
                        BlueNetScreen(
                          selectedSubTab = selectedBlueNetSubTab,
                          nodeShortFingerprint = viewModel.nodeShortFingerprint,
                          activePeerSessions = activePeerSessions,
                          nodes = nodes,
                          publications = filteredPublications,
                          webPages = webPages,
                          meshPacketCount = meshPacketCount,
                          currentBlueWebDomain = currentBlueWebDomain,
                          blueWebReloadNonce = blueWebReloadNonce,
                          searchQuery = blueSearchQuery,
                          searchResults = blueSearchResults,
                          meshRepository = viewModel.blueNetRepository,
                          onSelectSubTab = viewModel::selectBlueNetSubTab,
                          onSyncMeshNow = viewModel::syncMeshNow,
                          onPublishPost = { title, body, cat ->
                            viewModel.publishPost(title, body, cat)
                          },
                          onDeletePost = viewModel::deletePublication,
                          onNavigateBlueWeb = viewModel::navigateBlueWeb,
                          onPublishWebPage = viewModel::publishWebPage,
                          onSearchQueryChange = viewModel::updateBlueSearchQuery,
                          onOpenSearchResult = viewModel::openSearchResult,
                          onConnectNode = viewModel::connectToDevice,
                          onDisconnectPeer = viewModel::disconnectPeer,
                          selectedRoomFilter = selectedRoomFilter,
                          availableRooms = availableRooms,
                          onSelectRoomFilter = viewModel::selectRoomFilter,
                          onPublishPostInRoom = { title, body, cat, room, isSos ->
                            viewModel.publishPost(title, body, cat, room, isSos)
                          },
                          onSendQuickSos = viewModel::sendQuickSos,
                          onDeleteWebPage = viewModel::deleteWebPage,
                          onPickHtmlImageBase64 = { callback ->
                            pendingHtmlImageCallback = callback
                            htmlImagePickerLauncher.launch(
                              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                          },
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.SERVER -> {
                        BackHandler { viewModel.selectTab(MainTab.TOOLS) }
                        ServerScreen(
                          selectedSubTab = selectedServerSubTab,
                          projects = serverProjects,
                          servers = virtualServers,
                          bots = automationBots,
                          logs = serverLogs,
                          clusterOverview = clusterOverview,
                          activePeers = activePeerSessions,
                          terminalHistory = terminalHistory,
                          aiMessages = aiMessages,
                          aiAutoExecuteTerminal = aiAutoExecuteTerminal,
                          localLlmState = localLlmState,
                          selectedProjectId = selectedServerProjectId,
                          currentSubDir = terminalSubDir,
                          lastRunnerResult = lastRunnerResult,
                          lastClusterTaskResult = lastClusterTaskResult,
                          serverCoordinator = viewModel.serverCoordinator,
                          onSelectSubTab = viewModel::selectServerSubTab,
                          onSelectProject = viewModel::selectServerProject,
                          onCreateProject = viewModel::createServerProject,
                          onImportZipProject = {
                            serverZipImportLauncher.launch(
                              arrayOf("application/zip", "application/x-zip-compressed", "*/*")
                            )
                          },
                          onExportProjectZip = { proj ->
                            pendingExportServerProject = proj
                            serverZipExportLauncher.launch("${proj.slug}.zip")
                          },
                          onSendProjectZipBluetooth = viewModel::sendServerProjectViaBluetooth,
                          onDeleteProject = viewModel::deleteServerProject,
                          onCreateServer = viewModel::createVirtualServer,
                          onToggleServer = viewModel::toggleVirtualServer,
                          onToggleServerRemote = viewModel::toggleVirtualServerRemote,
                          onDeleteServer = viewModel::deleteVirtualServer,
                          onRunTerminalCommand = viewModel::runTerminalCommand,
                          onClearTerminal = viewModel::clearTerminal,
                          onSendAiPrompt = viewModel::sendAiPrompt,
                          onToggleAiAutoExecute = viewModel::toggleAiAutoExecute,
                          onRunAiSuggestedCommand = viewModel::runAiSuggestedCommand,
                          onClearAiChat = viewModel::clearAiChat,
                          onSelectLlmOption = viewModel::selectLocalLlmOption,
                          onToggleLlmPreferGpu = viewModel::setLocalLlmPreferGpu,
                          onDownloadLlmModel = viewModel::downloadSelectedLocalLlm,
                          onCancelLlmDownload = viewModel::cancelLocalLlmDownload,
                          onImportLlmFile = {
                            localLlmImportLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                          },
                          onLoadLlmFile = viewModel::loadLocalLlm,
                          onUnloadLlm = viewModel::unloadLocalLlm,
                          onDeleteLlmFile = viewModel::deleteLocalLlm,
                          onRunProjectFile = viewModel::runProjectFile,
                          onCreateNewProjectFile = viewModel::createNewProjectFile,
                          onCreateBot = viewModel::createAutomationBot,
                          onToggleBot = viewModel::toggleAutomationBot,
                          onRunBotNow = viewModel::runAutomationBotNow,
                          onDeleteBot = viewModel::deleteAutomationBot,
                          onElectLeader = viewModel::electClusterLeader,
                          onTransferLeader = viewModel::transferClusterLeader,
                          onSyncProjectsToCluster = viewModel::syncClusterProjects,
                          onDispatchClusterTask = viewModel::dispatchClusterTask,
                          onCallVirtualApi = viewModel::callVirtualApi,
                          onClearLogs = viewModel::clearServerLogs,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.CONTACTS -> {
                        BackHandler { viewModel.selectTab(MainTab.TOOLS) }
                        ContactsScreen(
                          contacts = filteredContacts,
                          searchQuery = contactSearchQuery,
                          connectionState = connectionState,
                          pairedDevices = pairedDevices,
                          discoveredDevices = discoveredDevices,
                          onSearchQueryChange = viewModel::updateContactSearchQuery,
                          onOpenChat = viewModel::openChatFromContact,
                          onSaveContact = viewModel::saveOrUpdateContact,
                          onPickContactPhoto = launchPhotoPickerForContact,
                          onRemoveContactPhoto = viewModel::clearContactAvatar,
                          onDeleteContact = viewModel::deleteContact,
                          onStartBluetoothDiscovery = {
                            viewModel.selectTab(MainTab.HOME)
                            viewModel.startDiscovery()
                          },
                          onScanQrContact = openQrScannerAction,
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                      MainTab.PROFILE -> {
                        BackHandler { viewModel.selectTab(MainTab.TOOLS) }
                        ProfileScreen(
                          userName = userName,
                          avatarPath = profileAvatarPath,
                          colorIndex = profileColorIndex,
                          internalUserId = viewModel.internalUserId,
                          localAdapterName = viewModel.getLocalAdapterName(),
                          contactsCount = contacts.size,
                          conversationsCount = conversations.size,
                          onUpdateUserName = viewModel::updateUserName,
                          onPickProfilePhoto = launchPhotoPickerForProfile,
                          onClearProfilePhoto = viewModel::clearProfileAvatar,
                          onSelectColorIndex = viewModel::setProfileColorIndex,
                          onOpenSettings = viewModel::openSettings,
                          nodeShortFingerprint = viewModel.nodeShortFingerprint,
                          pairingQrUri = pairingQrUri,
                          onScanQrPairing = openQrScannerAction,
                          onQrCopied = {
                            uiScope.launch {
                              snackbarHostState.showSnackbar("Enlace BlueNet copiado al portapapeles.")
                            }
                          },
                          modifier = Modifier.padding(innerPadding),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }

        if (showMultiRecipientDialog) {
          MultiRecipientPickerDialog(
            contacts = contacts,
            onDismiss = { showMultiRecipientDialog = false },
            onConfirm = { chosen ->
              showMultiRecipientDialog = false
              if (chosen.isNotEmpty()) {
                pendingMultiRecipientTargets = chosen
                documentPickerLauncher.launch(arrayOf("*/*"))
              }
            },
          )
        }

        if (showQrScannerDialog) {
          QrPairingScannerDialog(
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = {
              pendingCameraAction = null
              cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onPickQrImageFromGallery = {
              qrImagePickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            onDecodeUri = { raw, connectImmediately ->
              viewModel.importPairingQr(raw, connectIfMacValid = connectImmediately)
            },
            onDismiss = { showQrScannerDialog = false },
          )
        }

        remoteControlState.pendingIncomingRequest?.let { pendingReq ->
          RemoteControlConsentDialog(
            request = pendingReq,
            onRespond = { accepted, granted ->
              if (
                accepted &&
                  com.example.remotecontrol.RemoteCapability.CAMERA in granted &&
                  !BluetoothPermissions.hasCameraPermission(this@MainActivity)
              ) {
                pendingCameraAction = null
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
              }
              viewModel.respondToRemoteConsent(accepted, granted)
            },
          )
        }

        if (callState.phase == CallPhase.INCOMING_RINGING && selectedTab != MainTab.CALLS) {
          AlertDialog(
            onDismissRequest = viewModel::rejectCall,
            containerColor = MidnightSurfaceHigh,
            title = {
              Text(if (callState.isVideo) "Videollamada entrante" else "Llamada entrante")
            },
            text = { Text("${callState.peerName} te está llamando por Bluetooth.") },
            confirmButton = {
              Button(
                onClick = {
                  viewModel.selectTab(MainTab.CALLS)
                  acceptCallWithPermissions(callState.isVideo)
                },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
              ) {
                Text("Contestar", color = Color.White)
              }
            },
            dismissButton = {
              TextButton(onClick = viewModel::rejectCall) {
                Text("Rechazar", color = TextSecondary)
              }
            },
          )
        }

        val pointer = remoteControlState.localPointerVisual
        var showPointer by remember(pointer?.timestampMs) { mutableStateOf(pointer != null) }
        LaunchedEffect(pointer?.timestampMs) {
          if (pointer != null) {
            showPointer = true
            kotlinx.coroutines.delay(2_200L)
            showPointer = false
          }
        }
        if (pointer != null && showPointer) {
          BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val xDp = maxWidth * pointer.xNorm.coerceIn(0.05f, 0.92f)
            val yDp = maxHeight * pointer.yNorm.coerceIn(0.08f, 0.92f)
            Surface(
              color = CyanAccent.copy(alpha = 0.28f),
              shape = androidx.compose.foundation.shape.CircleShape,
              border = androidx.compose.foundation.BorderStroke(2.dp, CyanAccent),
              modifier = Modifier.offset(x = xDp - 18.dp, y = yDp - 18.dp).size(36.dp),
            ) {}
          }
        }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleNotificationIntent(intent)
  }

  private fun handleNotificationIntent(intent: Intent?) {
    val peerAddress = intent?.getStringExtra(BlueChatNotifications.EXTRA_PEER_ADDRESS)
    if (!peerAddress.isNullOrBlank()) {
      viewModel.openChat(peerAddress, peerAddress)
      return
    }
    if (intent?.getBooleanExtra(BlueChatNotifications.EXTRA_OPEN_BRIDGE, false) == true) {
      viewModel.closeChat()
      viewModel.openBridge()
      return
    }
    if (intent?.getStringExtra(BlueChatNotifications.EXTRA_OPEN_TAB) == "bluenet") {
      viewModel.closeChat()
      viewModel.selectTab(MainTab.BLUENET)
      viewModel.selectBlueNetSubTab(BlueNetSubTab.POSTS)
    }
  }

  private fun decodeBitmapFromUri(uri: Uri, maxSidePx: Int): Bitmap? {
    return runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      var sample = 1
      while (bounds.outWidth / sample > maxSidePx || bounds.outHeight / sample > maxSidePx) {
        sample *= 2
      }
      val opts = BitmapFactory.Options().apply { inSampleSize = sample }
      contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
  }

  override fun onResume() {
    super.onResume()
    viewModel.refreshBluetoothState()
    viewModel.setRemoteCameraForeground(true)
  }

  override fun onPause() {
    viewModel.setRemoteCameraForeground(false)
    super.onPause()
  }
}

@Composable
private fun MultiRecipientPickerDialog(
  contacts: List<ContactEntity>,
  onDismiss: () -> Unit,
  onConfirm: (List<ContactEntity>) -> Unit,
) {
  val selectedAddresses = remember { mutableStateListOf<String>() }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = { Text("Enviar archivo a varios") },
    text = {
      if (contacts.isEmpty()) {
        Text(
          text = "Agrega contactos primero para seleccionar múltiples destinatarios.",
          color = TextSecondary,
        )
      } else {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          contacts.forEach { contact ->
            val checked = contact.address in selectedAddresses
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = checked,
                onCheckedChange = { isChecked ->
                  if (isChecked) selectedAddresses.add(contact.address)
                  else selectedAddresses.remove(contact.address)
                },
              )
              Column {
                Text(contact.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                  contact.address,
                  style = MaterialTheme.typography.labelSmall,
                  color = TextSecondary,
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(contacts.filter { it.address in selectedAddresses }) },
        enabled = selectedAddresses.isNotEmpty(),
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) {
        Text("Elegir archivo", color = Color.White)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}

@Composable
private fun BlueChatBottomBar(
  selectedTab: MainTab,
  totalUnreadCount: Int,
  onSelectTab: (MainTab) -> Unit,
) {
  val toolsSelected =
    selectedTab in setOf(MainTab.TOOLS, MainTab.BLUENET, MainTab.SERVER, MainTab.CONTACTS, MainTab.PROFILE)

  Column {
    HorizontalDivider(thickness = 0.8.dp, color = MidnightOutlineSubtle)
    NavigationBar(
      containerColor = MidnightSurface,
      tonalElevation = 0.dp,
      modifier = Modifier.testTag("bottom_navigation_bar"),
    ) {
      NavigationBarItem(
        selected = selectedTab == MainTab.HOME,
        onClick = { onSelectTab(MainTab.HOME) },
        icon = {
          BadgedBox(
            badge = {
              if (totalUnreadCount > 0) {
                Badge(containerColor = ElectricBlue, contentColor = Color.White) {
                  Text(totalUnreadCount.coerceAtMost(99).toString())
                }
              }
            }
          ) {
            Icon(
              imageVector =
                if (selectedTab == MainTab.HOME) Icons.Rounded.ChatBubble
                else Icons.Outlined.ChatBubbleOutline,
              contentDescription = "Chats",
            )
          }
        },
        label = { Text("Chats", style = MaterialTheme.typography.labelSmall) },
        colors = blueChatNavBarColors(),
        modifier = Modifier.testTag("nav_tab_home"),
      )

      NavigationBarItem(
        selected = selectedTab == MainTab.MAP,
        onClick = { onSelectTab(MainTab.MAP) },
        icon = {
          Icon(
            imageVector =
              if (selectedTab == MainTab.MAP) Icons.Rounded.Map else Icons.Outlined.Map,
            contentDescription = "Mapa",
          )
        },
        label = { Text("Mapa", style = MaterialTheme.typography.labelSmall) },
        colors = blueChatNavBarColors(),
        modifier = Modifier.testTag("nav_tab_map"),
      )

      NavigationBarItem(
        selected = selectedTab == MainTab.CALLS,
        onClick = { onSelectTab(MainTab.CALLS) },
        icon = {
          Icon(
            imageVector =
              if (selectedTab == MainTab.CALLS) Icons.Rounded.Call else Icons.Outlined.Call,
            contentDescription = "Llamar",
          )
        },
        label = { Text("Llamar", style = MaterialTheme.typography.labelSmall) },
        colors = blueChatNavBarColors(),
        modifier = Modifier.testTag("nav_tab_calls"),
      )

      NavigationBarItem(
        selected = toolsSelected,
        onClick = { onSelectTab(MainTab.TOOLS) },
        icon = {
          Icon(
            imageVector =
              if (toolsSelected) Icons.Rounded.Apps else Icons.Outlined.Apps,
            contentDescription = "Todo",
          )
        },
        label = { Text("Todo", style = MaterialTheme.typography.labelSmall) },
        colors = blueChatNavBarColors(),
        modifier = Modifier.testTag("nav_tab_tools"),
      )
    }
  }
}

@Composable
private fun blueChatNavBarColors() =
  NavigationBarItemDefaults.colors(
    selectedIconColor = ElectricBlueBright,
    selectedTextColor = ElectricBlueBright,
    indicatorColor = ElectricBlueContainer,
    unselectedIconColor = TextMuted,
    unselectedTextColor = TextMuted,
  )

@Composable
private fun BlueChatNavigationRail(
  selectedTab: MainTab,
  totalUnreadCount: Int,
  onSelectTab: (MainTab) -> Unit,
) {
  val toolsSelected =
    selectedTab in setOf(MainTab.TOOLS, MainTab.BLUENET, MainTab.SERVER, MainTab.CONTACTS, MainTab.PROFILE)

  Row {
    NavigationRail(containerColor = MidnightSurface) {
      NavigationRailItem(
        selected = selectedTab == MainTab.HOME,
        onClick = { onSelectTab(MainTab.HOME) },
        icon = {
          BadgedBox(
            badge = {
              if (totalUnreadCount > 0) {
                Badge(containerColor = ElectricBlue, contentColor = Color.White) {
                  Text(totalUnreadCount.coerceAtMost(99).toString())
                }
              }
            }
          ) {
            Icon(
              imageVector =
                if (selectedTab == MainTab.HOME) Icons.Rounded.ChatBubble
                else Icons.Outlined.ChatBubbleOutline,
              contentDescription = "Chats",
            )
          }
        },
        label = { Text("Chats") },
        colors = blueChatNavRailColors(),
      )

      NavigationRailItem(
        selected = selectedTab == MainTab.MAP,
        onClick = { onSelectTab(MainTab.MAP) },
        icon = {
          Icon(
            imageVector =
              if (selectedTab == MainTab.MAP) Icons.Rounded.Map else Icons.Outlined.Map,
            contentDescription = "Mapa",
          )
        },
        label = { Text("Mapa") },
        colors = blueChatNavRailColors(),
      )

      NavigationRailItem(
        selected = selectedTab == MainTab.CALLS,
        onClick = { onSelectTab(MainTab.CALLS) },
        icon = {
          Icon(
            imageVector =
              if (selectedTab == MainTab.CALLS) Icons.Rounded.Call else Icons.Outlined.Call,
            contentDescription = "Llamar",
          )
        },
        label = { Text("Llamar") },
        colors = blueChatNavRailColors(),
      )

      NavigationRailItem(
        selected = toolsSelected,
        onClick = { onSelectTab(MainTab.TOOLS) },
        icon = {
          Icon(
            imageVector =
              if (toolsSelected) Icons.Rounded.Apps else Icons.Outlined.Apps,
            contentDescription = "Todo",
          )
        },
        label = { Text("Todo") },
        colors = blueChatNavRailColors(),
      )
    }
    VerticalDivider(thickness = 0.8.dp, color = MidnightOutlineSubtle)
  }
}

@Composable
private fun blueChatNavRailColors() =
  NavigationRailItemDefaults.colors(
    selectedIconColor = ElectricBlueBright,
    selectedTextColor = ElectricBlueBright,
    indicatorColor = ElectricBlueContainer,
    unselectedIconColor = TextMuted,
    unselectedTextColor = TextMuted,
  )
