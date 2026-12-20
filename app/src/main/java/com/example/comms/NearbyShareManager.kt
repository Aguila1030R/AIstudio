package com.example.comms

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.Uri
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.example.bluetooth.BluetoothPermissions
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class WifiDirectPeerUi(
  val deviceName: String,
  val deviceAddress: String,
  val statusLabel: String,
  val isConnected: Boolean,
)

data class NearbyShareUiState(
  val isSupported: Boolean = false,
  val isWifiP2pEnabled: Boolean = true,
  val isDiscovering: Boolean = false,
  val isConnected: Boolean = false,
  val isGroupOwner: Boolean = false,
  val groupOwnerIp: String = "",
  val remotePeerIp: String = "",
  val peers: List<WifiDirectPeerUi> = emptyList(),
  val transferProgress: Float = 0f,
  val lastReceivedFileName: String = "",
  val statusMessage: String = "Listo para compartir por Wi-Fi Direct, BlueShare o Quick Share",
)

/**
 * Real Wi-Fi Direct (WifiP2pManager) high-speed P2P file sharing manager
 * plus Android system Quick Share / AirDrop-style Intent handoff.
 */
class NearbyShareManager(
  private val context: Context,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val p2pManager: WifiP2pManager? =
    context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
  private val channel: WifiP2pManager.Channel? =
    runCatching { p2pManager?.initialize(context, Looper.getMainLooper(), null) }.getOrNull()

  private val _uiState =
    MutableStateFlow(NearbyShareUiState(isSupported = p2pManager != null && channel != null))
  val uiState: StateFlow<NearbyShareUiState> = _uiState.asStateFlow()

  @Volatile private var serverSocket: ServerSocket? = null
  private val isServerRunning = AtomicBoolean(false)
  private val isReceiverRegistered = AtomicBoolean(false)

  private val p2pReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(ctx: Context?, intent: Intent?) {
        when (intent?.action) {
          WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
            val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
            val enabled = state == WifiP2pManager.WIFI_P2P_STATE_ENABLED
            _uiState.value =
              _uiState.value.copy(
                isWifiP2pEnabled = enabled,
                statusMessage =
                  if (enabled) _uiState.value.statusMessage
                  else "Activa el Wi-Fi del teléfono para usar Wi-Fi Direct.",
              )
          }
          WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
            refreshPeers()
          }
          WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
            @Suppress("DEPRECATION")
            val isConnected =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent
                  .getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                  ?.isConnected == true
              } else {
                intent.getParcelableExtra<NetworkInfo>(WifiP2pManager.EXTRA_NETWORK_INFO)
                  ?.isConnected == true
              }
            if (isConnected) {
              requestConnectionInfoNow()
            } else {
              stopReceiveServer()
              _uiState.value =
                _uiState.value.copy(
                  isConnected = false,
                  isGroupOwner = false,
                  groupOwnerIp = "",
                  remotePeerIp = "",
                )
            }
          }
          WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
            // Optional local device state refresh
          }
        }
      }
    }

  init {
    ensureReceiverRegistered()
  }

  private fun ensureReceiverRegistered() {
    if (p2pManager == null || channel == null) return
    if (!isReceiverRegistered.compareAndSet(false, true)) return
    val filter =
      IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
      }
    runCatching {
      ContextCompat.registerReceiver(
        context,
        p2pReceiver,
        filter,
        ContextCompat.RECEIVER_NOT_EXPORTED,
      )
    }.onFailure {
      isReceiverRegistered.set(false)
    }
  }

  @SuppressLint("MissingPermission")
  fun startDiscovery() {
    val mgr = p2pManager
    val ch = channel
    if (mgr == null || ch == null) {
      _uiState.value =
        _uiState.value.copy(
          isSupported = false,
          statusMessage = "Este dispositivo o emulador no soporta Wi-Fi Direct.",
        )
      return
    }
    if (!BluetoothPermissions.hasWifiDirectPermission(context)) {
      _uiState.value =
        _uiState.value.copy(statusMessage = "Permiso de dispositivos Wi-Fi cercanos requerido.")
      return
    }

    ensureReceiverRegistered()
    _uiState.value =
      _uiState.value.copy(isDiscovering = true, statusMessage = "Buscando dispositivos Wi-Fi Direct…")

    mgr.discoverPeers(
      ch,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          refreshPeers()
          _uiState.value =
            _uiState.value.copy(
              isDiscovering = true,
              statusMessage = "Escaneando pares Wi-Fi Direct cercanos…",
            )
        }

        override fun onFailure(reason: Int) {
          _uiState.value =
            _uiState.value.copy(
              isDiscovering = false,
              statusMessage = "No se pudo iniciar búsqueda Wi-Fi Direct (código $reason).",
            )
        }
      },
    )
  }

  @SuppressLint("MissingPermission")
  fun refreshPeers() {
    val mgr = p2pManager ?: return
    val ch = channel ?: return
    if (!BluetoothPermissions.hasWifiDirectPermission(context)) return

    mgr.requestPeers(ch) { peerList ->
      val mapped =
        peerList.deviceList.map { d ->
          WifiDirectPeerUi(
            deviceName = d.deviceName.ifBlank { d.deviceAddress },
            deviceAddress = d.deviceAddress,
            statusLabel = statusLabel(d.status),
            isConnected = d.status == WifiP2pDevice.CONNECTED,
          )
        }
      _uiState.value =
        _uiState.value.copy(
          peers = mapped,
          statusMessage =
            if (mapped.isEmpty()) "Aún no se detectan dispositivos Wi-Fi Direct."
            else "${mapped.size} dispositivo(s) encontrados por Wi-Fi Direct",
        )
    }

    requestConnectionInfoNow()
  }

  @SuppressLint("MissingPermission")
  private fun requestConnectionInfoNow() {
    val mgr = p2pManager ?: return
    val ch = channel ?: return
    mgr.requestConnectionInfo(ch) { info -> handleConnectionInfo(info) }
  }

  @SuppressLint("MissingPermission")
  fun connectPeer(deviceAddress: String, deviceName: String) {
    val mgr = p2pManager ?: return
    val ch = channel ?: return
    if (!BluetoothPermissions.hasWifiDirectPermission(context)) {
      _uiState.value = _uiState.value.copy(statusMessage = "Permiso Wi-Fi cercano requerido.")
      return
    }
    val config =
      WifiP2pConfig().apply {
        this.deviceAddress = deviceAddress
        wps.setup = WpsInfo.PBC
      }
    mgr.connect(
      ch,
      config,
      object : WifiP2pManager.ActionListener {
        override fun onSuccess() {
          _uiState.value =
            _uiState.value.copy(statusMessage = "Conectando con $deviceName por Wi-Fi Direct…")
          refreshPeers()
        }

        override fun onFailure(reason: Int) {
          _uiState.value =
            _uiState.value.copy(
              statusMessage = "Fallo al conectar con $deviceName (código $reason).",
            )
        }
      },
    )
  }

  fun disconnectGroup() {
    val mgr = p2pManager ?: return
    val ch = channel ?: return
    stopReceiveServer()
    mgr.removeGroup(ch, null)
    _uiState.value =
      _uiState.value.copy(
        isConnected = false,
        isGroupOwner = false,
        groupOwnerIp = "",
        remotePeerIp = "",
        statusMessage = "Grupo Wi-Fi Direct desconectado.",
      )
  }

  /**
   * Sends a file over the real Wi-Fi Direct TCP socket using chunked 16 KB streaming
   * and SHA-256 verification without loading the entire file into memory.
   */
  fun sendFileOverWifiDirect(uri: Uri) {
    val state = _uiState.value
    val targetIp =
      if (state.isGroupOwner) state.remotePeerIp else state.groupOwnerIp
    if (!state.isConnected || targetIp.isBlank()) {
      _uiState.value =
        state.copy(
          statusMessage =
            if (state.isConnected && state.isGroupOwner) {
              "Esperando a que el otro teléfono se registre en el grupo Wi-Fi Direct…"
            } else {
              "Primero conéctate a un par Wi-Fi Direct o usa Quick Share."
            },
        )
      return
    }
    scope.launch {
      runCatching {
        val (fileName, _) = queryDisplayNameAndSize(uri)
        val (totalSize, shaHex) = computeStreamSizeAndSha256(uri)

        val socket = Socket()
        socket.connect(InetSocketAddress(targetIp, WIFI_DIRECT_PORT), 7_000)
        socket.use { sock ->
          val out = DataOutputStream(sock.getOutputStream())
          out.writeByte(MODE_FILE)
          out.writeUTF(fileName)
          out.writeLong(totalSize)
          out.writeUTF(shaHex)

          val buf = ByteArray(STREAM_CHUNK_BYTES)
          var sentBytes = 0L
          var lastReportedPct = -1L
          context.contentResolver.openInputStream(uri)?.use { input ->
            while (true) {
              val read = input.read(buf)
              if (read <= 0) break
              out.write(buf, 0, read)
              sentBytes += read
              val pct = if (totalSize > 0) (sentBytes * 100L / totalSize) else 100L
              if (pct != lastReportedPct) {
                lastReportedPct = pct
                _uiState.value =
                  _uiState.value.copy(
                    transferProgress =
                      if (totalSize > 0) (sentBytes.toFloat() / totalSize).coerceIn(0f, 1f) else 1f,
                    statusMessage = "Enviando $fileName ($pct%)…",
                  )
              }
            }
          } ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado")
          out.flush()
          _uiState.value =
            _uiState.value.copy(
              transferProgress = 1f,
              statusMessage = "Enviado por Wi-Fi Direct: $fileName ($sentBytes bytes)",
            )
        }
      }.onFailure { err ->
        _uiState.value =
          _uiState.value.copy(
            transferProgress = 0f,
            statusMessage = "Error Wi-Fi Direct: ${err.message ?: "fallo de socket"}",
          )
      }
    }
  }

  private fun computeStreamSizeAndSha256(uri: Uri): Pair<Long, String> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(STREAM_CHUNK_BYTES)
    var total = 0L
    context.contentResolver.openInputStream(uri)?.use { input ->
      while (true) {
        val read = input.read(buf)
        if (read <= 0) break
        digest.update(buf, 0, read)
        total += read
      }
    } ?: throw IllegalStateException("No se pudo leer el archivo")
    val hex = digest.digest().joinToString("") { "%02x".format(it) }
    return total to hex
  }

  /**
   * Opens the native Android share sheet so users can send directly via
   * Quick Share / Nearby Share (or any AirDrop-compatible receiver app).
   */
  fun launchQuickShareChooser(activityContext: Context, fileUri: Uri, mimeType: String = "*/*") {
    val shareIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, fileUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    val chooser = Intent.createChooser(shareIntent, "Enviar con Quick Share / Cerca")
    runCatching { activityContext.startActivity(chooser) }
      .onFailure {
        _uiState.value =
          _uiState.value.copy(statusMessage = "No se pudo abrir Quick Share en este dispositivo.")
      }
  }

  private fun handleConnectionInfo(info: WifiP2pInfo?) {
    if (info == null || !info.groupFormed) return
    val hostIp = info.groupOwnerAddress?.hostAddress.orEmpty()
    _uiState.value =
      _uiState.value.copy(
        isConnected = true,
        isGroupOwner = info.isGroupOwner,
        groupOwnerIp = hostIp,
        statusMessage =
          if (info.isGroupOwner) "Wi-Fi Direct listo (esperando par o archivo entrante)"
          else "Wi-Fi Direct conectado a $hostIp",
      )
    startReceiveServer()
    if (!info.isGroupOwner && hostIp.isNotBlank()) {
      registerClientWithGroupOwner(hostIp)
    }
  }

  private fun registerClientWithGroupOwner(hostIp: String) {
    scope.launch {
      runCatching {
        Socket().use { sock ->
          sock.connect(InetSocketAddress(hostIp, WIFI_DIRECT_PORT), 5_000)
          val out = DataOutputStream(sock.getOutputStream())
          out.writeByte(MODE_REGISTER)
          out.flush()
        }
      }
    }
  }

  private fun startReceiveServer() {
    if (!isServerRunning.compareAndSet(false, true)) return
    scope.launch {
      runCatching {
        val srv = ServerSocket()
        srv.reuseAddress = true
        srv.bind(InetSocketAddress(WIFI_DIRECT_PORT))
        serverSocket = srv
        while (!srv.isClosed) {
          val client = srv.accept()
          val remoteIp = client.inetAddress?.hostAddress.orEmpty()
          if (remoteIp.isNotBlank() && _uiState.value.remotePeerIp != remoteIp) {
            _uiState.value = _uiState.value.copy(remotePeerIp = remoteIp)
          }
          client.use { sock ->
            val input = DataInputStream(sock.getInputStream())
            val mode = input.read()
            if (mode == MODE_REGISTER) {
              _uiState.value =
                _uiState.value.copy(
                  remotePeerIp = remoteIp,
                  statusMessage = "Par Wi-Fi Direct listo para envío bidireccional ($remoteIp)",
                )
              return@use
            }
            if (mode != MODE_FILE) return@use

            val rawName = input.readUTF().ifBlank { "archivo_wifidirect" }
            val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val total = input.readLong().coerceAtLeast(0L)
            val expectedSha = input.readUTF()

            val dir = File(context.filesDir, "wifidirect_received").apply { mkdirs() }
            val dest = File(dir, safeName)
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            val buf = ByteArray(STREAM_CHUNK_BYTES)
            FileOutputStream(dest).use { fos ->
              while (received < total) {
                val read = input.read(buf, 0, minOf(buf.size.toLong(), total - received).toInt())
                if (read <= 0) break
                fos.write(buf, 0, read)
                digest.update(buf, 0, read)
                received += read
                if (total > 0L) {
                  _uiState.value =
                    _uiState.value.copy(
                      transferProgress = (received.toFloat() / total).coerceIn(0f, 1f),
                    )
                }
              }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            val ok = received == total && (expectedSha.isBlank() || actualSha.equals(expectedSha, true))
            _uiState.value =
              _uiState.value.copy(
                lastReceivedFileName = safeName,
                transferProgress = if (ok) 1f else 0f,
                statusMessage =
                  if (ok) "Recibido por Wi-Fi Direct: $safeName (SHA-256 OK)"
                  else "Archivo incompleto o corrupto: $safeName",
              )
          }
        }
      }.onFailure {
        // Closed or bind failed
      }.also {
        serverSocket = null
        isServerRunning.set(false)
      }
    }
  }

  private fun stopReceiveServer() {
    runCatching { serverSocket?.close() }
    serverSocket = null
    isServerRunning.set(false)
  }

  private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
    var name = "archivo"
    var size = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
      val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
      val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
      if (c.moveToFirst()) {
        if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
        if (sizeIdx >= 0) size = c.getLong(sizeIdx)
      }
    }
    return name to size
  }

  private fun statusLabel(status: Int): String =
    when (status) {
      WifiP2pDevice.AVAILABLE -> "Disponible"
      WifiP2pDevice.INVITED -> "Invitado"
      WifiP2pDevice.CONNECTED -> "Conectado"
      WifiP2pDevice.FAILED -> "Fallo"
      WifiP2pDevice.UNAVAILABLE -> "No disponible"
      else -> "Desconocido"
    }

  fun release() {
    stopReceiveServer()
    if (isReceiverRegistered.compareAndSet(true, false)) {
      runCatching { context.unregisterReceiver(p2pReceiver) }
    }
  }

  companion object {
    const val WIFI_DIRECT_PORT = 8988
    private const val MODE_REGISTER = 1
    private const val MODE_FILE = 2
    private const val STREAM_CHUNK_BYTES = 16 * 1024
  }
}
