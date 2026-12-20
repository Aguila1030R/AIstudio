package com.example.ui

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.bluenet.BlueNetMeshRepository
import com.example.bluenet.BlueSearchEngine
import com.example.bluenet.BlueSearchResult
import com.example.bluenet.SearchResultKind
import com.example.blueserver.AiChatMessage
import com.example.blueserver.AiLiveContext
import com.example.blueserver.AppControlHooks
import com.example.blueserver.BlueServerCoordinator
import com.example.blueserver.ClusterOverviewUi
import com.example.blueserver.LocalLlmUiState
import com.example.blueserver.ScriptExecutionResult
import com.example.blueserver.TerminalCommandOutput
import com.example.blueserver.VirtualHttpRequest
import com.example.blueserver.VirtualHttpResponse
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BleRadarNodeUi
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothChatManager
import com.example.bluetooth.BluetoothDeviceUi
import com.example.bluetooth.ConnectionState
import com.example.bluetooth.ReconnectStatus
import com.example.bridge.BluetoothBridgeCoordinator
import com.example.bridge.BridgeMode
import com.example.bridge.BridgeNodeInfo
import com.example.bridge.BridgeRoutePreview
import com.example.bridge.BridgeUiState
import com.example.data.local.AudioVoiceHelper
import com.example.data.local.AutomationBotEntity
import com.example.data.local.BlueNetDao
import com.example.data.local.BotTriggerType
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.FileTransferEntity
import com.example.data.local.MessageEntity
import com.example.data.local.NodeEntity
import com.example.data.local.PublicationEntity
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerProjectEntity
import com.example.data.local.ServerRuntimeType
import com.example.data.local.VirtualServerEntity
import com.example.data.local.WebPageEntity
import com.example.data.repository.ChatRepository
import com.example.remotecontrol.RemoteCapability
import com.example.remotecontrol.RemoteControlCoordinator
import com.example.remotecontrol.RemoteControlUiState
import com.example.remotecontrol.RemoteDeviceInfoFieldPolicy
import com.example.remotecontrol.RemoteRole
import com.example.remotecontrol.RemoteSafDuplicatePolicy
import com.example.remotecontrol.RemoteSubTab
import com.example.security.BlueNetPairingPayload
import com.example.security.NodeIdentityManager
import com.example.security.QrCodeHelper
import com.example.ui.modules.AppModuleId
import com.example.ui.modules.AppModuleRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

import com.example.comms.CallManager
import com.example.comms.CallUiState
import com.example.comms.LocationCoverageTracker
import com.example.comms.LocationCoverageUiState
import com.example.comms.NearbyShareManager
import com.example.comms.NearbyShareUiState
import com.example.comms.WalkieTalkieEngine
import com.example.comms.WalkieTalkieUiState

enum class MainTab {
  HOME,
  MAP,
  CALLS,
  TOOLS,
  BLUENET,
  SERVER,
  CONTACTS,
  PROFILE,
}

enum class BlueNetSubTab {
  POSTS,
  BLUEWEB,
  SEARCH,
  NODES,
}

enum class BlueServerSubTab {
  SERVERS,
  TERMINAL,
  RUNNER,
  PREVIEW,
  CLUSTER,
  AI,
}

data class ActiveChatPeer(
  val address: String,
  val name: String,
)

