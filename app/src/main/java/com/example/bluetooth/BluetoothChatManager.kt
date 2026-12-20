package com.example.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.bluenet.BlueNetMeshRepository
import com.example.blueserver.BlueServerCoordinator
import com.example.bridge.BluetoothBridgeCoordinator
import com.example.data.local.FileStorageHelper
import com.example.remotecontrol.RemoteControlCoordinator
import com.example.data.local.FileTransferEntity
import com.example.data.local.FileTransferStatus
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.repository.ChatRepository
import com.example.data.repository.LastBluetoothRole
import com.example.security.CompressionUtil
import com.example.security.NodeIdentityManager
import com.example.security.SessionCipher
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class BluetoothChatManager(
  context: Context,
  private val repository: ChatRepository,
  private val blueNetRepository: BlueNetMeshRepository,
  private val identity: NodeIdentityManager,
) {
  private val appContext = context.applicationContext
  private val bluetoothManager: BluetoothManager? =
    appContext.getSystemService(BluetoothManager::class.java)
  private val adapter: BluetoothAdapter?
    get() = bluetoothManager?.adapter

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val serverAcceptMutex = Mutex()
  private val isAttemptingConnection = AtomicBoolean(false)

  private val _availability = MutableStateFlow(computeAvailability())
  val availability: StateFlow<BluetoothAvailability> = _availability.asStateFlow()

  private val _connectionState =
    MutableStateFlow<ConnectionState>(
      ConnectionState.Disconnected(
        lastPeerAddress = repository.getLastPeerAddress(),
        lastPeerName = repository.getLastPeerName(),
        isManual = repository.isManualDisconnect(),
      )
    )
  val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

  private val _activePeerSessions = MutableStateFlow<List<ActivePeerUi>>(emptyList())
  val activePeerSessions: StateFlow<List<ActivePeerUi>> = _activePeerSessions.asStateFlow()

  private val _reconnectStatus = MutableStateFlow<ReconnectStatus?>(null)
  val reconnectStatus: StateFlow<ReconnectStatus?> = _reconnectStatus.asStateFlow()

  private val _isDiscovering = MutableStateFlow(false)
  val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

  private val _pairedDevices = MutableStateFlow<List<BluetoothDeviceUi>>(emptyList())
  val pairedDevices: StateFlow<List<BluetoothDeviceUi>> = _pairedDevices.asStateFlow()

  private val _discoveredDevices = MutableStateFlow<List<BluetoothDeviceUi>>(emptyList())
  val discoveredDevices: StateFlow<List<BluetoothDeviceUi>> = _discoveredDevices.asStateFlow()

  private val bleRadar = BleRadarManager(appContext)
  val bleRadarActive: StateFlow<Boolean> = bleRadar.isActive
  val bleRadarNodes: StateFlow<List<BleRadarNodeUi>> = bleRadar.radarNodes

  private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
  val events: SharedFlow<String> = _events.asSharedFlow()

  private data class PeerSession(
    val address: String,
    @Volatile var name: String,
    val role: LastBluetoothRole,
    val socket: BluetoothSocket,
    val input: DataInputStream,
    val output: DataOutputStream,
    val cipher: SessionCipher = SessionCipher(),
    val writeMutex: Mutex = Mutex(),
    @Volatile var nodeId: String = "",
    @Volatile var isVerified: Boolean = false,
    @Volatile var rssi: Int? = null,
    @Volatile var rttMs: Long? = null,
    @Volatile var adaptiveChunkBytes: Int = FileStorageHelper.CHUNK_SIZE_BYTES,
    @Volatile var lastActivityMs: Long = System.currentTimeMillis(),
    @Volatile var intentionalClose: Boolean = false,
    var readJob: Job? = null,
    var heartbeatJob: Job? = null,
  ) {
    fun toUiModel(): ActivePeerUi =
      ActivePeerUi(
        address = address,
        name = name,
        nodeId = nodeId,
        isEncrypted = cipher.isReady,
        isVerified = isVerified,
        rssi = rssi,
        rttMs = rttMs,
        adaptiveChunkBytes = adaptiveChunkBytes,
      )
  }

  private val activeSessions = ConcurrentHashMap<String, PeerSession>()
  private val activeTransferJobs = ConcurrentHashMap<String, Job>()
  private val deviceRssiMap = ConcurrentHashMap<String, Int>()
  private val walkieRelayLock = Any()
  private val walkieRelayOrder = ArrayDeque<String>(401)
  private val walkieRelaySet = HashSet<String>(401)

  @Volatile private var serverCoordinator: BlueServerCoordinator? = null
  @Volatile private var remoteControlCoordinator: RemoteControlCoordinator? = null
  @Volatile private var bridgeCoordinator: BluetoothBridgeCoordinator? = null
  @Volatile private var walkieTalkieHandler: ((BlueChatPacket.WalkieTalkieFrame) -> Unit)? = null
  @Volatile private var callPacketHandler: ((fromAddress: String, fromName: String, packet: BlueChatPacket) -> Unit)? = null
  @Volatile private var coverageBeaconHandler: ((BlueChatPacket.CoverageBeacon) -> Unit)? = null
  @Volatile private var onPeersChangedCallback: (() -> Unit)? = null
  @Volatile private var activeChatAddress: String? = null
  @Volatile private var currentRole: LastBluetoothRole? = repository.getLastRole()
  @Volatile private var pendingReconnectOnBluetoothOn = false
  @Volatile private var serverSocket: BluetoothServerSocket? = null
  @Volatile private var isListeningFlag = false

  private var acceptJob: Job? = null
  private var connectJob: Job? = null
  private var reconnectJob: Job? = null
  private var receiverRegistered = false

  private val discoveredMap = LinkedHashMap<String, BluetoothDeviceUi>()

  private val bluetoothReceiver =
    object : BroadcastReceiver() {
      @SuppressLint("MissingPermission")
      override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
          BluetoothAdapter.ACTION_STATE_CHANGED -> {
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            handleBluetoothAdapterStateChanged(state)
          }
          BluetoothAdapter.ACTION_DISCOVERY_STARTED -> _isDiscovering.value = true
          BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> _isDiscovering.value = false
          BluetoothDevice.ACTION_FOUND -> {
            if (!BluetoothPermissions.hasConnectPermission(appContext)) return
            val device = intent.getBluetoothDeviceExtra() ?: return
            val address = device.address ?: return
            val rawRssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
            val rssi = if (rawRssi != Short.MIN_VALUE) rawRssi.toInt() else null
            if (rssi != null) {
              deviceRssiMap[address] = rssi
              activeSessions[address]?.let { session ->
                session.rssi = rssi
                refreshActivePeerList()
              }
            }
            val ui =
              device.toUiModel(
                isPaired = device.bondState == BluetoothDevice.BOND_BONDED,
                rssi = rssi ?: bleRadar.getLatestRssi(address),
              )
            synchronized(discoveredMap) {
              discoveredMap[address] = ui
              _discoveredDevices.value =
                discoveredMap.values.sortedByDescending { it.rssi ?: Int.MIN_VALUE }
            }
          }
          BluetoothDevice.ACTION_BOND_STATE_CHANGED -> refreshStatusAndPairedDevices()
        }
      }
    }

  init {
    registerReceiverIfNeeded()
    refreshStatusAndPairedDevices()
    scope.launch { blueNetRepository.ensureStarterPages() }
    scope.launch {
      repository.bleRadarEnabled.collect { enabled ->
        if (enabled && computeAvailability() == BluetoothAvailability.READY) {
          bleRadar.start(adapter, identity.nodeId, repository.userName.value)
        } else {
          bleRadar.stop()
        }
        syncForegroundService()
      }
    }
    scope.launch {
      repository.foregroundServiceEnabled.collect { syncForegroundService() }
    }
  }

  private fun handleBluetoothAdapterStateChanged(state: Int) {
    when (state) {
      BluetoothAdapter.STATE_TURNING_OFF,
      BluetoothAdapter.STATE_OFF -> {
        _isDiscovering.value = false
        bleRadar.stop()
        val current = _connectionState.value
        val wasSessionActive =
          activeSessions.isNotEmpty() ||
            current is ConnectionState.Connecting ||
            isListeningFlag ||
            reconnectJob?.isActive == true

        reconnectJob?.cancel()
        reconnectJob = null

        val shouldResumeLater =
          wasSessionActive &&
            repository.autoReconnectEnabled.value &&
            !repository.isManualDisconnect()

        val lastAddr =
          (current as? ConnectionState.Connected)?.peerAddress
            ?: (current as? ConnectionState.Connecting)?.peerAddress
            ?: repository.getLastPeerAddress()
        val lastName =
          (current as? ConnectionState.Connected)?.peerName
            ?: (current as? ConnectionState.Connecting)?.peerName
            ?: repository.getLastPeerName()

        closeAllTransports(
          reason = "Bluetooth se apagó. El historial se conservó en el dispositivo.",
          lastAddress = lastAddr,
          lastName = lastName,
          isManual = false,
        )

        if (shouldResumeLater) {
          pendingReconnectOnBluetoothOn = true
          val role = currentRole ?: repository.getLastRole() ?: LastBluetoothRole.CLIENT
          _reconnectStatus.value =
            ReconnectStatus(
              peerAddress = lastAddr,
              peerName = lastName,
              role = role,
              attempt = 0,
              maxAttempts = RETRY_DELAYS_SECONDS.size,
              secondsRemaining = 0,
              waitingForBluetoothOn = true,
            )
          _events.tryEmit("Bluetooth apagado. Esperando encendido para reconectar.")
        } else {
          _reconnectStatus.value = null
        }
        refreshStatusAndPairedDevices()
      }
      BluetoothAdapter.STATE_ON -> {
        refreshStatusAndPairedDevices()
        if (repository.bleRadarEnabled.value && computeAvailability() == BluetoothAvailability.READY) {
          bleRadar.start(adapter, identity.nodeId, repository.userName.value)
        }
        if (
          pendingReconnectOnBluetoothOn &&
            repository.autoReconnectEnabled.value &&
            !repository.isManualDisconnect()
        ) {
          pendingReconnectOnBluetoothOn = false
          when (currentRole ?: repository.getLastRole()) {
            LastBluetoothRole.SERVER -> {
              _events.tryEmit("Bluetooth encendido. Reanudando escucha BlueNet…")
              startServer(fromAutoReconnect = true)
            }
            LastBluetoothRole.CLIENT -> {
              val addr = repository.getLastPeerAddress()
              val name = repository.getLastPeerName()
              if (addr != null) {
                _events.tryEmit("Bluetooth encendido. Reconectando con ${name ?: addr}…")
                scheduleClientReconnect(addr, name)
              } else {
                _reconnectStatus.value = null
              }
            }
            null -> _reconnectStatus.value = null
          }
        }
      }
      else -> refreshStatusAndPairedDevices()
    }
  }

  @SuppressLint("MissingPermission")
  fun getLocalAdapterName(): String {
    val btAdapter = adapter ?: return "No disponible"
    if (!BluetoothPermissions.hasConnectPermission(appContext)) return "Permiso requerido"
    return runCatching { btAdapter.name?.takeIf { it.isNotBlank() } ?: "Dispositivo Android" }
      .getOrDefault("Dispositivo Android")
  }

  @SuppressLint("MissingPermission")
  fun getLocalAdapterAddress(): String {
    val btAdapter = adapter ?: return ""
    if (!BluetoothPermissions.hasConnectPermission(appContext)) return ""
    return runCatching {
      val raw = btAdapter.address.orEmpty()
      if (raw == "02:00:00:00:00:00" || !BluetoothAdapter.checkBluetoothAddress(raw)) "" else raw
    }.getOrDefault("")
  }

  fun setActiveChatAddress(address: String?) {
    activeChatAddress = address
    if (address != null) {
      scope.launch { repository.markRead(address) }
    }
    publishAggregateConnectionState()
  }

  fun isPeerConnected(address: String): Boolean = activeSessions.containsKey(address)

  fun refreshStatusAndPairedDevices() {
    _availability.value = computeAvailability()
    loadPairedDevices()
    if (
      _availability.value == BluetoothAvailability.READY && repository.bleRadarEnabled.value
    ) {
      bleRadar.start(adapter, identity.nodeId, repository.userName.value)
    }
    syncForegroundService()
  }

  fun syncBleRadarNow() {
    if (
      repository.bleRadarEnabled.value && computeAvailability() == BluetoothAvailability.READY
    ) {
      bleRadar.start(adapter, identity.nodeId, repository.userName.value)
    } else {
      bleRadar.stop()
    }
    syncForegroundService()
  }

  fun connectStrongestRadarNode() {
    val best =
      bleRadar.radarNodes.value.firstOrNull { !activeSessions.containsKey(it.macAddress) }
    if (best == null) {
      _events.tryEmit("No hay nodos BLE nuevos cercanos en el radar.")
      return
    }
    connectToDevice(best.macAddress, best.displayName)
  }

  private fun computeAvailability(): BluetoothAvailability {
    val btAdapter = adapter ?: return BluetoothAvailability.UNAVAILABLE
    if (!BluetoothPermissions.hasAllRequiredPermissions(appContext)) {
      return BluetoothAvailability.MISSING_PERMISSIONS
    }
    return if (btAdapter.isEnabled) {
      BluetoothAvailability.READY
    } else {
      BluetoothAvailability.DISABLED
    }
  }

  @SuppressLint("MissingPermission")
  fun loadPairedDevices() {
    val btAdapter = adapter
    if (
      btAdapter == null ||
        !btAdapter.isEnabled ||
        !BluetoothPermissions.hasConnectPermission(appContext)
    ) {
      _pairedDevices.value = emptyList()
      return
    }
    val bonded =
      try {
        btAdapter.bondedDevices
          ?.map { device ->
            val rssi = deviceRssiMap[device.address] ?: bleRadar.getLatestRssi(device.address)
            device.toUiModel(isPaired = true, rssi = rssi)
          }
          ?.sortedBy { it.name.lowercase() }
          .orEmpty()
      } catch (_: SecurityException) {
        emptyList()
      }
    _pairedDevices.value = bonded
  }

  @SuppressLint("MissingPermission")
  fun startDiscovery() {
    val btAdapter = adapter
    if (btAdapter == null) {
      _events.tryEmit("Este dispositivo no cuenta con hardware Bluetooth.")
      return
    }
    if (
      !BluetoothPermissions.hasScanPermission(appContext) ||
        !BluetoothPermissions.hasConnectPermission(appContext)
    ) {
      refreshStatusAndPairedDevices()
      _events.tryEmit("Concede los permisos de Bluetooth para buscar dispositivos.")
      return
    }
    if (!btAdapter.isEnabled) {
      refreshStatusAndPairedDevices()
      _events.tryEmit("Activa el Bluetooth primero.")
      return
    }

    synchronized(discoveredMap) {
      discoveredMap.clear()
      _discoveredDevices.value = emptyList()
    }
    loadPairedDevices()

    try {
      if (btAdapter.isDiscovering) {
        btAdapter.cancelDiscovery()
      }
      val started = btAdapter.startDiscovery()
      _isDiscovering.value = started
      if (!started) {
        _events.tryEmit("No se pudo iniciar la búsqueda de dispositivos cercanos.")
      }
    } catch (e: SecurityException) {
      _events.tryEmit("Permiso denegado para escanear Bluetooth: ${e.message}")
    }
  }

  @SuppressLint("MissingPermission")
  fun stopDiscovery() {
    val btAdapter = adapter ?: return
    if (!BluetoothPermissions.hasScanPermission(appContext)) {
      _isDiscovering.value = false
      return
    }
    try {
      if (btAdapter.isDiscovering) {
        btAdapter.cancelDiscovery()
      }
    } catch (_: SecurityException) {
      // Ignore
    }
    _isDiscovering.value = false
  }

  @SuppressLint("MissingPermission")
  fun startServer(fromAutoReconnect: Boolean = false) {
    val btAdapter = adapter
    if (btAdapter == null) {
      _events.tryEmit("Hardware Bluetooth no disponible.")
      return
    }
    if (!BluetoothPermissions.hasConnectPermission(appContext)) {
      refreshStatusAndPairedDevices()
      _events.tryEmit("Faltan permisos de Bluetooth.")
      return
    }
    if (!btAdapter.isEnabled) {
      refreshStatusAndPairedDevices()
      _events.tryEmit("Activa el Bluetooth antes de esperar conexiones.")
      return
    }
    if (activeSessions.size >= MAX_ACTIVE_PEERS) {
      _events.tryEmit("Límite alcanzado ($MAX_ACTIVE_PEERS nodos conectados).")
      return
    }

    if (!fromAutoReconnect) {
      cancelAutoReconnectInternal()
      repository.setManualDisconnect(false)
      pendingReconnectOnBluetoothOn = false
    }

    currentRole = LastBluetoothRole.SERVER
    repository.saveLastSession(
      role = LastBluetoothRole.SERVER,
      peerAddress = repository.getLastPeerAddress(),
      peerName = repository.getLastPeerName(),
      manualDisconnect = false,
    )

    stopDiscovery()
    stopServerListenerOnly()

    acceptJob =
      scope.launch {
        serverAcceptMutex.withLock {
          var srv: BluetoothServerSocket? = null
          try {
            srv = btAdapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            serverSocket = srv
            isListeningFlag = true
            _reconnectStatus.value = null
            publishAggregateConnectionState()

            while (isActive && activeSessions.size < MAX_ACTIVE_PEERS) {
              val socket = srv.accept() ?: break
              if (activeSessions.size >= MAX_ACTIVE_PEERS) {
                try {
                  socket.close()
                } catch (_: IOException) {}
                break
              }
              val remoteAddr = socket.remoteDevice?.address
              if (remoteAddr != null && activeSessions.containsKey(remoteAddr)) {
                // Prevent duplicate simultaneous link to the same device
                try {
                  socket.close()
                } catch (_: IOException) {}
                continue
              }
              isListeningFlag = false
              launch { manageConnectedSocket(socket, LastBluetoothRole.SERVER) }
              break
            }
          } catch (e: CancellationException) {
            throw e
          } catch (e: SecurityException) {
            isListeningFlag = false
            publishAggregateConnectionState(reason = "Permiso Bluetooth insuficiente.")
            _events.tryEmit("Permiso denegado: ${e.message}")
          } catch (e: IOException) {
            isListeningFlag = false
            if (activeSessions.isEmpty()) {
              publishAggregateConnectionState(
                reason = "No se pudo esperar conexión (${e.localizedMessage ?: "error"})."
              )
            } else {
              publishAggregateConnectionState()
            }
          } finally {
            isListeningFlag = false
            try {
              srv?.close()
            } catch (_: IOException) {}
            if (serverSocket === srv) {
              serverSocket = null
            }
          }
        }
      }
  }

  private fun stopServerListenerOnly() {
    isListeningFlag = false
    acceptJob?.cancel()
    acceptJob = null
    try {
      serverSocket?.close()
    } catch (_: IOException) {}
    serverSocket = null
  }

  fun stopListening() {
    cancelAutoReconnectInternal()
    repository.setManualDisconnect(true)
    pendingReconnectOnBluetoothOn = false
    stopServerListenerOnly()
    publishAggregateConnectionState(reason = "Espera cancelada", isManual = true)
  }

  fun connectToDevice(address: String, displayNameHint: String? = null) {
    if (activeSessions.containsKey(address)) {
      _events.tryEmit("Ya estás conectado a ${activeSessions[address]?.name ?: address}.")
      publishAggregateConnectionState()
      return
    }
    if (activeSessions.size >= MAX_ACTIVE_PEERS) {
      _events.tryEmit("Límite de $MAX_ACTIVE_PEERS conexiones BlueNet activas alcanzado.")
      return
    }
    cancelAutoReconnectInternal()
    repository.setManualDisconnect(false)
    pendingReconnectOnBluetoothOn = false
    launchClientConnect(
      address = address,
      displayNameHint = displayNameHint,
      fromAutoReconnect = false,
    )
  }

  @SuppressLint("MissingPermission")
  private fun launchClientConnect(
    address: String,
    displayNameHint: String?,
    fromAutoReconnect: Boolean,
  ) {
    val btAdapter = adapter
    if (btAdapter == null) {
      _events.tryEmit("Hardware Bluetooth no disponible.")
      return
    }
    if (!BluetoothPermissions.hasConnectPermission(appContext)) {
      refreshStatusAndPairedDevices()
      _events.tryEmit("Faltan permisos de Bluetooth para conectar.")
      return
    }
    if (!btAdapter.isEnabled) {
      refreshStatusAndPairedDevices()
      if (!fromAutoReconnect) _events.tryEmit("Activa el Bluetooth para conectar.")
      return
    }

    if (activeSessions.containsKey(address)) return
    if (activeSessions.size >= MAX_ACTIVE_PEERS) return
    if (!isAttemptingConnection.compareAndSet(false, true)) {
      if (!fromAutoReconnect) _events.tryEmit("Ya hay un intento de conexión en curso.")
      return
    }

    currentRole = LastBluetoothRole.CLIENT
    repository.saveLastSession(
      role = LastBluetoothRole.CLIENT,
      peerAddress = address,
      peerName = displayNameHint,
      manualDisconnect = false,
    )

    stopDiscovery()

    connectJob =
      scope.launch {
        try {
          val device: BluetoothDevice =
            try {
              btAdapter.getRemoteDevice(address)
            } catch (_: IllegalArgumentException) {
              _events.tryEmit("Dirección Bluetooth inválida: $address")
              return@launch
            }

          val initialName =
            try {
              device.name?.takeIf { it.isNotBlank() } ?: displayNameHint ?: address
            } catch (_: SecurityException) {
              displayNameHint ?: address
            }

          if (activeSessions.isEmpty()) {
            _connectionState.value = ConnectionState.Connecting(address, initialName)
          }

          var socket: BluetoothSocket? = null
          try {
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
            socket.connect()
            manageConnectedSocket(socket, LastBluetoothRole.CLIENT)
          } catch (e: CancellationException) {
            try {
              socket?.close()
            } catch (_: IOException) {}
            throw e
          } catch (_: SecurityException) {
            try {
              socket?.close()
            } catch (_: IOException) {}
            publishAggregateConnectionState(reason = "Permiso Bluetooth denegado.")
          } catch (_: IOException) {
            try {
              socket?.close()
            } catch (_: IOException) {}
            publishAggregateConnectionState(
              reason =
                "No se pudo conectar. Verifica que el otro celular esté esperando conexión y cerca."
            )
            if (!fromAutoReconnect) {
              _events.tryEmit(
                "Conexión fallida con $initialName. Asegúrate de que esté esperando conexión."
              )
            }
          }
        } finally {
          isAttemptingConnection.set(false)
        }
      }
  }

  private fun scheduleClientReconnect(address: String, nameHint: String?) {
    if (!repository.autoReconnectEnabled.value || repository.isManualDisconnect()) return
    if (reconnectJob?.isActive == true) return

    reconnectJob =
      scope.launch {
        try {
          for ((index, delaySec) in RETRY_DELAYS_SECONDS.withIndex()) {
            val attempt = index + 1
            for (remaining in delaySec downTo 1) {
              if (
                !isActive ||
                  repository.isManualDisconnect() ||
                  !repository.autoReconnectEnabled.value
              ) {
                _reconnectStatus.value = null
                return@launch
              }
              if (computeAvailability() != BluetoothAvailability.READY) {
                pendingReconnectOnBluetoothOn = true
                _reconnectStatus.value =
                  ReconnectStatus(
                    peerAddress = address,
                    peerName = nameHint,
                    role = LastBluetoothRole.CLIENT,
                    attempt = attempt,
                    maxAttempts = RETRY_DELAYS_SECONDS.size,
                    secondsRemaining = 0,
                    waitingForBluetoothOn = true,
                  )
                return@launch
              }
              _reconnectStatus.value =
                ReconnectStatus(
                  peerAddress = address,
                  peerName = nameHint,
                  role = LastBluetoothRole.CLIENT,
                  attempt = attempt,
                  maxAttempts = RETRY_DELAYS_SECONDS.size,
                  secondsRemaining = remaining,
                  waitingForBluetoothOn = false,
                )
              delay(1_000L)
            }

            if (activeSessions.containsKey(address)) {
              _reconnectStatus.value = null
              return@launch
            }

            launchClientConnect(
              address = address,
              displayNameHint = nameHint,
              fromAutoReconnect = true,
            )
            connectJob?.join()

            if (activeSessions.containsKey(address)) {
              _reconnectStatus.value = null
              _events.tryEmit("Reconexión Bluetooth restablecida con ${nameHint ?: address}.")
              return@launch
            }
          }

          _reconnectStatus.value = null
          _events.tryEmit(
            "No se pudo reconectar automáticamente. Pulsa \"Reconectar\" cuando ambos teléfonos estén listos."
          )
        } finally {
          if (activeSessions.containsKey(address)) {
            _reconnectStatus.value = null
          }
        }
      }
  }

  fun cancelAutoReconnect() {
    cancelAutoReconnectInternal()
    repository.setManualDisconnect(true)
    pendingReconnectOnBluetoothOn = false
    val current = _connectionState.value
    if (current is ConnectionState.Disconnected) {
      _connectionState.value = current.copy(isManual = true, reason = "Reconexión cancelada.")
    }
  }

  private fun cancelAutoReconnectInternal() {
    reconnectJob?.cancel()
    reconnectJob = null
    _reconnectStatus.value = null
  }

  fun sendMessage(
    rawText: String,
    targetPeerAddress: String? = null,
    targetPeerName: String? = null,
    replyToMessageId: String? = null,
    replyPreviewText: String? = null,
  ) {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty()) return

    val current = _connectionState.value
    val resolvedAddress =
      targetPeerAddress ?: (current as? ConnectionState.Connected)?.peerAddress ?: return
    val resolvedPeerName =
      targetPeerName
        ?: activeSessions[resolvedAddress]?.name
        ?: (current as? ConnectionState.Connected)?.peerName
        ?: repository.getLastPeerName()
        ?: resolvedAddress

    repository.armAutoReconnectOnMessage()

    val sender = repository.userName.value
    val msgId = UUID.randomUUID().toString()
    val timestamp = System.currentTimeMillis()
    val cleanReplyId = replyToMessageId?.takeIf { it.isNotBlank() }
    val cleanReplyPreview = replyPreviewText?.take(100)?.takeIf { it.isNotBlank() }

    scope.launch {
      val message =
        MessageEntity(
          id = msgId,
          peerAddress = resolvedAddress,
          senderName = sender,
          text = trimmed,
          timestamp = timestamp,
          isOutgoing = true,
          deliveryStatus = MessageStatus.PENDING,
          replyToMessageId = cleanReplyId,
          replyPreviewText = cleanReplyPreview,
        )
      repository.saveMessage(
        message = message,
        peerName = resolvedPeerName,
        incrementUnread = false,
      )

      val session = activeSessions[resolvedAddress]
      if (session != null) {
        transmitSingleMessage(session, message)
      }
    }
  }

  fun togglePinMessage(message: MessageEntity) {
    val newPinned = !message.isPinned
    scope.launch {
      repository.setMessagePinned(message.id, newPinned)
      val session = activeSessions[message.peerAddress]
      if (session != null) {
        sendPacketForSession(
          session,
          BlueChatPacket.PinToggle(
            messageId = message.id,
            isPinned = newPinned,
            timestamp = System.currentTimeMillis(),
          ),
        )
      }
    }
  }

  fun sendVoiceNote(
    audioFile: File,
    durationMs: Long,
    targetPeerAddress: String,
    targetPeerName: String,
  ) {
    repository.armAutoReconnectOnMessage()
    val senderName = repository.userName.value
    val transferId = UUID.randomUUID().toString()
    val sessionChunk =
      activeSessions[targetPeerAddress]?.adaptiveChunkBytes ?: FileStorageHelper.CHUNK_SIZE_BYTES

    scope.launch {
      val prepared =
        FileStorageHelper.prepareVoiceNoteFile(appContext, audioFile, transferId, sessionChunk)
      prepared.onFailure { err ->
        _events.tryEmit(err.message ?: "No se pudo guardar la nota de voz.")
        return@launch
      }
      val info = prepared.getOrThrow()
      val now = System.currentTimeMillis()
      val transfer =
        FileTransferEntity(
          transferId = transferId,
          peerAddress = targetPeerAddress,
          peerName = targetPeerName,
          fileName = info.fileName,
          mimeType = info.mimeType,
          totalBytes = info.totalBytes,
          transferredBytes = 0L,
          totalChunks = info.totalChunks,
          completedChunks = 0,
          sha256 = info.sha256,
          localFilePath = info.localFilePath,
          isOutgoing = true,
          status = FileTransferStatus.QUEUED,
          createdAt = now,
          updatedAt = now,
          chunkSizeBytes = info.chunkSizeBytes,
        )
      blueNetRepository.saveOrUpdateFileTransfer(transfer)

      val seconds = (durationMs / 1000L).coerceAtLeast(1L)
      val chatMsg =
        MessageEntity(
          id = "filemsg_$transferId",
          peerAddress = targetPeerAddress,
          senderName = senderName,
          text = "Nota de voz (${seconds}s)",
          timestamp = now,
          isOutgoing = true,
          deliveryStatus = MessageStatus.PENDING,
          fileTransferId = transferId,
          fileName = info.fileName,
          fileMimeType = info.mimeType,
          fileSizeBytes = info.totalBytes,
          audioDurationMs = durationMs,
        )
      repository.saveMessage(message = chatMsg, peerName = targetPeerName, incrementUnread = false)

      val session = activeSessions[targetPeerAddress]
      if (session != null) {
        sendPacketForSession(
          session,
          BlueChatPacket.FileOffer(
            transferId = transferId,
            fileName = info.fileName,
            mimeType = info.mimeType,
            totalBytes = info.totalBytes,
            totalChunks = info.totalChunks,
            sha256 = info.sha256,
            senderName = senderName,
            timestamp = now,
            chunkSizeBytes = info.chunkSizeBytes,
            audioDurationMs = durationMs,
          ),
        )
      } else {
        _events.tryEmit("Nota de voz en cola; se enviará al conectar.")
      }
    }
  }

  fun retryMessage(message: MessageEntity) {
    if (!message.isOutgoing) return
    val session = activeSessions[message.peerAddress]
    if (session != null) {
      scope.launch { transmitSingleMessage(session, message) }
    } else {
      _events.tryEmit("El mensaje está en cola; se enviará al reconectar.")
    }
  }

  fun flushQueuedMessagesForPeer(peerAddress: String) {
    val session = activeSessions[peerAddress] ?: return
    scope.launch {
      flushPendingMessages(session)
      resumePendingOutgoingFiles(session)
    }
  }

  fun sendFileToTargets(sourceUri: Uri, targets: List<Pair<String, String>>) {
    if (targets.isEmpty()) return
    repository.armAutoReconnectOnMessage()
    val senderName = repository.userName.value

    scope.launch {
      val baseId = UUID.randomUUID().toString()
      val preferredChunk =
        targets
          .mapNotNull { activeSessions[it.first]?.adaptiveChunkBytes }
          .minOrNull() ?: FileStorageHelper.CHUNK_SIZE_BYTES
      val prepared =
        FileStorageHelper.prepareOutgoingFile(appContext, sourceUri, baseId, preferredChunk)
      prepared.onFailure { err ->
        _events.tryEmit(err.message ?: "No se pudo preparar el archivo.")
        return@launch
      }
      val fileInfo = prepared.getOrThrow()
      val now = System.currentTimeMillis()

      for ((peerAddress, peerName) in targets) {
        val transferId =
          if (targets.size == 1) fileInfo.transferId else UUID.randomUUID().toString()
        val transfer =
          FileTransferEntity(
            transferId = transferId,
            peerAddress = peerAddress,
            peerName = peerName,
            fileName = fileInfo.fileName,
            mimeType = fileInfo.mimeType,
            totalBytes = fileInfo.totalBytes,
            transferredBytes = 0L,
            totalChunks = fileInfo.totalChunks,
            completedChunks = 0,
            sha256 = fileInfo.sha256,
            localFilePath = fileInfo.localFilePath,
            isOutgoing = true,
            status = FileTransferStatus.QUEUED,
            createdAt = now,
            updatedAt = now,
            chunkSizeBytes = fileInfo.chunkSizeBytes,
          )
        blueNetRepository.saveOrUpdateFileTransfer(transfer)

        val chatMsg =
          MessageEntity(
            id = "filemsg_$transferId",
            peerAddress = peerAddress,
            senderName = senderName,
            text = "Archivo: ${fileInfo.fileName}",
            timestamp = now,
            isOutgoing = true,
            deliveryStatus = MessageStatus.PENDING,
            fileTransferId = transferId,
            fileName = fileInfo.fileName,
            fileMimeType = fileInfo.mimeType,
            fileSizeBytes = fileInfo.totalBytes,
          )
        repository.saveMessage(
          message = chatMsg,
          peerName = peerName,
          incrementUnread = false,
        )

        val session = activeSessions[peerAddress]
        if (session != null) {
          sendPacketForSession(
            session,
            BlueChatPacket.FileOffer(
              transferId = transferId,
              fileName = fileInfo.fileName,
              mimeType = fileInfo.mimeType,
              totalBytes = fileInfo.totalBytes,
              totalChunks = fileInfo.totalChunks,
              sha256 = fileInfo.sha256,
              senderName = senderName,
              timestamp = now,
              chunkSizeBytes = fileInfo.chunkSizeBytes,
            ),
          )
        }
      }

      val connectedCount = targets.count { activeSessions.containsKey(it.first) }
      if (connectedCount == 0) {
        _events.tryEmit("Archivo guardado en cola; se enviará al conectar por Bluetooth.")
      } else {
        _events.tryEmit("Enviando ${fileInfo.fileName}…")
      }
    }
  }

  fun cancelFileTransfer(transferId: String) {
    activeTransferJobs.remove(transferId)?.cancel()
    scope.launch {
      val current = blueNetRepository.getFileTransfer(transferId) ?: return@launch
      blueNetRepository.saveOrUpdateFileTransfer(
        current.copy(status = FileTransferStatus.CANCELLED, updatedAt = System.currentTimeMillis())
      )
      repository.updateMessageStatus("filemsg_$transferId", MessageStatus.FAILED)
      val session = activeSessions[current.peerAddress]
      if (session != null) {
        sendPacketForSession(session, BlueChatPacket.FileCancel(transferId, "Cancelado"))
      }
    }
  }

  fun pauseFileTransfer(transferId: String) {
    activeTransferJobs.remove(transferId)?.cancel()
    scope.launch {
      val current = blueNetRepository.getFileTransfer(transferId) ?: return@launch
      if (
        current.status == FileTransferStatus.TRANSFERRING ||
          current.status == FileTransferStatus.QUEUED
      ) {
        blueNetRepository.saveOrUpdateFileTransfer(
          current.copy(status = FileTransferStatus.PAUSED, updatedAt = System.currentTimeMillis())
        )
        _events.tryEmit("Transferencia pausada: ${current.fileName}")
      }
    }
  }

  fun retryOrResumeFileTransfer(transferId: String) {
    scope.launch {
      val transfer = blueNetRepository.getFileTransfer(transferId) ?: return@launch
      val session = activeSessions[transfer.peerAddress]
      if (session == null) {
        blueNetRepository.saveOrUpdateFileTransfer(
          transfer.copy(status = FileTransferStatus.QUEUED, updatedAt = System.currentTimeMillis())
        )
        _events.tryEmit("Archivo en espera hasta reconectar con ${transfer.peerName}.")
        return@launch
      }

      if (transfer.isOutgoing) {
        sendPacketForSession(
          session,
          BlueChatPacket.FileOffer(
            transferId = transfer.transferId,
            fileName = transfer.fileName,
            mimeType = transfer.mimeType,
            totalBytes = transfer.totalBytes,
            totalChunks = transfer.totalChunks,
            sha256 = transfer.sha256,
            senderName = repository.userName.value,
            timestamp = transfer.createdAt,
            chunkSizeBytes = transfer.chunkSizeBytes,
          ),
        )
      } else {
        val partFile =
          FileStorageHelper.getIncomingPartFile(appContext, transfer.transferId, transfer.fileName)
        val chunkSize = transfer.chunkSizeBytes.coerceIn(
          FileStorageHelper.MIN_CHUNK_SIZE_BYTES,
          FileStorageHelper.MAX_CHUNK_SIZE_BYTES,
        )
        val resumeChunk = (partFile.length() / chunkSize).toInt()
        blueNetRepository.saveOrUpdateFileTransfer(
          transfer.copy(
            status = FileTransferStatus.TRANSFERRING,
            completedChunks = resumeChunk,
            updatedAt = System.currentTimeMillis(),
          )
        )
        sendPacketForSession(
          session,
          BlueChatPacket.FileChunkRequest(transfer.transferId, resumeChunk, chunkSize),
        )
      }
    }
  }

  fun syncMeshWithAllPeers() {
    if (!repository.meshSyncEnabled.value) return
    val sessions = activeSessions.values.toList()
    if (sessions.isEmpty()) {
      _events.tryEmit("Conecta al menos un nodo para sincronizar la red BlueNet.")
      return
    }
    scope.launch {
      val ids = blueNetRepository.buildLocalInventoryPacketIds()
      sessions.forEach { session ->
        val since = repository.getPeerSyncCheckpoint(session.nodeId)
        sendPacketForSession(
          session,
          BlueChatPacket.MeshInventory(identity.nodeId, ids, sinceTimestamp = since),
        )
      }
    }
  }

  fun disconnectPeer(address: String) {
    val session = activeSessions[address] ?: return
    cancelAutoReconnectInternal()
    repository.setManualDisconnect(true)
    pendingReconnectOnBluetoothOn = false
    scope.launch {
      try {
        session.writeMutex.withLock {
          BlueChatProtocol.writePacket(
            session.output,
            BlueChatPacket.DisconnectNotice("Desconectado por el usuario"),
          )
        }
      } catch (_: IOException) {
        // Best effort
      } finally {
        closeSession(
          address = address,
          reason = "Desconectado manualmente",
          isManual = true,
        )
      }
    }
  }

  fun disconnect() {
    cancelAutoReconnectInternal()
    repository.setManualDisconnect(true)
    pendingReconnectOnBluetoothOn = false

    val targetAddress =
      activeChatAddress ?: (_connectionState.value as? ConnectionState.Connected)?.peerAddress
    val sessions =
      if (targetAddress != null && activeSessions.containsKey(targetAddress)) {
        listOfNotNull(activeSessions[targetAddress])
      } else {
        activeSessions.values.toList()
      }

    if (sessions.isNotEmpty()) {
      scope.launch {
        for (session in sessions) {
          try {
            session.writeMutex.withLock {
              BlueChatProtocol.writePacket(
                session.output,
                BlueChatPacket.DisconnectNotice("Desconectado por el usuario"),
              )
            }
          } catch (_: IOException) {
            // Best effort
          } finally {
            closeSession(
              address = session.address,
              reason = "Desconectado manualmente",
              isManual = true,
            )
          }
        }
      }
    } else {
      closeAllTransports(reason = "Desconectado manualmente", isManual = true)
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun manageConnectedSocket(
    socket: BluetoothSocket,
    role: LastBluetoothRole,
  ) {
    if (!socket.isConnected) {
      try {
        socket.close()
      } catch (_: IOException) {}
      publishAggregateConnectionState(reason = "El socket Bluetooth no confirmó conexión.")
      return
    }

    val peerAddress = socket.remoteDevice?.address ?: "UNKNOWN"
    if (activeSessions.containsKey(peerAddress)) {
      try {
        socket.close()
      } catch (_: IOException) {}
      return
    }

    val input = DataInputStream(socket.inputStream)
    val output = DataOutputStream(socket.outputStream)
    val savedContact = repository.getContact(peerAddress)
    val initialName =
      savedContact?.displayName?.takeIf { it.isNotBlank() }
        ?: try {
          socket.remoteDevice?.name?.takeIf { it.isNotBlank() } ?: peerAddress
        } catch (_: SecurityException) {
          peerAddress
        }

    val session =
      PeerSession(
        address = peerAddress,
        name = initialName,
        role = role,
        socket = socket,
        input = input,
        output = output,
        rssi = deviceRssiMap[peerAddress] ?: bleRadar.getLatestRssi(peerAddress),
      )

    // Send authenticated Hello (ECDSA + ECDH ephemeral key) BEFORE declaring Connected
    val localUserName = repository.userName.value
    val statement =
      identity.buildHandshakeStatement(session.cipher.localEcdhPublicKeyBase64, localUserName)
    val helloPacket =
      BlueChatPacket.Hello(
        userName = localUserName,
        senderId = repository.internalUserId,
        nodeId = identity.nodeId,
        identityPublicKey = identity.publicKeyBase64,
        ecdhPublicKey = session.cipher.localEcdhPublicKeyBase64,
        signature = identity.signText(statement),
      )

    try {
      session.writeMutex.withLock { BlueChatProtocol.writePacket(output, helloPacket) }
    } catch (_: IOException) {
      try {
        socket.close()
      } catch (_: IOException) {}
      handleAccidentalDisconnect(peerAddress, initialName, role, "Error al iniciar la sesión Bluetooth.")
      return
    }

    activeSessions[peerAddress] = session
    currentRole = role
    repository.saveLastSession(
      role = role,
      peerAddress = peerAddress,
      peerName = initialName,
      manualDisconnect = false,
    )
    repository.ensureConversationExists(peerAddress, initialName)
    _reconnectStatus.value = null
    refreshActivePeerList()
    publishAggregateConnectionState()
    loadPairedDevices()

    if (repository.autoFlushQueueOnReconnect.value) {
      scope.launch {
        flushPendingMessages(session)
        resumePendingOutgoingFiles(session)
      }
    }

    session.heartbeatJob =
      scope.launch {
        while (isActive && activeSessions[peerAddress] === session) {
          delay(HEARTBEAT_INTERVAL_MS)
          if (activeSessions[peerAddress] !== session) break
          val idleMs = System.currentTimeMillis() - session.lastActivityMs
          if (idleMs > HEARTBEAT_TIMEOUT_MS) {
            handleAccidentalDisconnect(
              peerAddress,
              session.name,
              role,
              "Tiempo de espera agotado en enlace Bluetooth.",
            )
            break
          }
          val ok = sendPacketForSession(session, BlueChatPacket.Ping(System.currentTimeMillis()))
          if (!ok && !session.intentionalClose) {
            handleAccidentalDisconnect(
              peerAddress,
              session.name,
              role,
              "Enlace Bluetooth interrumpido.",
            )
            break
          }
          serverCoordinator?.buildLocalHeartbeatPacket()?.let { hb ->
            sendPacketForSession(session, hb)
          }
        }
      }

    session.readJob =
      scope.launch {
        try {
          while (isActive && activeSessions[peerAddress] === session) {
            val rawPacket = BlueChatProtocol.readPacket(input)
            session.lastActivityMs = System.currentTimeMillis()
            val packet =
              when (rawPacket) {
                is BlueChatPacket.EncryptedEnvelope -> {
                  if (!session.cipher.isReady) {
                    throw IOException("Trama cifrada recibida antes de negociar clave ECDH")
                  }
                  val decryptedBytes =
                    session.cipher.decrypt(rawPacket.ivBase64, rawPacket.ciphertextBase64)
                  val plainBytes =
                    if (rawPacket.compressed) {
                      CompressionUtil.decompress(decryptedBytes)
                    } else {
                      decryptedBytes
                    }
                  BlueChatProtocol.decodePacket(plainBytes)
                }
                else -> rawPacket
              }
            handleIncomingPacket(session, packet)
          }
        } catch (_: EOFException) {
          if (!session.intentionalClose) {
            handleAccidentalDisconnect(
              peerAddress,
              session.name,
              role,
              "El otro dispositivo se desconectó.",
            )
          }
        } catch (_: IOException) {
          if (!session.intentionalClose) {
            handleAccidentalDisconnect(peerAddress, session.name, role, "Conexión Bluetooth perdida.")
          }
        }
      }
  }

  private suspend fun handleIncomingPacket(session: PeerSession, packet: BlueChatPacket) {
    when (packet) {
      is BlueChatPacket.Hello -> {
        val remoteName = packet.userName.trim()
        val verified =
          if (packet.nodeId.isNotBlank() && packet.identityPublicKey.isNotBlank()) {
            NodeIdentityManager.verifyHandshake(
              claimedNodeId = packet.nodeId,
              identityPublicKeyBase64 = packet.identityPublicKey,
              ecdhPublicKeyBase64 = packet.ecdhPublicKey,
              userName = packet.userName,
              signatureBase64 = packet.signature,
            )
          } else {
            false
          }

        val resolvedNodeId = packet.nodeId.ifBlank { session.address }
        if (packet.ecdhPublicKey.isNotBlank()) {
          session.cipher.deriveSessionKey(
            remoteEcdhPublicKeyBase64 = packet.ecdhPublicKey,
            localNodeId = identity.nodeId,
            remoteNodeId = resolvedNodeId,
          )
        }
        session.nodeId = resolvedNodeId
        session.isVerified = verified
        session.rssi = session.rssi ?: bleRadar.getLatestRssi(session.address)

        val contactNow = repository.getContact(session.address)
        if (remoteName.isNotBlank() && contactNow == null) {
          session.name = remoteName
          repository.saveLastSession(
            role = session.role,
            peerAddress = session.address,
            peerName = session.name,
            manualDisconnect = false,
          )
          repository.ensureConversationExists(session.address, session.name)
        } else {
          repository.updateContactLastSeen(session.address)
        }

        blueNetRepository.recordConnectedNode(
          nodeId = resolvedNodeId,
          bluetoothAddress = session.address,
          displayName = session.name,
          publicKeyBase64 = packet.identityPublicKey,
          isVerified = verified,
          lastRssi = session.rssi,
        )

        refreshActivePeerList()
        publishAggregateConnectionState()

        if (repository.meshSyncEnabled.value) {
          val inventoryIds = blueNetRepository.buildLocalInventoryPacketIds()
          val since = repository.getPeerSyncCheckpoint(resolvedNodeId)
          sendPacketForSession(
            session,
            BlueChatPacket.MeshInventory(identity.nodeId, inventoryIds, sinceTimestamp = since),
          )
        }
        serverCoordinator?.buildLocalHeartbeatPacket()?.let { hb ->
          sendPacketForSession(session, hb)
        }
      }
      is BlueChatPacket.ChatMessage -> {
        val messageId = packet.id.ifBlank { UUID.randomUUID().toString() }
        if (packet.armAutoReconnect) repository.armAutoReconnectOnMessage()

        sendPacketForSession(
          session,
          BlueChatPacket.Ack(messageId = messageId, timestamp = System.currentTimeMillis()),
        )

        if (!repository.hasMessage(messageId)) {
          val resolvedSender =
            repository.getContact(session.address)?.displayName?.takeIf { it.isNotBlank() }
              ?: packet.senderName.ifBlank { session.name }
          val unread = activeChatAddress != session.address
          repository.saveMessage(
            message =
              MessageEntity(
                id = messageId,
                peerAddress = session.address,
                senderName = resolvedSender,
                text = packet.text,
                timestamp = packet.timestamp,
                isOutgoing = false,
                deliveryStatus = MessageStatus.RECEIVED,
                replyToMessageId = packet.replyToMessageId,
                replyPreviewText = packet.replyPreviewText,
                audioDurationMs = packet.audioDurationMs,
              ),
            peerName = session.name,
            incrementUnread = unread,
          )
          if (unread) {
            BlueChatNotifications.notifyIncomingMessage(
              context = appContext,
              peerAddress = session.address,
              senderName = resolvedSender,
              previewText = packet.text,
            )
          }
          serverCoordinator?.let { srv ->
            scope.launch {
              srv.botEngine.onIncomingBlueChatMessage(session.address, resolvedSender, packet.text)
            }
          }
        }
      }
      is BlueChatPacket.Ack -> {
        if (packet.messageId.isNotBlank()) {
          repository.markMessageDelivered(packet.messageId)
        }
      }
      is BlueChatPacket.Ping -> {
        sendPacketForSession(
          session,
          BlueChatPacket.Pong(
            pingSentAtMs = packet.sentAtMs,
            respondedAtMs = System.currentTimeMillis(),
          ),
        )
      }
      is BlueChatPacket.Pong -> {
        val rtt = (System.currentTimeMillis() - packet.pingSentAtMs).coerceAtLeast(1L)
        session.rttMs = rtt
        session.adaptiveChunkBytes =
          when {
            rtt < 60L -> FileStorageHelper.MAX_CHUNK_SIZE_BYTES
            rtt <= 180L -> FileStorageHelper.CHUNK_SIZE_BYTES
            else -> FileStorageHelper.MIN_CHUNK_SIZE_BYTES
          }
        refreshActivePeerList(notifyPeersChanged = false)
      }
      is BlueChatPacket.PinToggle -> {
        if (packet.messageId.isNotBlank()) {
          repository.setMessagePinned(packet.messageId, packet.isPinned)
        }
      }
      is BlueChatPacket.MeshInventory -> {
        if (!repository.meshSyncEnabled.value) return
        val remoteIds = packet.packetIds.toSet()
        val missing =
          blueNetRepository.computeMissingPacketsForRemote(remoteIds, packet.sinceTimestamp)
        if (missing.isNotEmpty()) {
          missing.chunked(6).forEach { batch ->
            sendPacketForSession(session, BlueChatPacket.MeshSyncData(batch))
          }
        }
      }
      is BlueChatPacket.MeshSyncData -> {
        if (!repository.meshSyncEnabled.value) return
        val result = blueNetRepository.ingestIncomingMeshPackets(packet.packets)
        repository.savePeerSyncCheckpoint(session.nodeId, System.currentTimeMillis())
        result.sosAlerts.forEach { sos ->
          BlueChatNotifications.notifySosAlert(
            context = appContext,
            authorName = sos.authorName,
            title = sos.title,
            body = sos.body,
          )
        }
        if (result.acceptedCount > 0) {
          _events.tryEmit("BlueNet sincronizó ${result.acceptedCount} elemento(s) de la red.")
          // Relay accepted packets to other connected peers (Store-and-Forward)
          val otherSessions = activeSessions.values.filter { it.address != session.address }
          if (otherSessions.isNotEmpty()) {
            val ids = blueNetRepository.buildLocalInventoryPacketIds()
            otherSessions.forEach { other ->
              val since = repository.getPeerSyncCheckpoint(other.nodeId)
              sendPacketForSession(
                other,
                BlueChatPacket.MeshInventory(identity.nodeId, ids, sinceTimestamp = since),
              )
            }
          }
        }
      }
      is BlueChatPacket.FileOffer -> handleIncomingFileOffer(session, packet)
      is BlueChatPacket.FileChunkRequest -> handleIncomingFileChunkRequest(session, packet)
      is BlueChatPacket.FileChunk -> handleIncomingFileChunk(session, packet)
      is BlueChatPacket.FileComplete -> handleIncomingFileComplete(session, packet)
      is BlueChatPacket.FileCancel -> handleIncomingFileCancel(packet)
      is BlueChatPacket.DisconnectNotice -> {
        closeSession(
          address = session.address,
          reason = "${session.name} cerró la conexión.",
          isManual = false,
        )
        _events.tryEmit("${session.name} cerró la conexión.")
      }
      is BlueChatPacket.EncryptedEnvelope -> Unit
      is BlueChatPacket.ClusterHeartbeat,
      is BlueChatPacket.LeaderTransfer,
      is BlueChatPacket.ServiceHttpRequest,
      is BlueChatPacket.ServiceHttpResponse,
      is BlueChatPacket.RemoteCommandRequest,
      is BlueChatPacket.RemoteCommandResponse,
      is BlueChatPacket.ClusterTaskRequest,
      is BlueChatPacket.ClusterTaskResult,
      is BlueChatPacket.ProjectSyncOffer -> {
        serverCoordinator?.handleIncomingPacket(
          fromAddress = session.address,
          fromName = session.name,
          fromNodeId = session.nodeId,
          rttMs = session.rttMs,
          packet = packet,
        )
      }
      is BlueChatPacket.RemoteControlRequest,
      is BlueChatPacket.RemoteControlResponse,
      is BlueChatPacket.RemoteControlRevoke,
      is BlueChatPacket.RemoteScreenFrame,
      is BlueChatPacket.RemoteScreenAck,
      is BlueChatPacket.RemoteInputCommand,
      is BlueChatPacket.RemoteInputFeedback,
      is BlueChatPacket.RemoteDeviceInfoRequest,
      is BlueChatPacket.RemoteDeviceInfoResponse,
      is BlueChatPacket.RemoteCameraRequest,
      is BlueChatPacket.RemoteCameraResponse,
      is BlueChatPacket.RemoteSafBrowseRequest,
      is BlueChatPacket.RemoteSafBrowseResponse,
      is BlueChatPacket.RemoteSafTransferControl -> {
        remoteControlCoordinator?.handleIncomingPacket(
          fromAddress = session.address,
          fromName = session.name,
          packet = packet,
        )
      }
      is BlueChatPacket.BridgeTopologyAnnounce,
      is BlueChatPacket.BridgeJoinRequest,
      is BlueChatPacket.BridgeJoinResponse,
      is BlueChatPacket.BridgeRoutedEnvelope -> {
        bridgeCoordinator?.handleIncomingPacket(
          fromAddress = session.address,
          fromName = session.name,
          fromNodeId = session.nodeId,
          packet = packet,
        )
      }
      is BlueChatPacket.WalkieTalkieFrame -> {
        val origin = packet.originNodeId.ifBlank { session.nodeId }
        if (origin != identity.nodeId) {
          walkieTalkieHandler?.invoke(packet)
          relayWalkieFrameIfAllowed(fromSession = session, originNodeId = origin, packet = packet)
        }
      }
      is BlueChatPacket.CallInvite,
      is BlueChatPacket.CallAccept,
      is BlueChatPacket.CallReject,
      is BlueChatPacket.CallHangup,
      is BlueChatPacket.CallAudioFrame,
      is BlueChatPacket.CallVideoFrame -> {
        callPacketHandler?.invoke(session.address, session.name, packet)
      }
      is BlueChatPacket.CoverageBeacon -> {
        coverageBeaconHandler?.invoke(packet)
      }
    }
  }

  private suspend fun handleIncomingFileOffer(
    session: PeerSession,
    offer: BlueChatPacket.FileOffer,
  ) {
    if (
      offer.totalBytes <= 0L ||
        offer.totalBytes > FileStorageHelper.MAX_FILE_BYTES ||
        !FileStorageHelper.isSupportedAttachment(offer.fileName, offer.mimeType)
    ) {
      sendPacketForSession(
        session,
        BlueChatPacket.FileCancel(offer.transferId, "Archivo no permitido o demasiado grande"),
      )
      return
    }

    // Deduplicate if an identical file (by SHA-256) was already received cleanly
    val duplicate =
      if (offer.sha256.isNotBlank()) blueNetRepository.getCompletedTransferBySha256(offer.sha256)
      else null

    val negotiatedChunk =
      offer.chunkSizeBytes.coerceIn(
        FileStorageHelper.MIN_CHUNK_SIZE_BYTES,
        FileStorageHelper.MAX_CHUNK_SIZE_BYTES,
      )
    val labelText =
      if (offer.audioDurationMs > 0L || offer.mimeType.startsWith("audio/")) {
        val secs = (offer.audioDurationMs / 1000L).coerceAtLeast(1L)
        "Nota de voz (${secs}s)"
      } else {
        "Archivo: ${offer.fileName}"
      }

    val now = System.currentTimeMillis()
    if (duplicate?.localFilePath != null && java.io.File(duplicate.localFilePath).exists()) {
      val completed =
        FileTransferEntity(
          transferId = offer.transferId,
          peerAddress = session.address,
          peerName = session.name,
          fileName = offer.fileName,
          mimeType = offer.mimeType,
          totalBytes = offer.totalBytes,
          transferredBytes = offer.totalBytes,
          totalChunks = offer.totalChunks,
          completedChunks = offer.totalChunks,
          sha256 = offer.sha256,
          localFilePath = duplicate.localFilePath,
          isOutgoing = false,
          status = FileTransferStatus.COMPLETED,
          createdAt = offer.timestamp,
          updatedAt = now,
          chunkSizeBytes = negotiatedChunk,
        )
      blueNetRepository.saveOrUpdateFileTransfer(completed)
      val unread = activeChatAddress != session.address
      repository.saveMessage(
        message =
          MessageEntity(
            id = "filemsg_${offer.transferId}",
            peerAddress = session.address,
            senderName = offer.senderName.ifBlank { session.name },
            text = labelText,
            timestamp = offer.timestamp,
            isOutgoing = false,
            deliveryStatus = MessageStatus.RECEIVED,
            fileTransferId = offer.transferId,
            fileName = offer.fileName,
            fileMimeType = offer.mimeType,
            fileSizeBytes = offer.totalBytes,
            audioDurationMs = offer.audioDurationMs,
          ),
        peerName = session.name,
        incrementUnread = unread,
      )
      if (unread) {
        BlueChatNotifications.notifyIncomingMessage(
          appContext,
          session.address,
          offer.senderName.ifBlank { session.name },
          labelText,
        )
      }
      sendPacketForSession(
        session,
        BlueChatPacket.FileComplete(offer.transferId, offer.sha256, success = true),
      )
      return
    }

    val partFile =
      FileStorageHelper.getIncomingPartFile(appContext, offer.transferId, offer.fileName)
    val startChunk = (partFile.length() / negotiatedChunk).toInt()
    val transfer =
      FileTransferEntity(
        transferId = offer.transferId,
        peerAddress = session.address,
        peerName = session.name,
        fileName = offer.fileName,
        mimeType = offer.mimeType,
        totalBytes = offer.totalBytes,
        transferredBytes = partFile.length(),
        totalChunks = offer.totalChunks,
        completedChunks = startChunk,
        sha256 = offer.sha256,
        localFilePath = partFile.absolutePath,
        isOutgoing = false,
        status = FileTransferStatus.TRANSFERRING,
        createdAt = offer.timestamp,
        updatedAt = now,
        chunkSizeBytes = negotiatedChunk,
      )
    blueNetRepository.saveOrUpdateFileTransfer(transfer)

    if (!repository.hasMessage("filemsg_${offer.transferId}")) {
      val unread = activeChatAddress != session.address
      repository.saveMessage(
        message =
          MessageEntity(
            id = "filemsg_${offer.transferId}",
            peerAddress = session.address,
            senderName = offer.senderName.ifBlank { session.name },
            text = labelText,
            timestamp = offer.timestamp,
            isOutgoing = false,
            deliveryStatus = MessageStatus.RECEIVED,
            fileTransferId = offer.transferId,
            fileName = offer.fileName,
            fileMimeType = offer.mimeType,
            fileSizeBytes = offer.totalBytes,
            audioDurationMs = offer.audioDurationMs,
          ),
        peerName = session.name,
        incrementUnread = unread,
      )
      if (unread) {
        BlueChatNotifications.notifyIncomingMessage(
          appContext,
          session.address,
          offer.senderName.ifBlank { session.name },
          labelText,
        )
      }
    }

    sendPacketForSession(
      session,
      BlueChatPacket.FileChunkRequest(offer.transferId, startChunk, negotiatedChunk),
    )
  }

  private fun handleIncomingFileChunkRequest(
    session: PeerSession,
    request: BlueChatPacket.FileChunkRequest,
  ) {
    activeTransferJobs.remove(request.transferId)?.cancel()
    val job =
      scope.launch {
        val transfer = blueNetRepository.getFileTransfer(request.transferId) ?: return@launch
        val path = transfer.localFilePath ?: return@launch
        val chunkSize =
          transfer.chunkSizeBytes.coerceIn(
            FileStorageHelper.MIN_CHUNK_SIZE_BYTES,
            FileStorageHelper.MAX_CHUNK_SIZE_BYTES,
          )
        blueNetRepository.saveOrUpdateFileTransfer(
          transfer.copy(status = FileTransferStatus.TRANSFERRING, updatedAt = System.currentTimeMillis())
        )

        val totalChunks = transfer.totalChunks
        for (chunkIndex in request.startChunkIndex until totalChunks) {
          if (!isActive || activeSessions[session.address] !== session) {
            val latest = blueNetRepository.getFileTransfer(transfer.transferId)
            if (latest != null && latest.status == FileTransferStatus.TRANSFERRING) {
              blueNetRepository.saveOrUpdateFileTransfer(
                latest.copy(status = FileTransferStatus.PAUSED, updatedAt = System.currentTimeMillis())
              )
            }
            return@launch
          }

          val currentCheck = blueNetRepository.getFileTransfer(transfer.transferId)
          if (currentCheck?.status == FileTransferStatus.CANCELLED) return@launch

          val bytes = FileStorageHelper.readChunk(path, chunkIndex, chunkSize) ?: break
          val sentOk =
            sendPacketForSession(
              session,
              BlueChatPacket.FileChunk(
                transferId = transfer.transferId,
                chunkIndex = chunkIndex,
                dataBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
              ),
            )
          if (!sentOk) {
            blueNetRepository.saveOrUpdateFileTransfer(
              transfer.copy(
                status = FileTransferStatus.PAUSED,
                completedChunks = chunkIndex,
                transferredBytes = minOf(transfer.totalBytes, chunkIndex.toLong() * chunkSize),
                updatedAt = System.currentTimeMillis(),
              )
            )
            return@launch
          }

          if (chunkIndex % 3 == 0 || chunkIndex == totalChunks - 1) {
            val completed = chunkIndex + 1
            val bytesSent = minOf(transfer.totalBytes, completed.toLong() * chunkSize)
            blueNetRepository.saveOrUpdateFileTransfer(
              transfer.copy(
                status = FileTransferStatus.TRANSFERRING,
                completedChunks = completed,
                transferredBytes = bytesSent,
                updatedAt = System.currentTimeMillis(),
              )
            )
          }
        }
      }
    activeTransferJobs[request.transferId] = job
  }

  private suspend fun handleIncomingFileChunk(
    session: PeerSession,
    chunk: BlueChatPacket.FileChunk,
  ) {
    val transfer = blueNetRepository.getFileTransfer(chunk.transferId) ?: return
    if (transfer.status == FileTransferStatus.CANCELLED) return

    val chunkSize =
      transfer.chunkSizeBytes.coerceIn(
        FileStorageHelper.MIN_CHUNK_SIZE_BYTES,
        FileStorageHelper.MAX_CHUNK_SIZE_BYTES,
      )
    val data = Base64.decode(chunk.dataBase64, Base64.NO_WRAP)
    val partFile =
      FileStorageHelper.getIncomingPartFile(appContext, transfer.transferId, transfer.fileName)
    FileStorageHelper.writeChunkToPartFile(partFile, chunk.chunkIndex, data, chunkSize)

    val completedChunks = maxOf(transfer.completedChunks, chunk.chunkIndex + 1)
    val transferredBytes = minOf(transfer.totalBytes, completedChunks.toLong() * chunkSize)

    if (completedChunks >= transfer.totalChunks) {
      val finalFile =
        FileStorageHelper.finalizeIncomingFile(
          context = appContext,
          partFile = partFile,
          transferId = transfer.transferId,
          fileName = transfer.fileName,
          expectedSha256 = transfer.sha256,
        )
      if (finalFile != null) {
        blueNetRepository.saveOrUpdateFileTransfer(
          transfer.copy(
            status = FileTransferStatus.COMPLETED,
            completedChunks = transfer.totalChunks,
            transferredBytes = transfer.totalBytes,
            localFilePath = finalFile.absolutePath,
            updatedAt = System.currentTimeMillis(),
          )
        )
        sendPacketForSession(
          session,
          BlueChatPacket.FileComplete(transfer.transferId, transfer.sha256, success = true),
        )
        _events.tryEmit("Archivo recibido y verificado (SHA-256): ${transfer.fileName}")
      } else {
        partFile.delete()
        blueNetRepository.saveOrUpdateFileTransfer(
          transfer.copy(
            status = FileTransferStatus.FAILED,
            completedChunks = 0,
            transferredBytes = 0L,
            updatedAt = System.currentTimeMillis(),
          )
        )
        sendPacketForSession(
          session,
          BlueChatPacket.FileComplete(transfer.transferId, "", success = false),
        )
        _events.tryEmit("Error de checksum SHA-256 al recibir ${transfer.fileName}")
      }
    } else if (chunk.chunkIndex % 3 == 0) {
      blueNetRepository.saveOrUpdateFileTransfer(
        transfer.copy(
          status = FileTransferStatus.TRANSFERRING,
          completedChunks = completedChunks,
          transferredBytes = transferredBytes,
          updatedAt = System.currentTimeMillis(),
        )
      )
    }
  }

  private suspend fun handleIncomingFileComplete(
    session: PeerSession,
    complete: BlueChatPacket.FileComplete,
  ) {
    activeTransferJobs.remove(complete.transferId)
    val transfer = blueNetRepository.getFileTransfer(complete.transferId) ?: return
    if (complete.success) {
      blueNetRepository.saveOrUpdateFileTransfer(
        transfer.copy(
          status = FileTransferStatus.COMPLETED,
          completedChunks = transfer.totalChunks,
          transferredBytes = transfer.totalBytes,
          updatedAt = System.currentTimeMillis(),
        )
      )
      repository.markMessageDelivered("filemsg_${complete.transferId}")
    } else {
      blueNetRepository.saveOrUpdateFileTransfer(
        transfer.copy(
          status = FileTransferStatus.FAILED,
          updatedAt = System.currentTimeMillis(),
        )
      )
      repository.updateMessageStatus("filemsg_${complete.transferId}", MessageStatus.FAILED)
    }
  }

  private suspend fun handleIncomingFileCancel(cancel: BlueChatPacket.FileCancel) {
    activeTransferJobs.remove(cancel.transferId)?.cancel()
    val transfer = blueNetRepository.getFileTransfer(cancel.transferId) ?: return
    blueNetRepository.saveOrUpdateFileTransfer(
      transfer.copy(status = FileTransferStatus.CANCELLED, updatedAt = System.currentTimeMillis())
    )
    repository.updateMessageStatus("filemsg_${cancel.transferId}", MessageStatus.FAILED)
  }

  private suspend fun resumePendingOutgoingFiles(session: PeerSession) {
    val pendingFiles = blueNetRepository.getPendingOutgoingTransfersForPeer(session.address)
    for (transfer in pendingFiles) {
      if (activeSessions[session.address] !== session) break
      sendPacketForSession(
        session,
        BlueChatPacket.FileOffer(
          transferId = transfer.transferId,
          fileName = transfer.fileName,
          mimeType = transfer.mimeType,
          totalBytes = transfer.totalBytes,
          totalChunks = transfer.totalChunks,
          sha256 = transfer.sha256,
          senderName = repository.userName.value,
          timestamp = transfer.createdAt,
          chunkSizeBytes = transfer.chunkSizeBytes,
        ),
      )
    }
  }

  private suspend fun transmitSingleMessage(session: PeerSession, message: MessageEntity) {
    val packet =
      BlueChatPacket.ChatMessage(
        id = message.id,
        senderName = message.senderName,
        text = message.text,
        timestamp = message.timestamp,
        armAutoReconnect = true,
        replyToMessageId = message.replyToMessageId,
        replyPreviewText = message.replyPreviewText,
        audioDurationMs = message.audioDurationMs,
      )
    if (sendPacketForSession(session, packet)) {
      repository.updateMessageStatus(message.id, MessageStatus.SENT)
    } else {
      repository.updateMessageStatus(message.id, MessageStatus.PENDING)
      handleAccidentalDisconnect(
        peerAddress = session.address,
        peerName = session.name,
        role = session.role,
        reason = "Conexión interrumpida. Mensaje guardado en cola.",
      )
    }
  }

  private suspend fun flushPendingMessages(session: PeerSession) {
    val pending = repository.getPendingOutgoingMessages(session.address)
    for (msg in pending) {
      if (msg.fileTransferId != null) continue // File messages are tracked by FileTransfer
      if (activeSessions[session.address] !== session) break
      transmitSingleMessage(session, msg)
    }
  }

  private suspend fun sendPacketForSession(session: PeerSession, packet: BlueChatPacket): Boolean {
    return try {
      val wirePacket =
        if (
          packet !is BlueChatPacket.Hello &&
            packet !is BlueChatPacket.DisconnectNotice &&
            session.cipher.isReady
        ) {
          val plainBytes = BlueChatProtocol.encodePacket(packet)
          val (payloadBytes, isCompressed) = CompressionUtil.compressIfBeneficial(plainBytes)
          val encrypted = session.cipher.encrypt(payloadBytes)
          BlueChatPacket.EncryptedEnvelope(
            ivBase64 = encrypted.ivBase64,
            ciphertextBase64 = encrypted.ciphertextBase64,
            compressed = isCompressed,
          )
        } else {
          if (
            repository.requireEncryptedLinks.value &&
              packet !is BlueChatPacket.Hello &&
              packet !is BlueChatPacket.DisconnectNotice &&
              !session.cipher.isReady
          ) {
            return false
          }
          packet
        }

      session.writeMutex.withLock { BlueChatProtocol.writePacket(session.output, wirePacket) }
      true
    } catch (_: IOException) {
      false
    }
  }

  private fun handleAccidentalDisconnect(
    peerAddress: String,
    peerName: String,
    role: LastBluetoothRole,
    reason: String,
  ) {
    closeSession(address = peerAddress, reason = reason, isManual = false)
    _events.tryEmit(reason)

    if (
      activeSessions.isEmpty() &&
        repository.autoReconnectEnabled.value &&
        !repository.isManualDisconnect()
    ) {
      when (role) {
        LastBluetoothRole.SERVER -> {
          if (computeAvailability() == BluetoothAvailability.READY) {
            reconnectJob?.cancel()
            reconnectJob =
              scope.launch {
                delay(1_000L)
                if (!repository.isManualDisconnect() && activeSessions.isEmpty()) {
                  startServer(fromAutoReconnect = true)
                }
              }
          } else {
            pendingReconnectOnBluetoothOn = true
          }
        }
        LastBluetoothRole.CLIENT -> {
          if (computeAvailability() == BluetoothAvailability.READY) {
            scheduleClientReconnect(peerAddress, peerName)
          } else {
            pendingReconnectOnBluetoothOn = true
          }
        }
      }
    }
  }

  private fun closeSession(address: String, reason: String?, isManual: Boolean) {
    val session = activeSessions.remove(address) ?: return
    session.intentionalClose = true
    session.heartbeatJob?.cancel()
    session.heartbeatJob = null
    session.readJob?.cancel()
    session.readJob = null
    try {
      session.input.close()
    } catch (_: IOException) {}
    try {
      session.output.close()
    } catch (_: IOException) {}
    try {
      session.socket.close()
    } catch (_: IOException) {}

    refreshActivePeerList()
    serverCoordinator?.clusterCoordinator?.onPeerDisconnected(session.nodeId.ifBlank { address })
    publishAggregateConnectionState(
      lastAddress = address,
      lastName = session.name,
      reason = reason,
      isManual = isManual,
    )
  }

  private fun closeAllTransports(
    reason: String?,
    lastAddress: String? = null,
    lastName: String? = null,
    isManual: Boolean = false,
  ) {
    stopServerListenerOnly()
    connectJob?.cancel()
    connectJob = null

    val addresses = activeSessions.keys.toList()
    addresses.forEach { addr ->
      activeSessions.remove(addr)?.let { session ->
        session.intentionalClose = true
        session.heartbeatJob?.cancel()
        session.readJob?.cancel()
        serverCoordinator?.clusterCoordinator?.onPeerDisconnected(session.nodeId.ifBlank { addr })
        try {
          session.input.close()
        } catch (_: IOException) {}
        try {
          session.output.close()
        } catch (_: IOException) {}
        try {
          session.socket.close()
        } catch (_: IOException) {}
      }
    }
    refreshActivePeerList()
    publishAggregateConnectionState(
      lastAddress = lastAddress ?: repository.getLastPeerAddress(),
      lastName = lastName ?: repository.getLastPeerName(),
      reason = reason,
      isManual = isManual,
    )
  }

  fun attachServerCoordinator(coordinator: BlueServerCoordinator) {
    serverCoordinator = coordinator
    coordinator.attachTransport(
      sendToTarget = { targetNodeOrAddr, packet -> sendPacketToNodeOrAddress(targetNodeOrAddr, packet) },
      broadcast = { packet -> broadcastServerPacket(packet) },
      peersProvider = { activePeerSessions.value },
      chatReplySender = { peerOrEmpty, text -> sendBotTextReply(peerOrEmpty, text) },
    )
  }

  private suspend fun sendPacketToNodeOrAddress(
    targetNodeOrAddr: String,
    packet: BlueChatPacket,
  ): Boolean {
    val session =
      activeSessions[targetNodeOrAddr]
        ?: activeSessions.values.firstOrNull {
          it.nodeId.equals(targetNodeOrAddr, ignoreCase = true) ||
            (targetNodeOrAddr.length >= 4 && it.nodeId.startsWith(targetNodeOrAddr, ignoreCase = true)) ||
            it.name.contains(targetNodeOrAddr, ignoreCase = true)
        }
        ?: return false
    return sendPacketForSession(session, packet)
  }

  private suspend fun broadcastServerPacket(packet: BlueChatPacket): Int {
    var count = 0
    for (session in activeSessions.values) {
      if (sendPacketForSession(session, packet)) count++
    }
    return count
  }

  private fun sendBotTextReply(peerOrEmpty: String, text: String): Boolean {
    val targetAddr =
      peerOrEmpty.takeIf { it.isNotBlank() }
        ?: activeSessions.values.firstOrNull()?.address
        ?: return false
    sendMessage(rawText = text, targetPeerAddress = targetAddr)
    return true
  }

  fun attachRemoteControlCoordinator(
    coordinator: RemoteControlCoordinator,
    onInAppAction: suspend (actionType: String, payload: String, xNorm: Float, yNorm: Float) -> Triple<Boolean, Boolean, String>,
  ) {
    remoteControlCoordinator = coordinator
    coordinator.attachTransport(
      sender = { addr, packet -> sendPacketToNodeOrAddress(addr, packet) },
      safFileSender = { uri, peerAddress, peerName ->
        sendFileToTargets(uri, listOf(peerAddress to peerName))
      },
      pauseTransfer = { transferId -> pauseFileTransfer(transferId) },
      resumeTransfer = { transferId -> retryOrResumeFileTransfer(transferId) },
      onInAppAction = onInAppAction,
    )
    coordinator.onPeersUpdated(_activePeerSessions.value)
  }

  fun attachBridgeCoordinator(coordinator: BluetoothBridgeCoordinator) {
    bridgeCoordinator = coordinator
    coordinator.attachTransport { targetNodeOrAddr, packet ->
      sendPacketToNodeOrAddress(targetNodeOrAddr, packet)
    }
    coordinator.onPeersUpdated(_activePeerSessions.value)
  }

  fun attachCommsHandlers(
    onWalkieFrame: (BlueChatPacket.WalkieTalkieFrame) -> Unit,
    onCallPacket: (fromAddress: String, fromName: String, packet: BlueChatPacket) -> Unit,
    onCoverageBeacon: (BlueChatPacket.CoverageBeacon) -> Unit,
    onPeersChanged: () -> Unit = {},
  ) {
    walkieTalkieHandler = onWalkieFrame
    callPacketHandler = onCallPacket
    coverageBeaconHandler = onCoverageBeacon
    onPeersChangedCallback = onPeersChanged
  }

  fun broadcastCommsPacket(packet: BlueChatPacket): Boolean {
    if (packet is BlueChatPacket.WalkieTalkieFrame) {
      markWalkieFrameRelayed(packet.frameId)
    }
    val sessions = activeSessions.values.toList()
    if (sessions.isEmpty()) return false
    sessions.forEach { session ->
      scope.launch {
        sendPacketForSession(session, packet)
      }
    }
    return true
  }

  private fun relayWalkieFrameIfAllowed(
    fromSession: PeerSession,
    originNodeId: String,
    packet: BlueChatPacket.WalkieTalkieFrame,
  ) {
    if (packet.ttl <= 0) return
    val bridge = bridgeCoordinator ?: return
    if (!bridge.canRelayTrafficFrom(originNodeId)) return
    if (!markWalkieFrameRelayed(packet.frameId)) return
    val targets =
      activeSessions.values.filter { target ->
        target.address != fromSession.address &&
          (originNodeId.isBlank() || target.nodeId != originNodeId)
      }
    if (targets.isEmpty()) return
    val forwarded =
      packet.copy(
        originNodeId = originNodeId,
        hopCount = packet.hopCount + 1,
        ttl = packet.ttl - 1,
      )
    targets.forEach { target ->
      scope.launch {
        sendPacketForSession(target, forwarded)
      }
    }
  }

  private fun markWalkieFrameRelayed(frameId: String): Boolean {
    if (frameId.isBlank()) return true
    synchronized(walkieRelayLock) {
      if (!walkieRelaySet.add(frameId)) return false
      walkieRelayOrder.addLast(frameId)
      while (walkieRelayOrder.size > 400) {
        val oldest = walkieRelayOrder.removeFirst()
        walkieRelaySet.remove(oldest)
      }
      return true
    }
  }

  fun sendCommsPacketToPeer(peerAddressOrNodeId: String, packet: BlueChatPacket): Boolean {
    val hasPeer =
      activeSessions.values.any {
        it.address.equals(peerAddressOrNodeId, ignoreCase = true) ||
          it.nodeId == peerAddressOrNodeId
      }
    if (!hasPeer) return false
    scope.launch { sendPacketToNodeOrAddress(peerAddressOrNodeId, packet) }
    return true
  }

  private fun refreshActivePeerList(notifyPeersChanged: Boolean = true) {
    val peers = activeSessions.values.map { it.toUiModel() }.sortedBy { it.name }
    _activePeerSessions.value = peers
    remoteControlCoordinator?.onPeersUpdated(peers)
    bridgeCoordinator?.onPeersUpdated(peers)
    if (notifyPeersChanged) {
      onPeersChangedCallback?.invoke()
    }
  }

  private fun publishAggregateConnectionState(
    lastAddress: String? = null,
    lastName: String? = null,
    reason: String? = null,
    isManual: Boolean = repository.isManualDisconnect(),
  ) {
    val preferred = activeChatAddress?.let { activeSessions[it] } ?: activeSessions.values.firstOrNull()
    _connectionState.value =
      when {
        preferred != null ->
          ConnectionState.Connected(
            peerAddress = preferred.address,
            peerName = preferred.name,
            peerNodeId = preferred.nodeId,
            isEncrypted = preferred.cipher.isReady,
            isVerified = preferred.isVerified,
          )
        isListeningFlag -> ConnectionState.Listening
        else ->
          ConnectionState.Disconnected(
            lastPeerAddress = lastAddress ?: repository.getLastPeerAddress(),
            lastPeerName = lastName ?: repository.getLastPeerName(),
            reason = reason,
            isManual = isManual,
          )
      }
    syncForegroundService()
  }

  private fun syncForegroundService() {
    val shouldRun =
      repository.foregroundServiceEnabled.value &&
        (activeSessions.isNotEmpty() || isListeningFlag || bleRadar.isActive.value) &&
        computeAvailability() == BluetoothAvailability.READY
    BlueChatConnectionService.syncServiceState(appContext, shouldRun)
  }

  private fun registerReceiverIfNeeded() {
    if (receiverRegistered) return
    val filter =
      IntentFilter().apply {
        addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
        addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        addAction(BluetoothDevice.ACTION_FOUND)
        addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
      }
    ContextCompat.registerReceiver(
      appContext,
      bluetoothReceiver,
      filter,
      ContextCompat.RECEIVER_EXPORTED,
    )
    receiverRegistered = true
  }

  fun release() {
    cancelAutoReconnectInternal()
    stopDiscovery()
    bleRadar.stop()
    closeAllTransports(reason = null)
    BlueChatConnectionService.syncServiceState(appContext, shouldRun = false)
    if (receiverRegistered) {
      try {
        appContext.unregisterReceiver(bluetoothReceiver)
      } catch (_: IllegalArgumentException) {}
      receiverRegistered = false
    }
  }

  @SuppressLint("MissingPermission")
  private fun BluetoothDevice.toUiModel(
    isPaired: Boolean,
    rssi: Int? = null,
  ): BluetoothDeviceUi {
    val safeName =
      try {
        name?.takeIf { it.isNotBlank() } ?: "Dispositivo sin nombre"
      } catch (_: SecurityException) {
        "Dispositivo Bluetooth"
      }
    val deviceLabel =
      try {
        when (bluetoothClass?.majorDeviceClass) {
          BluetoothClass.Device.Major.PHONE -> "Teléfono"
          BluetoothClass.Device.Major.COMPUTER -> "Computadora"
          BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
          BluetoothClass.Device.Major.WEARABLE -> "Wearable"
          else -> "Bluetooth"
        }
      } catch (_: SecurityException) {
        "Bluetooth"
      }
    return BluetoothDeviceUi(
      name = safeName,
      address = address,
      isPaired = isPaired,
      deviceTypeLabel = deviceLabel,
      rssi = rssi,
    )
  }

  private fun Intent.getBluetoothDeviceExtra(): BluetoothDevice? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
    } else {
      @Suppress("DEPRECATION")
      getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    }
  }

  companion object {
    const val SERVICE_NAME = "BlueChat"
    val SERVICE_UUID: UUID = UUID.fromString("b103c4a7-4e2d-4c8a-9f1b-00805f9b34fb")
    val RETRY_DELAYS_SECONDS = listOf(1, 2, 4, 8, 15, 30)
    const val MAX_ACTIVE_PEERS = 3
    private const val HEARTBEAT_INTERVAL_MS = 15_000L
    private const val HEARTBEAT_TIMEOUT_MS = 45_000L
  }
}