@OptIn(ExperimentalCoroutinesApi::class)
class BlueChatViewModel(
  private val app: Application,
  private val repository: ChatRepository,
  val blueNetRepository: BlueNetMeshRepository,
  private val blueNetDao: BlueNetDao,
  private val searchEngine: BlueSearchEngine,
  private val identityManager: NodeIdentityManager,
  private val bluetoothManager: BluetoothChatManager,
  val serverCoordinator: BlueServerCoordinator,
  val remoteControlCoordinator: RemoteControlCoordinator,
  val bridgeCoordinator: BluetoothBridgeCoordinator,
  val walkieTalkieEngine: WalkieTalkieEngine,
  val callManager: CallManager,
  val nearbyShareManager: NearbyShareManager,
  val locationCoverageTracker: LocationCoverageTracker,
) : ViewModel() {

  private val audioVoiceHelper = AudioVoiceHelper(app.applicationContext)

  val userName: StateFlow<String> = repository.userName
  val profileAvatarPath: StateFlow<String?> = repository.profileAvatarPath
  val profileColorIndex: StateFlow<Int> = repository.profileColorIndex
  val internalUserId: String = repository.internalUserId
  val nodeId: String = identityManager.nodeId
  val nodeShortFingerprint: String = identityManager.shortFingerprint

  val autoReconnectEnabled: StateFlow<Boolean> = repository.autoReconnectEnabled
  val autoFlushQueueOnReconnect: StateFlow<Boolean> = repository.autoFlushQueueOnReconnect
  val meshSyncEnabled: StateFlow<Boolean> = repository.meshSyncEnabled
  val requireEncryptedLinks: StateFlow<Boolean> = repository.requireEncryptedLinks
  val meshMaxHops: StateFlow<Int> = repository.meshMaxHops
  val foregroundServiceEnabled: StateFlow<Boolean> = repository.foregroundServiceEnabled
  val bleRadarEnabled: StateFlow<Boolean> = repository.bleRadarEnabled
  val allowRemoteClusterExecution: StateFlow<Boolean> = repository.allowRemoteClusterExecution
  val termsAccepted: StateFlow<Boolean> = repository.termsAccepted
  val coverageShareEnabled: StateFlow<Boolean> = repository.coverageShareEnabled
  val coverageEndpointUrl: StateFlow<String> = repository.coverageEndpointUrl
  val walkieState: StateFlow<WalkieTalkieUiState> = walkieTalkieEngine.uiState
  val callState: StateFlow<CallUiState> = callManager.uiState
  val nearbyShareState: StateFlow<NearbyShareUiState> = nearbyShareManager.uiState
  val coverageState: StateFlow<LocationCoverageUiState> = locationCoverageTracker.uiState

  val serverProjects: StateFlow<List<ServerProjectEntity>> =
    serverCoordinator.projects.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )
  val virtualServers: StateFlow<List<VirtualServerEntity>> =
    serverCoordinator.servers.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )
  val automationBots: StateFlow<List<AutomationBotEntity>> =
    serverCoordinator.bots.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )
  val serverLogs: StateFlow<List<ServerLogEntity>> =
    serverCoordinator.logs.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )
  val clusterOverview: StateFlow<ClusterOverviewUi> = serverCoordinator.clusterOverview

  private val _selectedServerSubTab = MutableStateFlow(BlueServerSubTab.SERVERS)
  val selectedServerSubTab: StateFlow<BlueServerSubTab> = _selectedServerSubTab.asStateFlow()

  private val _selectedServerProjectId = MutableStateFlow<String?>(null)
  val selectedServerProjectId: StateFlow<String?> = _selectedServerProjectId.asStateFlow()

  private val _terminalSubDir = MutableStateFlow("")
  val terminalSubDir: StateFlow<String> = _terminalSubDir.asStateFlow()

  private val _terminalHistory = MutableStateFlow<List<TerminalCommandOutput>>(emptyList())
  val terminalHistory: StateFlow<List<TerminalCommandOutput>> = _terminalHistory.asStateFlow()

  private val _aiMessages =
    MutableStateFlow(listOf(serverCoordinator.localAiEngine.buildWelcomeMessage()))
  val aiMessages: StateFlow<List<AiChatMessage>> = _aiMessages.asStateFlow()

  private val _aiAutoExecuteTerminal = MutableStateFlow(true)
  val aiAutoExecuteTerminal: StateFlow<Boolean> = _aiAutoExecuteTerminal.asStateFlow()

  val localLlmState: StateFlow<LocalLlmUiState> = serverCoordinator.liteRtAgent.uiState
  val remoteControlState: StateFlow<RemoteControlUiState> = remoteControlCoordinator.uiState
  val bridgeUiState: StateFlow<BridgeUiState> = bridgeCoordinator.uiState

  private val _lastRunnerResult = MutableStateFlow<ScriptExecutionResult?>(null)
  val lastRunnerResult: StateFlow<ScriptExecutionResult?> = _lastRunnerResult.asStateFlow()

  private val _lastClusterTaskResult =
    MutableStateFlow<com.example.bluetooth.BlueChatPacket.ClusterTaskResult?>(null)
  val lastClusterTaskResult: StateFlow<com.example.bluetooth.BlueChatPacket.ClusterTaskResult?> =
    _lastClusterTaskResult.asStateFlow()

  val availability: StateFlow<BluetoothAvailability> = bluetoothManager.availability
  val connectionState: StateFlow<ConnectionState> = bluetoothManager.connectionState
  val activePeerSessions: StateFlow<List<ActivePeerUi>> = bluetoothManager.activePeerSessions
  val reconnectStatus: StateFlow<ReconnectStatus?> = bluetoothManager.reconnectStatus
  val isDiscovering: StateFlow<Boolean> = bluetoothManager.isDiscovering
  val pairedDevices: StateFlow<List<BluetoothDeviceUi>> = bluetoothManager.pairedDevices
  val discoveredDevices: StateFlow<List<BluetoothDeviceUi>> = bluetoothManager.discoveredDevices
  val bleRadarActive: StateFlow<Boolean> = bluetoothManager.bleRadarActive
  val bleRadarNodes: StateFlow<List<BleRadarNodeUi>> = bluetoothManager.bleRadarNodes

  val isRecordingVoice: StateFlow<Boolean> = audioVoiceHelper.isRecording
  val playingVoiceMessageId: StateFlow<String?> = audioVoiceHelper.playingMessageId

  private val _uiEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
  val events = merge(bluetoothManager.events, bridgeCoordinator.events, _uiEvents)

  val pairingQrUri: StateFlow<String> =
    userName
      .map { name ->
        QrCodeHelper.buildPairingUri(
          nodeId = identityManager.nodeId,
          displayName = name,
          publicKeyBase64 = identityManager.publicKeyBase64,
          bluetoothAddress = bluetoothManager.getLocalAdapterAddress(),
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue =
          QrCodeHelper.buildPairingUri(
            nodeId = identityManager.nodeId,
            displayName = userName.value,
            publicKeyBase64 = identityManager.publicKeyBase64,
            bluetoothAddress = bluetoothManager.getLocalAdapterAddress(),
          ),
      )

  val conversations: StateFlow<List<ConversationEntity>> =
    repository.conversations.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  val totalUnreadCount: StateFlow<Int> =
    repository.totalUnreadCount.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = 0,
    )

  val totalQueuedMessagesCount: StateFlow<Int> =
    repository.totalQueuedMessagesCount.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = 0,
    )

  val contacts: StateFlow<List<ContactEntity>> =
    repository.contacts.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  val nodes: StateFlow<List<NodeEntity>> =
    blueNetRepository.nodes.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  val publications: StateFlow<List<PublicationEntity>> =
    blueNetRepository.publications.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  private val _selectedRoomFilter = MutableStateFlow(ALL_ROOMS_FILTER)
  val selectedRoomFilter: StateFlow<String> = _selectedRoomFilter.asStateFlow()

  val availableRooms: StateFlow<List<String>> =
    publications
      .map { list ->
        val base = linkedSetOf(ALL_ROOMS_FILTER, "#general", "#comunidad", "#soporte", "#sos")
        list.forEach { post ->
          if (post.roomTag.isNotBlank()) base.add(post.roomTag)
        }
        base.toList()
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = listOf(ALL_ROOMS_FILTER, "#general", "#comunidad", "#soporte", "#sos"),
      )

  val filteredPublications: StateFlow<List<PublicationEntity>> =
    combine(publications, _selectedRoomFilter) { list, room ->
        if (room == ALL_ROOMS_FILTER) list
        else list.filter { it.roomTag.equals(room, ignoreCase = true) }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
      )

  val webPages: StateFlow<List<WebPageEntity>> =
    blueNetRepository.webPages.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  val meshPacketCount: StateFlow<Int> =
    blueNetRepository.meshPacketCount.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = 0,
    )

  val fileTransfers: StateFlow<List<FileTransferEntity>> =
    blueNetRepository.fileTransfers.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = emptyList(),
    )

  private val _contactSearchQuery = MutableStateFlow("")
  val contactSearchQuery: StateFlow<String> = _contactSearchQuery.asStateFlow()

  val filteredContacts: StateFlow<List<ContactEntity>> =
    combine(contacts, _contactSearchQuery) { list, query ->
        val trimmed = query.trim()
        if (trimmed.isEmpty()) list
        else
          list.filter {
            it.displayName.contains(trimmed, ignoreCase = true) ||
              it.address.contains(trimmed, ignoreCase = true)
          }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
      )

  private val _selectedTab = MutableStateFlow(MainTab.HOME)
  val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

  private val _selectedBlueNetSubTab = MutableStateFlow(BlueNetSubTab.POSTS)
  val selectedBlueNetSubTab: StateFlow<BlueNetSubTab> = _selectedBlueNetSubTab.asStateFlow()

  private val _currentBlueWebDomain = MutableStateFlow(BlueNetMeshRepository.DOMAIN_INICIO)
  val currentBlueWebDomain: StateFlow<String> = _currentBlueWebDomain.asStateFlow()

  private val _blueWebReloadNonce = MutableStateFlow(0)
  val blueWebReloadNonce: StateFlow<Int> = _blueWebReloadNonce.asStateFlow()

  private val _blueSearchQuery = MutableStateFlow("")
  val blueSearchQuery: StateFlow<String> = _blueSearchQuery.asStateFlow()

  private val _blueSearchResults = MutableStateFlow<List<BlueSearchResult>>(emptyList())
  val blueSearchResults: StateFlow<List<BlueSearchResult>> = _blueSearchResults.asStateFlow()

  private val _showSettings = MutableStateFlow(false)
  val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

  private val _showRemoteControl = MutableStateFlow(false)
  val showRemoteControl: StateFlow<Boolean> = _showRemoteControl.asStateFlow()

  private val _showBridge = MutableStateFlow(false)
  val showBridge: StateFlow<Boolean> = _showBridge.asStateFlow()

  private val _showModulesHub = MutableStateFlow(false)
  val showModulesHub: StateFlow<Boolean> = _showModulesHub.asStateFlow()

  private val _showQuickShare = MutableStateFlow(false)
  val showQuickShare: StateFlow<Boolean> = _showQuickShare.asStateFlow()

  private val hubPrefs by lazy {
    app.getSharedPreferences("bluechat_hub_prefs", android.content.Context.MODE_PRIVATE)
  }
  private val _pinnedModuleIds = MutableStateFlow(loadPinnedModuleIds())
  val pinnedModuleIds: StateFlow<Set<AppModuleId>> = _pinnedModuleIds.asStateFlow()

  private val _activeChatPeer = MutableStateFlow<ActiveChatPeer?>(null)
  val activeChatPeer: StateFlow<ActiveChatPeer?> = _activeChatPeer.asStateFlow()

  val activeMessages: StateFlow<List<MessageEntity>> =
    _activeChatPeer
      .flatMapLatest { peer ->
        if (peer == null) flowOf(emptyList()) else repository.observeMessages(peer.address)
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
      )

  val activePeerTransfers: StateFlow<List<FileTransferEntity>> =
    _activeChatPeer
      .flatMapLatest { peer ->
        if (peer == null) flowOf(emptyList())
        else blueNetRepository.observeFileTransfersForPeer(peer.address)
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
      )

  val activeConversation: StateFlow<ConversationEntity?> =
    _activeChatPeer
      .flatMapLatest { peer ->
        if (peer == null) flowOf(null) else repository.observeConversation(peer.address)
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
      )

  val activePeerContact: StateFlow<ContactEntity?> =
    _activeChatPeer
      .flatMapLatest { peer ->
        if (peer == null) flowOf(null) else repository.observeContact(peer.address)
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
      )

  private var autoOpenOnNextConnect = false

  init {
    viewModelScope.launch {
      connectionState.collect { state ->
        if (state is ConnectionState.Connected) {
          val currentOpen = _activeChatPeer.value
          if (autoOpenOnNextConnect || currentOpen?.address == state.peerAddress) {
            autoOpenOnNextConnect = false
            openChat(state.peerAddress, state.peerName)
          }
        }
      }
    }

    serverCoordinator.deviceController.attachAppHooks(
      AppControlHooks(
        getAppStatusSummary = {
          val peers = activePeerSessions.value
          val running =
            virtualServers.value.count {
              it.status == com.example.data.local.VirtualServerStatus.RUNNING.name
            }
          val ov = clusterOverview.value
          buildString {
            appendLine("Usuario: ${userName.value} (Node ${nodeShortFingerprint})")
            appendLine("Bluetooth: ${availability.value} | Enlaces activos: ${peers.size}")
            if (peers.isNotEmpty()) {
              appendLine("Conectado con: ${peers.joinToString { it.name }}")
            }
            appendLine(
              "Radar BLE: ${if (bleRadarActive.value) "Activo (${bleRadarNodes.value.size} nodos)" else "En espera"}"
            )
            appendLine("Contactos: ${contacts.value.size} | Paquetes BlueNet: ${meshPacketCount.value}")
            appendLine(
              "BlueServer: ${serverProjects.value.size} proyecto(s), $running/${virtualServers.value.size} servidor(es) activos"
            )
            append(
              "Clúster: Líder=${ov.leaderName} (${if (ov.isLocalLeader) "Este teléfono" else "Remoto"}, término #${ov.leaderTerm})"
            )
          }
        },
        navigateToTarget = { target ->
          val t = target.lowercase().trim()
          _showSettings.value = false
          _showModulesHub.value = false
          _showRemoteControl.value = false
          _showBridge.value = false
          _showQuickShare.value = false
          if (_activeChatPeer.value != null) closeChat()
          when {
            t in setOf("inicio", "home", "chats") -> {
              _selectedTab.value = MainTab.HOME
              "Navegado a Inicio (Chats & Bluetooth)."
            }
            t in setOf("mapa", "map", "cobertura", "ranking", "gps") -> {
              _selectedTab.value = MainTab.MAP
              "Navegado a Mapa y Cobertura."
            }
            t in setOf("llamar", "llamadas", "call", "calls", "videollamada", "video", "walkie", "walkietalkie", "ptt", "radio") -> {
              _selectedTab.value = MainTab.CALLS
              "Navegado a Llamar y Walkie-Talkie."
            }
            t in setOf("todo", "tools", "herramientas", "menu") -> {
              _selectedTab.value = MainTab.TOOLS
              "Navegado a Todo (Herramientas)."
            }
            t in setOf("puente", "bridge", "bluetooth-puente") -> {
              _showBridge.value = true
              "Bluetooth Puente abierto."
            }
            t in setOf("quickshare", "quick_share", "airdrop", "wifidirect", "wifi-direct", "compartir") -> {
              _showQuickShare.value = true
              "Quick Share / Wi-Fi Direct abierto."
            }
            t in setOf("remoto", "remote", "control-remoto") -> {
              _showRemoteControl.value = true
              "Control Remoto Bluetooth abierto."
            }
            t in setOf("bluenet", "malla", "mesh", "posts") -> {
              _selectedTab.value = MainTab.BLUENET
              _selectedBlueNetSubTab.value = BlueNetSubTab.POSTS
              "Navegado a BlueNet (Malla)."
            }
            t in setOf("blueweb", "web", "paginas") -> {
              _selectedTab.value = MainTab.BLUENET
              _selectedBlueNetSubTab.value = BlueNetSubTab.BLUEWEB
              "Navegado a BlueWeb."
            }
            t in setOf("servidor", "servidores", "server", "servers") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.SERVERS
              "Navegado a Servidor -> Servidores."
            }
            t in setOf("terminal", "consola", "sh") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.TERMINAL
              "Navegado a Servidor -> Terminal."
            }
            t in setOf("ejecutor", "editor", "bots", "runner", "python") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.RUNNER
              "Navegado a Servidor -> Ejecutor y Bots."
            }
            t in setOf("preview", "vistaprevia", "vista") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.PREVIEW
              "Navegado a Servidor -> Vista Previa."
            }
            t in setOf("cluster", "clúster", "jerarquia", "lider") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.CLUSTER
              viewModelScope.launch { serverCoordinator.refreshLocalClusterPorts() }
              "Navegado a Servidor -> Clúster Distribuido."
            }
            t in setOf("ia", "ai", "asistente", "blueai") -> {
              _selectedTab.value = MainTab.SERVER
              _selectedServerSubTab.value = BlueServerSubTab.AI
              "Navegado a Servidor -> Asistente IA."
            }
            t in setOf("contactos", "contacts") -> {
              _selectedTab.value = MainTab.CONTACTS
              "Navegado a Contactos."
            }
            t in setOf("perfil", "profile", "qr") -> {
              _selectedTab.value = MainTab.PROFILE
              "Navegado a Perfil & QR."
            }
            t in setOf("ajustes", "settings", "config", "configuracion") -> {
              _showSettings.value = true
              "Ajustes de BlueChat abiertos."
            }
            else ->
              "Destino '$target' no reconocido. Usa: inicio, mapa, llamar, walkie, todo, puente, quickshare, remoto, bluenet, web, servidores, terminal, ejecutor, preview, cluster, ia, contactos, perfil, ajustes."
          }
        },
        bluetoothCommand = { action, arg ->
          when (action.lowercase()) {
            "scan", "buscar" -> {
              startDiscovery()
              "Búsqueda Bluetooth iniciada."
            }
            "stop-scan", "stopscan", "detener-busqueda" -> {
              stopDiscovery()
              "Búsqueda Bluetooth detenida."
            }
            "wait", "listen", "esperar" -> {
              startWaitingForConnection()
              "Servidor RFCOMM en espera de conexiones entrantes."
            }
            "stop-wait", "stopwait" -> {
              stopWaitingForConnection()
              "Modo escucha detenido."
            }
            "disconnect", "desconectar" -> {
              disconnect()
              "Conexiones Bluetooth desconectadas."
            }
            "connect", "conectar" -> {
              val q = arg?.trim().orEmpty()
              if (q.isBlank()) {
                "Especifica el nombre o dirección MAC del dispositivo."
              } else {
                val allKnown = pairedDevices.value + discoveredDevices.value
                val match =
                  allKnown.firstOrNull {
                    it.address.equals(q, ignoreCase = true) ||
                      it.name.contains(q, ignoreCase = true)
                  }
                when {
                  match != null -> {
                    connectToDevice(match.address, match.name)
                    "Conectando con ${match.name} (${match.address})..."
                  }
                  BluetoothAdapter.checkBluetoothAddress(q.uppercase()) -> {
                    connectToDevice(q.uppercase(), q.uppercase())
                    "Conectando con dirección MAC ${q.uppercase()}..."
                  }
                  else -> "No se encontró '$q' en dispositivos emparejados ni descubiertos. Ejecuta 'app bt scan' primero."
                }
              }
            }
            else -> "Acción Bluetooth desconocida '$action'. Usa: scan, wait, connect <nombre|MAC>, disconnect."
          }
        },
        sendChatMessage = { target, message ->
          val cleanMsg = message.trim()
          if (cleanMsg.isBlank()) {
            "El mensaje está vacío."
          } else {
            val peerMatch =
              activePeerSessions.value.firstOrNull {
                it.address.equals(target, ignoreCase = true) ||
                  it.name.contains(target, ignoreCase = true)
              }
            val contactMatch =
              contacts.value.firstOrNull {
                it.address.equals(target, ignoreCase = true) ||
                  it.displayName.contains(target, ignoreCase = true)
              }
            val resolvedAddr =
              peerMatch?.address ?: contactMatch?.address ?: _activeChatPeer.value?.address
            val resolvedName =
              peerMatch?.name ?: contactMatch?.displayName ?: _activeChatPeer.value?.name ?: target
            if (resolvedAddr != null) {
              bluetoothManager.sendMessage(
                rawText = cleanMsg,
                targetPeerAddress = resolvedAddr,
                targetPeerName = resolvedName,
              )
              "Mensaje enviado/encolado para $resolvedName."
            } else {
              "No se encontró el contacto '$target'. Conéctate o agrega el contacto primero."
            }
          }
        },
        listContacts = {
          val list = contacts.value
          if (list.isEmpty()) "No tienes contactos guardados aún."
          else list.joinToString("\n") { "• ${it.displayName} (${it.address})" }
        },
        addContact = { address, name ->
          val cleanAddr = address.trim().uppercase()
          val cleanName = name.trim()
          if (cleanAddr.isBlank() || cleanName.isBlank()) {
            "Uso: app contact add <MAC> <Nombre>"
          } else {
            repository.saveOrUpdateContact(cleanAddr, cleanName)
            "Contacto guardado: $cleanName ($cleanAddr)"
          }
        },
        publishBlueNetPost = { title, body, isSos ->
          if (isSos) {
            sendQuickSos(body)
            "Alerta SOS enviada a la malla BlueNet (#sos)."
          } else {
            publishPost(title = title, body = body, category = "Terminal")
            "Publicación '$title' creada en BlueNet Mesh."
          }
        },
        syncAllNow = {
          syncMeshNow()
          val clusterSync = serverCoordinator.syncAllProjectsToPeers()
          "Sincronización BlueNet Mesh lanzada. $clusterSync"
        },
        openBlueWebDomain = { domain ->
          _showSettings.value = false
          if (_activeChatPeer.value != null) closeChat()
          _selectedTab.value = MainTab.BLUENET
          _selectedBlueNetSubTab.value = BlueNetSubTab.BLUEWEB
          navigateBlueWeb(domain)
          "Abriendo $domain en BlueWeb."
        },
      )
    )

    serverCoordinator.terminalEngine.attachAiBridge { prompt ->
      val liveCtx = buildAiLiveContext()
      val safeExecutor: suspend (String) -> TerminalCommandOutput = { cmd ->
        if (cmd.trim().lowercase().let { it == "ai" || it.startsWith("ai ") || it == "ia" || it.startsWith("ia ") }) {
          TerminalCommandOutput(cmd, "", "Evitando llamada recursiva a BlueAI", 1)
        } else {
          executeTerminalDirect(cmd)
        }
      }
      val neuralReply =
        if (serverCoordinator.liteRtAgent.uiState.value.isModelReady) {
          serverCoordinator.liteRtAgent.runNeuralTurnWithHands(
            userPrompt = prompt,
            context = liveCtx,
            autoExecuteTerminal = _aiAutoExecuteTerminal.value,
            terminalExecutor = safeExecutor,
          )
        } else null
      val reply =
        neuralReply
          ?: serverCoordinator.localAiEngine.processUserMessage(
            rawInput = prompt,
            context = liveCtx,
            autoExecuteTerminal = _aiAutoExecuteTerminal.value,
            terminalExecutor = safeExecutor,
          )
      buildString {
        appendLine(reply.text)
        reply.executedCommands.forEach { ex ->
          appendLine("[$ ${ex.command}]")
          if (ex.stdout.isNotBlank()) appendLine(ex.stdout)
          if (ex.stderr.isNotBlank()) appendLine("ERROR: ${ex.stderr}")
        }
        if (reply.suggestedCommands.isNotEmpty()) {
          append("Sugeridos: ${reply.suggestedCommands.joinToString(" | ")}")
        }
      }.trimEnd()
    }
  }

  override fun onCleared() {
    serverCoordinator.shutdownLocalAi()
    remoteControlCoordinator.shutdown()
    bridgeCoordinator.shutdown()
    audioVoiceHelper.release()
    super.onCleared()
  }

  fun selectTab(tab: MainTab) {
    _selectedTab.value = tab
  }

  fun selectBlueNetSubTab(subTab: BlueNetSubTab) {
    _selectedBlueNetSubTab.value = subTab
  }

  fun selectRoomFilter(room: String) {
    _selectedRoomFilter.value = room
  }

  private fun clearModalOverlays() {
    _showSettings.value = false
    _showRemoteControl.value = false
    _showBridge.value = false
    _showModulesHub.value = false
    _showQuickShare.value = false
  }

  fun openSettings() {
    clearModalOverlays()
    _showSettings.value = true
  }

  fun closeSettings() {
    _showSettings.value = false
  }

  fun openRemoteControl() {
    clearModalOverlays()
    _showRemoteControl.value = true
  }

  fun closeRemoteControl() {
    _showRemoteControl.value = false
  }

  fun openBridge() {
    clearModalOverlays()
    _showBridge.value = true
  }

  fun closeBridge() {
    _showBridge.value = false
  }

  fun openModulesHub() {
    clearModalOverlays()
    _showModulesHub.value = true
  }

  fun closeModulesHub() {
    _showModulesHub.value = false
  }

  fun openQuickShare() {
    clearModalOverlays()
    _showQuickShare.value = true
  }

  fun closeQuickShare() {
    _showQuickShare.value = false
  }

  fun acceptTerms() {
    repository.acceptTerms()
  }

  fun setCoverageShareEnabled(enabled: Boolean) {
    repository.setCoverageShareEnabled(enabled)
    locationCoverageTracker.refreshCapabilitiesAndMetrics(forceSync = enabled)
  }

  fun setCoverageEndpointUrl(url: String) {
    repository.setCoverageEndpointUrl(url)
    locationCoverageTracker.refreshCapabilitiesAndMetrics(forceSync = url.isNotBlank())
  }

  fun startForegroundLocation() {
    locationCoverageTracker.startForegroundLocationUpdates()
  }

  fun refreshCoverageAndBroadcast() {
    locationCoverageTracker.refreshCapabilitiesAndMetrics()
    locationCoverageTracker.syncGlobalNow()
    val beacon = locationCoverageTracker.buildLocalCoverageBeacon()
    bluetoothManager.broadcastCommsPacket(beacon)
  }

  fun refreshCloudAuthState() {
    locationCoverageTracker.refreshCloudAuthState()
    locationCoverageTracker.syncGlobalNow()
  }

  fun removeCoveragePinFromWorldMap() {
    locationCoverageTracker.removePublishedPinFromWorldMap()
  }

  fun flushAllQueuedMessages() {
    viewModelScope.launch {
      val queuedPeers = repository.getPeersWithQueuedMessages()
      if (queuedPeers.isEmpty()) {
        _uiEvents.tryEmit("No hay mensajes pendientes en cola.")
        return@launch
      }
      queuedPeers.forEach { addr -> bluetoothManager.flushQueuedMessagesForPeer(addr) }
      _uiEvents.tryEmit("Reintentando envío de cola para ${queuedPeers.size} chat(s)…")
    }
  }

  fun selectWalkieChannel(channel: Int) = walkieTalkieEngine.setChannel(channel)
  fun startWalkieTalkie() = walkieTalkieEngine.startTransmitting()
  fun stopWalkieTalkie() = walkieTalkieEngine.stopTransmitting()
  fun startCall(peerAddress: String, peerName: String, isVideo: Boolean) =
    callManager.startOutgoingCall(peerAddress, peerName, isVideo)
  fun acceptCall() = callManager.acceptIncomingCall()
  fun rejectCall() = callManager.rejectIncomingCall()
  fun hangupCall() = callManager.hangup()
  fun toggleCallMute() = callManager.toggleMute()
  fun toggleCallCamera() = callManager.toggleCamera()
  fun switchCallCamera() = callManager.switchCamera()
  fun startWifiDirectDiscovery() = nearbyShareManager.startDiscovery()
  fun connectWifiDirectPeer(addr: String, name: String) = nearbyShareManager.connectPeer(addr, name)
  fun disconnectWifiDirectGroup() = nearbyShareManager.disconnectGroup()
  fun sendFileWifiDirect(uri: Uri) = nearbyShareManager.sendFileOverWifiDirect(uri)

  fun togglePinModule(moduleId: AppModuleId) {
    val current = _pinnedModuleIds.value
    val next =
      when {
        moduleId in current -> {
          if (current.size <= 1) {
            _uiEvents.tryEmit("Mantén al menos 1 acceso rápido en Inicio.")
            return
          }
          current - moduleId
        }
        current.size >= 4 -> {
          _uiEvents.tryEmit("Máximo 4 accesos rápidos para mantener Inicio despejado.")
          return
        }
        else -> current + moduleId
      }
    _pinnedModuleIds.value = next
    hubPrefs.edit().putStringSet("pinned_modules", next.map { it.name }.toSet()).apply()
  }

  private fun loadPinnedModuleIds(): Set<AppModuleId> {
    val saved = hubPrefs.getStringSet("pinned_modules", null)
    if (saved.isNullOrEmpty()) return AppModuleRegistry.defaultPinnedIds
    val parsed =
      saved.mapNotNull { raw -> runCatching { AppModuleId.valueOf(raw) }.getOrNull() }.toSet()
    return if (parsed.isEmpty()) AppModuleRegistry.defaultPinnedIds else parsed.take(4).toSet()
  }

  fun refreshBluetoothState() {
    bluetoothManager.refreshStatusAndPairedDevices()
  }

  fun getLocalAdapterName(): String = bluetoothManager.getLocalAdapterName()

  fun updateUserName(name: String) {
    repository.updateUserName(name)
  }

  fun updateProfileAvatar(uri: Uri) {
    viewModelScope.launch { repository.setProfileAvatarFromUri(uri) }
  }

  fun clearProfileAvatar() {
    repository.clearProfileAvatar()
  }

  fun setProfileColorIndex(index: Int) {
    repository.setProfileColorIndex(index)
  }

  fun setAutoReconnectEnabled(enabled: Boolean) {
    repository.setAutoReconnectEnabled(enabled)
    if (!enabled) {
      bluetoothManager.cancelAutoReconnect()
    }
  }

  fun setAutoFlushQueueOnReconnect(enabled: Boolean) {
    repository.setAutoFlushQueueOnReconnect(enabled)
  }

  fun setMeshSyncEnabled(enabled: Boolean) {
    repository.setMeshSyncEnabled(enabled)
  }

  fun setRequireEncryptedLinks(enabled: Boolean) {
    repository.setRequireEncryptedLinks(enabled)
  }

  fun setMeshMaxHops(hops: Int) {
    repository.setMeshMaxHops(hops)
  }

  fun setForegroundServiceEnabled(enabled: Boolean) {
    repository.setForegroundServiceEnabled(enabled)
  }

  fun setBleRadarEnabled(enabled: Boolean) {
    repository.setBleRadarEnabled(enabled)
    bluetoothManager.syncBleRadarNow()
  }

  fun connectStrongestRadarNode() {
    autoOpenOnNextConnect = true
    bluetoothManager.connectStrongestRadarNode()
  }

  fun clearMeshCache() {
    viewModelScope.launch {
      blueNetRepository.clearMeshCache()
      _uiEvents.tryEmit("Caché Mesh vaciado.")
    }
  }

  fun updateContactSearchQuery(query: String) {
    _contactSearchQuery.value = query
  }

  fun saveOrUpdateContact(
    address: String,
    displayName: String,
    avatarColorIndex: Int? = null,
  ) {
    viewModelScope.launch {
      repository.saveOrUpdateContact(
        address = address,
        displayName = displayName,
        avatarColorIndex = avatarColorIndex,
      )
    }
  }

  fun updateContactAvatar(address: String, uri: Uri) {
    viewModelScope.launch { repository.updateContactAvatarFromUri(address, uri) }
  }

  fun clearContactAvatar(address: String) {
    viewModelScope.launch { repository.clearContactAvatar(address) }
  }

  fun deleteContact(address: String) {
    viewModelScope.launch { repository.deleteContact(address) }
  }

  fun startDiscovery() {
    bluetoothManager.startDiscovery()
  }

  fun stopDiscovery() {
    bluetoothManager.stopDiscovery()
  }

  fun startWaitingForConnection() {
    autoOpenOnNextConnect = true
    bluetoothManager.startServer()
  }

  fun stopWaitingForConnection() {
    autoOpenOnNextConnect = false
    bluetoothManager.stopListening()
  }

  fun connectToDevice(address: String, name: String) {
    autoOpenOnNextConnect = true
    bluetoothManager.connectToDevice(address, name)
  }

  fun reconnectToPeer(address: String, name: String) {
    autoOpenOnNextConnect = true
    bluetoothManager.connectToDevice(address, name)
  }

  fun cancelAutoReconnect() {
    bluetoothManager.cancelAutoReconnect()
  }

  fun disconnect() {
    bluetoothManager.disconnect()
  }

  fun disconnectPeer(address: String) {
    bluetoothManager.disconnectPeer(address)
  }

  fun syncMeshNow() {
    bluetoothManager.syncMeshWithAllPeers()
  }

  fun publishPost(
    title: String,
    body: String,
    category: String,
    roomTag: String = "#general",
    isPrioritySos: Boolean = false,
  ) {
    if (title.isBlank() || body.isBlank()) return
    viewModelScope.launch {
      blueNetRepository.publishPost(
        title = title,
        body = body,
        category = category,
        authorName = userName.value,
        roomTag = roomTag,
        isPrioritySos = isPrioritySos,
        maxHops = meshMaxHops.value,
      )
      if (isPrioritySos) {
        _uiEvents.tryEmit("Alerta SOS creada y lista para propagarse por BlueNet.")
      }
      if (activePeerSessions.value.isNotEmpty() && meshSyncEnabled.value) {
        bluetoothManager.syncMeshWithAllPeers()
      }
    }
  }

  fun sendQuickSos(message: String) {
    val clean = message.trim()
    if (clean.isEmpty()) return
    publishPost(
      title = "ALERTA SOS • ${userName.value}",
      body = clean,
      category = "SOS",
      roomTag = "#sos",
      isPrioritySos = true,
    )
  }

  fun deletePublication(id: String) {
    viewModelScope.launch { blueNetRepository.deletePublication(id) }
  }

  fun publishWebPage(
    domain: String,
    title: String,
    description: String,
    category: String,
    htmlContent: String,
    cssContent: String,
    jsContent: String,
  ) {
    if (title.isBlank() || htmlContent.isBlank()) return
    viewModelScope.launch {
      val page =
        blueNetRepository.publishWebPage(
          rawDomain = domain,
          title = title,
          description = description,
          category = category,
          htmlContent = htmlContent,
          cssContent = cssContent,
          jsContent = jsContent,
          authorName = userName.value,
          maxHops = meshMaxHops.value,
        )
      navigateBlueWeb(page.domain)
      if (activePeerSessions.value.isNotEmpty() && meshSyncEnabled.value) {
        bluetoothManager.syncMeshWithAllPeers()
      }
    }
  }

  fun deleteWebPage(domain: String) {
    viewModelScope.launch {
      val removed = blueNetRepository.deleteWebPage(domain)
      if (removed) {
        _uiEvents.tryEmit("Sitio $domain eliminado localmente.")
        if (_currentBlueWebDomain.value.equals(domain, ignoreCase = true)) {
          navigateBlueWeb(BlueNetMeshRepository.DOMAIN_INICIO)
        }
      } else {
        _uiEvents.tryEmit("Las páginas base de BlueNet no se pueden eliminar.")
      }
    }
  }

  fun navigateBlueWeb(rawDomain: String) {
    val normalized = BlueNetMeshRepository.normalizeBlueNetDomain(rawDomain)
    _currentBlueWebDomain.value = normalized
    _blueWebReloadNonce.value += 1
  }

  fun updateBlueSearchQuery(query: String) {
    _blueSearchQuery.value = query
    viewModelScope.launch {
      val connectedAddrs = activePeerSessions.value.map { it.address }.toSet()
      _blueSearchResults.value = searchEngine.search(query, connectedAddrs)
    }
  }

  fun openSearchResult(result: BlueSearchResult) {
    when (result.kind) {
      SearchResultKind.WEB_PAGE -> {
        navigateBlueWeb(result.targetRef)
        _selectedTab.value = MainTab.BLUENET
        _selectedBlueNetSubTab.value = BlueNetSubTab.BLUEWEB
      }
      SearchResultKind.PUBLICATION -> {
        _selectedTab.value = MainTab.BLUENET
        _selectedBlueNetSubTab.value = BlueNetSubTab.POSTS
      }
      SearchResultKind.FILE -> {
        val peerName =
          contacts.value.firstOrNull { it.address == result.targetRef }?.displayName
            ?: result.targetRef
        openChat(result.targetRef, peerName)
      }
      SearchResultKind.NODE -> {
        val node = nodes.value.firstOrNull { it.bluetoothAddress == result.targetRef }
        if (node != null) {
          openChat(node.bluetoothAddress, node.displayName)
        }
      }
    }
  }

  fun sendMessage(
    text: String,
    replyToMessageId: String? = null,
    replyPreviewText: String? = null,
  ) {
    val peer = _activeChatPeer.value
    bluetoothManager.sendMessage(
      rawText = text,
      targetPeerAddress = peer?.address,
      targetPeerName = peer?.name,
      replyToMessageId = replyToMessageId,
      replyPreviewText = replyPreviewText,
    )
  }

  fun togglePinMessage(message: MessageEntity) {
    bluetoothManager.togglePinMessage(message)
  }

  fun startVoiceRecording(): Boolean {
    val ok = audioVoiceHelper.startRecording()
    if (!ok) {
      _uiEvents.tryEmit("No se pudo iniciar el micrófono para grabar.")
    }
    return ok
  }

  fun stopAndSendVoiceRecording() {
    val peer = _activeChatPeer.value
    val recorded = audioVoiceHelper.stopRecording(discard = false)
    if (recorded == null) {
      _uiEvents.tryEmit("Grabación muy corta. Mantén pulsado al menos 1 segundo.")
      return
    }
    if (peer == null) {
      recorded.file.delete()
      return
    }
    val resolvedName =
      activePeerContact.value?.displayName?.takeIf { it.isNotBlank() }
        ?: activeConversation.value?.peerName
        ?: peer.name
    bluetoothManager.sendVoiceNote(
      audioFile = recorded.file,
      durationMs = recorded.durationMs,
      targetPeerAddress = peer.address,
      targetPeerName = resolvedName,
    )
  }

  fun cancelVoiceRecording() {
    audioVoiceHelper.stopRecording(discard = true)
  }

  fun togglePlayVoiceNote(messageId: String, localFilePath: String) {
    audioVoiceHelper.togglePlay(messageId, localFilePath)
  }

  fun stopVoicePlayback() {
    audioVoiceHelper.stopPlayback()
  }

  fun sendFileToActivePeer(uri: Uri) {
    val peer = _activeChatPeer.value ?: return
    val name =
      activePeerContact.value?.displayName?.takeIf { it.isNotBlank() }
        ?: activeConversation.value?.peerName
        ?: peer.name
    bluetoothManager.sendFileToTargets(uri, listOf(peer.address to name))
  }

  fun sendFileToMultipleContacts(uri: Uri, selectedContacts: List<ContactEntity>) {
    if (selectedContacts.isEmpty()) return
    val targets = selectedContacts.map { it.address to it.displayName }
    bluetoothManager.sendFileToTargets(uri, targets)
  }

  fun cancelFileTransfer(transferId: String) {
    bluetoothManager.cancelFileTransfer(transferId)
  }

  fun retryOrResumeFileTransfer(transferId: String) {
    bluetoothManager.retryOrResumeFileTransfer(transferId)
  }

  fun retryMessage(message: MessageEntity) {
    bluetoothManager.retryMessage(message)
  }

  fun flushQueuedMessages(peerAddress: String) {
    bluetoothManager.flushQueuedMessagesForPeer(peerAddress)
  }

  fun deleteMessage(message: MessageEntity) {
    viewModelScope.launch { repository.deleteMessage(message) }
  }

  fun openChat(address: String, name: String) {
    clearModalOverlays()
    _activeChatPeer.value = ActiveChatPeer(address = address, name = name)
    bluetoothManager.setActiveChatAddress(address)
  }

  fun openChatFromContact(contact: ContactEntity) {
    openChat(contact.address, contact.displayName)
  }

  fun closeChat() {
    audioVoiceHelper.stopRecording(discard = true)
    audioVoiceHelper.stopPlayback()
    _activeChatPeer.value = null
    bluetoothManager.setActiveChatAddress(null)
  }

  fun deleteConversation(address: String) {
    viewModelScope.launch {
      if (_activeChatPeer.value?.address == address) {
        closeChat()
      }
      repository.deleteConversation(address)
    }
  }

  fun clearAllHistory() {
    viewModelScope.launch {
      closeChat()
      repository.clearAllHistory()
      _uiEvents.tryEmit("Historial de conversaciones eliminado.")
    }
  }

  fun importPairingQr(
    rawUri: String,
    connectIfMacValid: Boolean = false,
  ): Result<BlueNetPairingPayload> {
    val payload =
      QrCodeHelper.parsePairingUri(rawUri)
        ?: return Result.failure(
          IllegalArgumentException("El código QR no corresponde a un nodo BlueNet válido.")
        )
    if (!payload.isCryptographicallyValid) {
      return Result.failure(
        IllegalArgumentException("Firma NodeID inválida en el código QR escaneado.")
      )
    }
    if (payload.nodeId == identityManager.nodeId) {
      return Result.failure(IllegalArgumentException("Este código QR pertenece a tu propio teléfono."))
    }

    val validMac =
      payload.bluetoothAddress.takeIf {
        it.isNotBlank() && it != "02:00:00:00:00:00" && BluetoothAdapter.checkBluetoothAddress(it)
      }

    viewModelScope.launch {
      val contactAddress = validMac ?: "QR_${payload.nodeId.take(12)}"
      blueNetRepository.recordConnectedNode(
        nodeId = payload.nodeId,
        bluetoothAddress = validMac ?: contactAddress,
        displayName = payload.displayName,
        publicKeyBase64 = payload.publicKeyBase64,
        isVerified = true,
      )
      if (validMac != null) {
        repository.saveOrUpdateContact(address = validMac, displayName = payload.displayName)
        if (connectIfMacValid) {
          connectToDevice(validMac, payload.displayName)
        } else {
          _uiEvents.tryEmit("${payload.displayName} verificado y agregado a contactos.")
        }
      } else {
        _uiEvents.tryEmit(
          "${payload.displayName} verificado por QR. Búscalo por Bluetooth para abrir enlace."
        )
      }
    }
    return Result.success(payload)
  }

  fun exportBackup(uri: Uri) {
    viewModelScope.launch {
      val res =
        repository.exportBackup(
          uri = uri,
          blueNetDao = blueNetDao,
          localNodeId = identityManager.nodeId,
        )
      res.fold(
        onSuccess = { _uiEvents.tryEmit("Copia de seguridad local exportada con SHA-256.") },
        onFailure = { err ->
          _uiEvents.tryEmit(err.message ?: "No se pudo exportar la copia de seguridad.")
        },
      )
    }
  }

  fun importBackup(uri: Uri) {
    viewModelScope.launch {
      val res = repository.importBackup(uri = uri, blueNetDao = blueNetDao)
      res.fold(
        onSuccess = { summary ->
          _uiEvents.tryEmit(
            "Respaldo restaurado: ${summary.contactsRestored} contactos, ${summary.messagesRestored} mensajes, ${summary.publicationsRestored} avisos."
          )
        },
        onFailure = { err ->
          _uiEvents.tryEmit(err.message ?: "El archivo de respaldo no es válido o fue alterado.")
        },
      )
    }
  }

  fun setAllowRemoteClusterExecution(enabled: Boolean) {
    repository.setAllowRemoteClusterExecution(enabled)
  }

  fun selectServerSubTab(tab: BlueServerSubTab) {
    _selectedServerSubTab.value = tab
    if (tab == BlueServerSubTab.CLUSTER) {
      viewModelScope.launch { serverCoordinator.refreshLocalClusterPorts() }
    }
  }

  fun selectServerProject(projectId: String) {
    _selectedServerProjectId.value = projectId
    _terminalSubDir.value = ""
  }

  fun createServerProject(name: String, runtime: ServerRuntimeType) {
    viewModelScope.launch {
      val created = serverCoordinator.createProject(name, runtime)
      _selectedServerProjectId.value = created.projectId
      _uiEvents.tryEmit("Proyecto '${created.name}' creado.")
    }
  }

  fun importServerZip(uri: Uri) {
    viewModelScope.launch {
      runCatching { serverCoordinator.importZipProject(uri, null) }
        .onSuccess { p ->
          _selectedServerProjectId.value = p.projectId
          _uiEvents.tryEmit("ZIP importado: ${p.name}")
        }
        .onFailure { err -> _uiEvents.tryEmit(err.message ?: "No se pudo importar el ZIP.") }
    }
  }

  fun exportServerProjectZip(project: ServerProjectEntity, destUri: Uri) {
    viewModelScope.launch {
      runCatching {
        val dir = serverCoordinator.sandboxManager.getProjectDir(project)
        serverCoordinator.sandboxManager.exportProjectToUri(dir, destUri)
      }
        .onSuccess { bytes -> _uiEvents.tryEmit("Proyecto exportado en ZIP (${bytes / 1024} KB).") }
        .onFailure { err -> _uiEvents.tryEmit(err.message ?: "Error al exportar ZIP.") }
    }
  }

  fun sendServerProjectViaBluetooth(project: ServerProjectEntity) {
    val peers = activePeerSessions.value
    if (peers.isEmpty()) {
      _uiEvents.tryEmit("Conecta al menos un dispositivo Bluetooth para enviar el proyecto.")
      return
    }
    viewModelScope.launch {
      runCatching {
        val dir = serverCoordinator.sandboxManager.getProjectDir(project)
        val zipBytes = serverCoordinator.sandboxManager.exportProjectToZipBytes(dir)
        val tmpZip = java.io.File(app.cacheDir, "${project.slug}.zip")
        tmpZip.writeBytes(zipBytes)
        bluetoothManager.sendFileToTargets(
          Uri.fromFile(tmpZip),
          peers.map { it.address to it.name },
        )
        serverCoordinator.syncAllProjectsToPeers()
      }
        .onSuccess { _uiEvents.tryEmit("Proyecto '${project.name}' enviado por Bluetooth.") }
        .onFailure { err -> _uiEvents.tryEmit(err.message ?: "Error al enviar proyecto ZIP.") }
    }
  }

  fun deleteServerProject(projectId: String) {
    viewModelScope.launch {
      serverCoordinator.deleteProject(projectId)
      if (_selectedServerProjectId.value == projectId) _selectedServerProjectId.value = null
    }
  }

  fun createVirtualServer(
    name: String,
    projectId: String,
    port: Int,
    alias: String,
    allowRemote: Boolean,
  ) {
    viewModelScope.launch {
      serverCoordinator
        .createServer(name, projectId, port, alias, allowRemote)
        .onSuccess { _uiEvents.tryEmit("Servidor '${it.name}' iniciado en :${it.virtualPort}.") }
        .onFailure { _uiEvents.tryEmit(it.message ?: "No se pudo crear el servidor.") }
    }
  }

  fun toggleVirtualServer(server: VirtualServerEntity) {
    viewModelScope.launch { serverCoordinator.toggleServerRunning(server) }
  }

  fun toggleVirtualServerRemote(server: VirtualServerEntity) {
    viewModelScope.launch { serverCoordinator.toggleServerRemoteAccess(server) }
  }

  fun deleteVirtualServer(serverId: String) {
    viewModelScope.launch { serverCoordinator.deleteServer(serverId) }
  }

  private suspend fun executeTerminalDirect(rawCommand: String): TerminalCommandOutput {
    val list = serverProjects.value
    val active =
      list.firstOrNull { it.projectId == _selectedServerProjectId.value } ?: list.firstOrNull()
    val out =
      serverCoordinator.terminalEngine.executeCommand(
        rawCommand = rawCommand,
        activeProject = active,
        currentSubDir = _terminalSubDir.value,
        onUpdateSubDir = { _terminalSubDir.value = it },
      )
    if (out.clearScreen) {
      _terminalHistory.value = emptyList()
    } else {
      _terminalHistory.value = (_terminalHistory.value + out).takeLast(80)
    }
    return out
  }

  private fun buildAiLiveContext(): AiLiveContext {
    val list = serverProjects.value
    val active =
      list.firstOrNull { it.projectId == _selectedServerProjectId.value } ?: list.firstOrNull()
    return AiLiveContext(
      userName = userName.value,
      bluetoothAvailability = availability.value,
      activePeers = activePeerSessions.value,
      activeProject = active,
      servers = virtualServers.value,
      clusterOverview = clusterOverview.value,
      contactsCount = contacts.value.size,
      meshPacketsCount = meshPacketCount.value,
    )
  }

  fun sendAiPrompt(rawPrompt: String) {
    val clean = rawPrompt.trim()
    if (clean.isEmpty()) return
    _aiMessages.value =
      (_aiMessages.value + AiChatMessage(isFromUser = true, text = clean)).takeLast(60)
    viewModelScope.launch {
      val liveCtx = buildAiLiveContext()
      val neuralReply =
        if (serverCoordinator.liteRtAgent.uiState.value.isModelReady) {
          serverCoordinator.liteRtAgent.runNeuralTurnWithHands(
            userPrompt = clean,
            context = liveCtx,
            autoExecuteTerminal = _aiAutoExecuteTerminal.value,
            terminalExecutor = { cmd -> executeTerminalDirect(cmd) },
          )
        } else null
      val reply =
        neuralReply
          ?: serverCoordinator.localAiEngine.processUserMessage(
            rawInput = clean,
            context = liveCtx,
            autoExecuteTerminal = _aiAutoExecuteTerminal.value,
            terminalExecutor = { cmd -> executeTerminalDirect(cmd) },
          )
      _aiMessages.value = (_aiMessages.value + reply).takeLast(60)
    }
  }

  fun selectLocalLlmOption(modelId: String) {
    serverCoordinator.liteRtAgent.selectModelOption(modelId)
  }

  fun setLocalLlmPreferGpu(preferGpu: Boolean) {
    serverCoordinator.liteRtAgent.setPreferGpu(preferGpu)
  }

  fun downloadSelectedLocalLlm() {
    serverCoordinator.liteRtAgent.startDownloadSelectedModel()
  }

  fun cancelLocalLlmDownload() {
    serverCoordinator.liteRtAgent.cancelDownload()
  }

  fun importLocalLlmUri(uri: Uri) {
    viewModelScope.launch {
      serverCoordinator.liteRtAgent
        .importModelFromUri(uri)
        .onSuccess { imported ->
          _uiEvents.tryEmit("Modelo '${imported.fileName}' importado. Cargando en RAM...")
          serverCoordinator.liteRtAgent.loadModel(imported.filePath, buildAiLiveContext())
        }
        .onFailure { err ->
          _uiEvents.tryEmit(err.message ?: "No se pudo importar el modelo .litertlm")
        }
    }
  }

  fun loadLocalLlm(filePath: String) {
    serverCoordinator.liteRtAgent.loadModel(filePath, buildAiLiveContext())
  }

  fun unloadLocalLlm() {
    serverCoordinator.liteRtAgent.unloadModel()
  }

  fun deleteLocalLlm(filePath: String) {
    serverCoordinator.liteRtAgent.deleteInstalledModel(filePath)
  }

  fun toggleAiAutoExecute(enabled: Boolean) {
    _aiAutoExecuteTerminal.value = enabled
  }

  fun runAiSuggestedCommand(command: String) {
    viewModelScope.launch {
      val out = executeTerminalDirect(command)
      val msg =
        AiChatMessage(
          isFromUser = false,
          text = "Resultado de `$command`:",
          executedCommands = listOf(out),
        )
      _aiMessages.value = (_aiMessages.value + msg).takeLast(60)
    }
  }

  fun clearAiChat() {
    serverCoordinator.liteRtAgent.resetSession(buildAiLiveContext())
    _aiMessages.value = listOf(serverCoordinator.localAiEngine.buildWelcomeMessage())
  }

  fun runTerminalCommand(rawCommand: String) {
    viewModelScope.launch { executeTerminalDirect(rawCommand) }
  }

  fun clearTerminal() {
    _terminalHistory.value = emptyList()
  }

  fun runProjectFile(project: ServerProjectEntity, fileName: String, content: String?) {
    viewModelScope.launch {
      val res = serverCoordinator.runProjectFile(project, fileName, content)
      _lastRunnerResult.value = res
    }
  }

  fun createNewProjectFile(project: ServerProjectEntity, fileName: String, content: String) {
    viewModelScope.launch {
      val res = serverCoordinator.runProjectFile(project, fileName, content)
      _lastRunnerResult.value = res
    }
  }

  fun createAutomationBot(
    projectId: String,
    name: String,
    trigger: BotTriggerType,
    filter: String,
    scriptFile: String,
    intervalSec: Int,
  ) {
    viewModelScope.launch {
      serverCoordinator.createBot(projectId, name, trigger, filter, scriptFile, intervalSec)
      _uiEvents.tryEmit("Bot '$name' creado.")
    }
  }

  fun toggleAutomationBot(bot: com.example.data.local.AutomationBotEntity) {
    viewModelScope.launch { serverCoordinator.toggleBotEnabled(bot) }
  }

  fun runAutomationBotNow(bot: com.example.data.local.AutomationBotEntity) {
    viewModelScope.launch {
      val res = serverCoordinator.botEngine.executeBot(bot)
      _lastRunnerResult.value = res
    }
  }

  fun deleteAutomationBot(botId: String) {
    viewModelScope.launch { serverCoordinator.deleteBot(botId) }
  }

  fun electClusterLeader() {
    viewModelScope.launch {
      val st = serverCoordinator.clusterCoordinator.forceElection()
      serverCoordinator.broadcastLocalHeartbeat()
      _uiEvents.tryEmit("Líder lógico: ${st.leaderName} (término #${st.leaderTerm})")
    }
  }

  fun transferClusterLeader(targetNodeId: String) {
    viewModelScope.launch {
      val msg = serverCoordinator.transferLeadershipTo(targetNodeId)
      _uiEvents.tryEmit(msg)
    }
  }

  fun syncClusterProjects() {
    viewModelScope.launch {
      val msg = serverCoordinator.syncAllProjectsToPeers()
      _uiEvents.tryEmit(msg)
    }
  }

  fun dispatchClusterTask(runtime: String, code: String, slug: String) {
    viewModelScope.launch {
      val res = serverCoordinator.dispatchClusterTask(runtime, code, slug)
      _lastClusterTaskResult.value = res
    }
  }

  suspend fun callVirtualApi(
    remoteNodeId: String?,
    port: Int,
    method: String,
    path: String,
    body: String,
  ): VirtualHttpResponse {
    return if (remoteNodeId.isNullOrBlank()) {
      serverCoordinator.httpRouter.handleRequest(VirtualHttpRequest(method, port, path, body))
    } else {
      serverCoordinator.fetchRemoteHttp(remoteNodeId, port, method, path, body)
    }
  }

  fun clearServerLogs() {
    viewModelScope.launch { serverCoordinator.clearLogs() }
  }

  // --- Remote Control Bluetooth ---
  fun selectRemoteSubTab(tab: RemoteSubTab) = remoteControlCoordinator.selectSubTab(tab)

  fun selectRemoteTargetPeer(peer: ActivePeerUi) = remoteControlCoordinator.selectTargetPeer(peer)

  fun toggleRemoteCapability(cap: RemoteCapability) =
    remoteControlCoordinator.toggleRequestedCapability(cap)

  fun requestRemoteSession(desiredRole: RemoteRole) =
    remoteControlCoordinator.requestRemoteSession(desiredRole)

  fun respondToRemoteConsent(accepted: Boolean, granted: Set<RemoteCapability>) =
    remoteControlCoordinator.respondToIncomingRequest(accepted, granted)

  fun revokeRemoteCapability(cap: RemoteCapability) =
    remoteControlCoordinator.revokeLocalCapability(cap)

  fun stopAllRemoteControl() = remoteControlCoordinator.stopAllRemote()

  fun startLocalScreenProjection(resultCode: Int, data: Intent) =
    remoteControlCoordinator.startLocalScreenProjection(resultCode, data)

  fun stopLocalScreenProjection() = remoteControlCoordinator.stopLocalScreenProjection()

  fun sendRemoteInput(
    actionType: String,
    xNorm: Float,
    yNorm: Float,
    endXNorm: Float,
    endYNorm: Float,
    payload: String,
  ) = remoteControlCoordinator.sendRemoteInput(actionType, xNorm, yNorm, endXNorm, endYNorm, payload)

  fun authorizeLocalSafFolder(uri: Uri) = remoteControlCoordinator.authorizeLocalSafFolder(uri)

  fun sendRemotePickedSafFile(uri: Uri) = remoteControlCoordinator.sendPickedFileToRemote(uri)

  fun requestRemoteSafBrowse(subPath: String) =
    remoteControlCoordinator.requestRemoteSafBrowse(subPath)

  fun requestPullRemoteSafFile(relativePath: String) =
    remoteControlCoordinator.requestPullRemoteSafFile(relativePath)

  fun setSafDuplicatePolicy(policy: RemoteSafDuplicatePolicy) =
    remoteControlCoordinator.setSafDuplicatePolicy(policy)

  fun pauseFileTransfer(transferId: String) = bluetoothManager.pauseFileTransfer(transferId)

  fun requestRemoteCameraList() = remoteControlCoordinator.requestRemoteCameraList()

  fun selectRemoteCameraLens(lens: String) = remoteControlCoordinator.selectCameraLens(lens)

  fun requestRemoteCameraCapture() = remoteControlCoordinator.requestRemoteCameraCapture()

  fun setRemoteCameraForeground(inForeground: Boolean) =
    remoteControlCoordinator.setAppInForeground(inForeground)

  fun requestRemoteDeviceInfo() = remoteControlCoordinator.requestRemoteDeviceInfo()

  fun updateRemoteDeviceInfoPolicy(
    transform: (RemoteDeviceInfoFieldPolicy) -> RemoteDeviceInfoFieldPolicy,
  ) = remoteControlCoordinator.updateDeviceInfoPolicy(transform)

  // --- Bluetooth Puente ---
  fun setBridgeMode(mode: BridgeMode) = bridgeCoordinator.setBridgeMode(mode)

  fun respondToBridgeJoinRequest(requestId: String, accepted: Boolean) =
    bridgeCoordinator.respondToJoinRequest(requestId, accepted)

  fun revokeBridgeAuthorizedPeer(nodeId: String) =
    bridgeCoordinator.revokeAuthorizedRequester(nodeId)

  fun clearAllBridgeAuthorizedPeers() = bridgeCoordinator.clearAllAuthorizedRequesters()

  fun previewBridgeRoute(recipientNodeId: String): BridgeRoutePreview =
    bridgeCoordinator.previewRouteFor(recipientNodeId)

  fun getUnauthorizedManualBridges(): List<BridgeNodeInfo> =
    bridgeCoordinator.getUnauthorizedManualBridges()

  fun requestBridgeParticipation(bridgeNodeId: String) {
    viewModelScope.launch {
      bridgeCoordinator
        .requestBridgeParticipation(bridgeNodeId)
        .onSuccess { _uiEvents.tryEmit(it) }
        .onFailure { _uiEvents.tryEmit(it.message ?: "No se pudo enviar la solicitud.") }
    }
  }

  fun sendBridgeEncryptedMessage(recipientNodeId: String, text: String, ttlMinutes: Int) {
    viewModelScope.launch {
      bridgeCoordinator
        .sendEncryptedMessage(recipientNodeId, text, customTtlMinutes = ttlMinutes)
        .onSuccess { rec ->
          _uiEvents.tryEmit(
            when (rec.status) {
              com.example.bridge.BridgeMessageStatus.IN_TRANSIT ->
                "Enviado cifrado (${rec.hopCount} salto(s)). Esperando ACK."
              com.example.bridge.BridgeMessageStatus.UNREACHABLE ->
                "Sin ruta disponible. Guardado como pendiente."
              else -> "Mensaje registrado (${rec.status.labelEs})."
            }
          )
        }
        .onFailure { err ->
          _uiEvents.tryEmit(err.message ?: "No se pudo cifrar/enviar el mensaje.")
        }
    }
  }

  fun refreshBridgeTopology() {
    viewModelScope.launch {
      bridgeCoordinator.broadcastLocalTopology()
      bridgeCoordinator.reattemptPendingEnvelopes()
      _uiEvents.tryEmit("Topología Bluetooth Puente actualizada.")
    }
  }

  companion object {
    const val ALL_ROOMS_FILTER = "Todas"
  }

  class Factory(
    private val application: Application,
    private val repository: ChatRepository,
    private val blueNetRepository: BlueNetMeshRepository,
    private val blueNetDao: BlueNetDao,
    private val identityManager: NodeIdentityManager,
    private val bluetoothManager: BluetoothChatManager,
    private val searchEngine: BlueSearchEngine,
    private val serverCoordinator: BlueServerCoordinator,
    private val remoteControlCoordinator: RemoteControlCoordinator,
    private val bridgeCoordinator: BluetoothBridgeCoordinator,
    private val walkieTalkieEngine: WalkieTalkieEngine,
    private val callManager: CallManager,
    private val nearbyShareManager: NearbyShareManager,
    private val locationCoverageTracker: LocationCoverageTracker,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return BlueChatViewModel(
        app = application,
        repository = repository,
        blueNetRepository = blueNetRepository,
        blueNetDao = blueNetDao,
        searchEngine = searchEngine,
        identityManager = identityManager,
        bluetoothManager = bluetoothManager,
        serverCoordinator = serverCoordinator,
        remoteControlCoordinator = remoteControlCoordinator,
        bridgeCoordinator = bridgeCoordinator,
        walkieTalkieEngine = walkieTalkieEngine,
        callManager = callManager,
        nearbyShareManager = nearbyShareManager,
        locationCoverageTracker = locationCoverageTracker,
      )
        as T
    }
  }
}
