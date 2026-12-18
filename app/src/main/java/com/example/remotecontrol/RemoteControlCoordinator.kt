package com.example.remotecontrol

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.data.local.FileStorageHelper
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RemoteControlCoordinator(
  private val context: Context,
  private val getLocalUserName: () -> String,
  private val getBluetoothStatusText: () -> String,
) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  val safManager = RemoteSafFileManager(appContext)
  val cameraController = RemoteCameraController(appContext)
  val deviceInfoProvider = RemoteDeviceInfoProvider(appContext)

  private var sendPacketDirect: suspend (address: String, packet: BlueChatPacket) -> Boolean = { _, _ -> false }
  private var sendSafFileToPeer: (uri: Uri, peerAddress: String, peerName: String) -> Unit = { _, _, _ -> }
  private var pauseTransferHook: (transferId: String) -> Unit = {}
  private var resumeTransferHook: (transferId: String) -> Unit = {}
  private var inAppActionHandler: suspend (actionType: String, payload: String, xNorm: Float, yNorm: Float) -> Triple<Boolean, Boolean, String> =
    { _, _, _, _ -> Triple(false, false, "Acción no enlazada") }

  private val scheduler =
    RemoteTrafficScheduler { addr, pkt -> sendPacketDirect(addr, pkt) }

  private val _uiState = MutableStateFlow(RemoteControlUiState())
  val uiState: StateFlow<RemoteControlUiState> = _uiState.asStateFlow()

  private var screenFrameSeq = 0

  init {
    RemoteProjectionBridge.queryTargetProfile = {
      val profile = scheduler.currentProfile(_uiState.value.linkRttMs)
      _uiState.update {
        it.copy(
          localStreamProfile = profile,
          droppedScreenFrames = scheduler.droppedFrameCount(),
        )
      }
      profile
    }
    RemoteProjectionBridge.onStateChanged = { active, reason ->
      _uiState.update {
        it.copy(
          isSharingLocalScreen = active,
          statusMessage = reason ?: it.statusMessage,
        )
      }
      appendAudit("Pantalla", if (active) "Transmisión MediaProjection activa." else (reason ?: "Transmisión detenida."))
    }
    RemoteProjectionBridge.onEncodedFrame = { bytes, w, h, q, fps, codec ->
      val state = _uiState.value
      val peerAddr = state.targetPeerAddress
      val sessionId = state.sessionId
      if (
        peerAddr != null &&
          sessionId != null &&
          state.isPeerConnected &&
          RemoteCapability.SCREEN in state.grantedToRemote
      ) {
        val frame =
          BlueChatPacket.RemoteScreenFrame(
            sessionId = sessionId,
            seq = ++screenFrameSeq,
            width = w,
            height = h,
            quality = q,
            targetFps = fps,
            codec = codec,
            jpegBase64 = RemoteScreenProjectionService.encodeFrameBase64(bytes),
            timestamp = System.currentTimeMillis(),
          )
        scheduler.enqueue(peerAddr, frame, RemoteTrafficPriority.LOW)
      }
    }
  }

  fun attachTransport(
    sender: suspend (address: String, packet: BlueChatPacket) -> Boolean,
    safFileSender: (uri: Uri, peerAddress: String, peerName: String) -> Unit,
    pauseTransfer: (transferId: String) -> Unit,
    resumeTransfer: (transferId: String) -> Unit,
    onInAppAction: suspend (actionType: String, payload: String, xNorm: Float, yNorm: Float) -> Triple<Boolean, Boolean, String>,
  ) {
    sendPacketDirect = sender
    sendSafFileToPeer = safFileSender
    pauseTransferHook = pauseTransfer
    resumeTransferHook = resumeTransfer
    inAppActionHandler = onInAppAction
  }

  fun selectSubTab(tab: RemoteSubTab) {
    _uiState.update { it.copy(selectedSubTab = tab) }
  }

  fun selectTargetPeer(peer: ActivePeerUi) {
    _uiState.update {
      it.copy(
        targetPeerAddress = peer.address,
        targetPeerName = peer.name,
        isPeerConnected = true,
        isLinkEncrypted = peer.isEncrypted,
        linkRttMs = peer.rttMs,
        linkRssi = peer.rssi,
        statusMessage = "Objetivo seleccionado: ${peer.name}. Solicita o aprueba permisos para iniciar.",
      )
    }
  }

  fun onPeersUpdated(peers: List<ActivePeerUi>) {
    _uiState.update { state ->
      val currentTarget = state.targetPeerAddress
      val matched =
        if (currentTarget != null) peers.firstOrNull { it.address == currentTarget }
        else peers.firstOrNull()
      if (matched == null) {
        if (state.isSharingLocalScreen) {
          RemoteScreenProjectionService.stop(appContext)
        }
        cameraController.closeCamera()
        scheduler.clearPendingMedia()
        state.copy(
          isPeerConnected = false,
          isLinkEncrypted = false,
          linkRttMs = null,
          linkRssi = null,
          isSharingLocalScreen = false,
          isViewingRemoteScreen = false,
          statusMessage =
            if (currentTarget != null) "Enlace Bluetooth perdido con ${state.targetPeerName}. Esperando reconexión."
            else "Conecta un teléfono por Bluetooth para usar Control Remoto.",
        )
      } else {
        state.copy(
          targetPeerAddress = matched.address,
          targetPeerName = matched.name,
          isPeerConnected = true,
          isLinkEncrypted = matched.isEncrypted,
          linkRttMs = matched.rttMs,
          linkRssi = matched.rssi,
        )
      }
    }
  }

  fun toggleRequestedCapability(cap: RemoteCapability) {
    _uiState.update { state ->
      val next = state.requestedCapabilities.toMutableSet()
      if (!next.add(cap)) next.remove(cap)
      state.copy(requestedCapabilities = next)
    }
  }

  fun requestRemoteSession(desiredRole: RemoteRole) {
    val state = _uiState.value
    val addr = state.targetPeerAddress
    if (addr == null || !state.isPeerConnected) {
      appendAudit("Sesión", "No hay un dispositivo conectado por Bluetooth.", isError = true)
      return
    }
    if (state.requestedCapabilities.isEmpty()) {
      appendAudit("Sesión", "Selecciona al menos una función antes de solicitar sesión.", isError = true)
      return
    }
    val sessionId = state.sessionId ?: "rc_${UUID.randomUUID().toString().take(8)}"
    val req =
      BlueChatPacket.RemoteControlRequest(
        requestId = "rcreq_${UUID.randomUUID().toString().take(8)}",
        sessionId = sessionId,
        requestedCapabilities = state.requestedCapabilities.map { it.wireName },
        desiredRole = desiredRole.name,
        requesterName = getLocalUserName(),
        timestamp = System.currentTimeMillis(),
      )
    _uiState.update {
      it.copy(
        sessionId = sessionId,
        isRequestPending = true,
        statusMessage = "Solicitud enviada a ${state.targetPeerName} (${state.requestedCapabilities.size} funciones)…",
      )
    }
    scheduler.enqueue(addr, req, RemoteTrafficPriority.HIGH)
    appendAudit("Sesión", "Solicitud enviada a ${state.targetPeerName} como ${desiredRole.label}.")
  }

  fun respondToIncomingRequest(accepted: Boolean, approvedCaps: Set<RemoteCapability>) {
    val pending = _uiState.value.pendingIncomingRequest ?: return
    val granted = if (accepted) approvedCaps else emptySet()
    val res =
      BlueChatPacket.RemoteControlResponse(
        requestId = pending.requestId,
        sessionId = pending.sessionId,
        accepted = accepted && granted.isNotEmpty(),
        grantedCapabilities = granted.map { it.wireName },
        responderRole =
          if (pending.desiredRemoteRole == RemoteRole.BIDIRECTIONAL) RemoteRole.BIDIRECTIONAL.name
          else RemoteRole.CONTROLLED.name,
        reason =
          if (accepted && granted.isNotEmpty()) "Autorizado explícitamente"
          else "Solicitud rechazada por el usuario",
        timestamp = System.currentTimeMillis(),
      )
    scheduler.enqueue(pending.peerAddress, res, RemoteTrafficPriority.HIGH)
    _uiState.update { state ->
      val newRole =
        when {
          !accepted || granted.isEmpty() -> state.localRole
          state.grantedByRemote.isNotEmpty() || pending.desiredRemoteRole == RemoteRole.BIDIRECTIONAL ->
            RemoteRole.BIDIRECTIONAL
          else -> RemoteRole.CONTROLLED
        }
      state.copy(
        sessionId = if (accepted && granted.isNotEmpty()) pending.sessionId else state.sessionId,
        targetPeerAddress = pending.peerAddress,
        targetPeerName = pending.peerName,
        isPeerConnected = true,
        grantedToRemote = if (accepted) granted else state.grantedToRemote,
        localRole = newRole,
        pendingIncomingRequest = null,
        statusMessage =
          if (accepted && granted.isNotEmpty())
            "Concediste ${granted.size} función(es) a ${pending.peerName}."
          else "Rechazaste la solicitud remota de ${pending.peerName}.",
      )
    }
    appendAudit(
      "Seguridad",
      if (accepted && granted.isNotEmpty()) "Autorizadas ${granted.joinToString { it.label }} para ${pending.peerName}."
      else "Solicitud rechazada.",
    )
    if (accepted && RemoteCapability.DEVICE_INFO in granted) {
      pushLocalDeviceInfo(pending.peerAddress, pending.sessionId, "auto")
    }
    if (accepted && RemoteCapability.FILES in granted && safManager.getAuthorizedRootName() != null) {
      scope.launch { pushLocalSafListing(pending.peerAddress, pending.sessionId, "auto", "") }
    }
  }

  fun revokeLocalCapability(cap: RemoteCapability) {
    val state = _uiState.value
    val updated = state.grantedToRemote - cap
    if (cap == RemoteCapability.SCREEN && state.isSharingLocalScreen) {
      RemoteScreenProjectionService.stop(appContext)
    }
    if (cap == RemoteCapability.CAMERA) {
      cameraController.closeCamera()
    }
    if (cap == RemoteCapability.FILES) {
      safManager.clearAuthorizedTree()
    }
    val peer = state.targetPeerAddress
    val sid = state.sessionId
    if (peer != null && sid != null) {
      scheduler.enqueue(
        peer,
        BlueChatPacket.RemoteControlRevoke(
          sessionId = sid,
          revokedCapabilities = listOf(cap.wireName),
          stopAll = false,
          reason = "Permiso ${cap.label} revocado por el usuario",
          timestamp = System.currentTimeMillis(),
        ),
        RemoteTrafficPriority.HIGH,
      )
    }
    _uiState.update {
      it.copy(
        grantedToRemote = updated,
        isSharingLocalScreen = if (cap == RemoteCapability.SCREEN) false else it.isSharingLocalScreen,
        localAuthorizedSafName = if (cap == RemoteCapability.FILES) null else it.localAuthorizedSafName,
        statusMessage = "Permiso revocado: ${cap.label}.",
      )
    }
    appendAudit("Seguridad", "Permiso revocado en tiempo real: ${cap.label}.")
  }

  fun stopAllRemote(reason: String = "Sesión detenida manualmente por el usuario.") {
    val state = _uiState.value
    RemoteScreenProjectionService.stop(appContext)
    cameraController.closeCamera()
    scheduler.clearPendingMedia()
    val peer = state.targetPeerAddress
    val sid = state.sessionId
    if (peer != null && sid != null && state.isPeerConnected) {
      scheduler.enqueue(
        peer,
        BlueChatPacket.RemoteControlRevoke(
          sessionId = sid,
          revokedCapabilities = RemoteCapability.entries.map { it.wireName },
          stopAll = true,
          reason = reason,
          timestamp = System.currentTimeMillis(),
        ),
        RemoteTrafficPriority.HIGH,
      )
    }
    _uiState.update {
      it.copy(
        localRole = RemoteRole.NONE,
        grantedByRemote = emptySet(),
        grantedToRemote = emptySet(),
        isRequestPending = false,
        isSharingLocalScreen = false,
        isViewingRemoteScreen = false,
        remoteScreenJpegBytes = null,
        localPointerVisual = null,
        statusMessage = reason,
      )
    }
    appendAudit("Seguridad", reason)
  }

  fun startLocalScreenProjection(resultCode: Int, data: Intent) {
    val state = _uiState.value
    if (RemoteCapability.SCREEN !in state.grantedToRemote) {
      appendAudit("Pantalla", "Primero autoriza la función Pantalla para el dispositivo conectado.", isError = true)
      return
    }
    RemoteScreenProjectionService.start(appContext, resultCode, data, state.targetPeerName)
  }

  fun stopLocalScreenProjection() {
    RemoteScreenProjectionService.stop(appContext)
  }

  fun sendRemoteInput(
    actionType: String,
    xNorm: Float = 0.5f,
    yNorm: Float = 0.5f,
    endXNorm: Float = xNorm,
    endYNorm: Float = yNorm,
    payload: String = "",
  ) {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.INPUT !in state.grantedByRemote) {
      _uiState.update {
        it.copy(lastInputFeedback = "El dispositivo remoto no ha autorizado Control in-app.")
      }
      return
    }
    val cmd =
      BlueChatPacket.RemoteInputCommand(
        commandId = "cmd_${UUID.randomUUID().toString().take(8)}",
        sessionId = sid,
        actionType = actionType,
        xNorm = xNorm.coerceIn(0f, 1f),
        yNorm = yNorm.coerceIn(0f, 1f),
        endXNorm = endXNorm.coerceIn(0f, 1f),
        endYNorm = endYNorm.coerceIn(0f, 1f),
        payload = payload,
      )
    scheduler.enqueue(addr, cmd, RemoteTrafficPriority.HIGH)
  }

  fun requestRemoteDeviceInfo() {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.DEVICE_INFO !in state.grantedByRemote) {
      appendAudit("Equipo", "El dispositivo remoto no ha autorizado Info del dispositivo.", isError = true)
      return
    }
    scheduler.enqueue(
      addr,
      BlueChatPacket.RemoteDeviceInfoRequest("info_${UUID.randomUUID().toString().take(6)}", sid),
      RemoteTrafficPriority.MEDIUM,
    )
  }

  fun updateDeviceInfoPolicy(transform: (RemoteDeviceInfoFieldPolicy) -> RemoteDeviceInfoFieldPolicy) {
    _uiState.update { it.copy(deviceInfoPolicy = transform(it.deviceInfoPolicy)) }
    val s = _uiState.value
    val addr = s.targetPeerAddress
    val sid = s.sessionId
    if (addr != null && sid != null && RemoteCapability.DEVICE_INFO in s.grantedToRemote) {
      pushLocalDeviceInfo(addr, sid, "policy")
    }
  }

  fun authorizeLocalSafFolder(treeUri: Uri) {
    val label = safManager.setAuthorizedTreeUri(treeUri)
    scope.launch {
      val listRes = safManager.listEntries("")
      _uiState.update {
        it.copy(
          localAuthorizedSafName = label,
          localSafEntries = listRes.getOrNull()?.second.orEmpty(),
          safError = listRes.exceptionOrNull()?.message,
        )
      }
      val s = _uiState.value
      val addr = s.targetPeerAddress
      val sid = s.sessionId
      if (addr != null && sid != null && RemoteCapability.FILES in s.grantedToRemote) {
        pushLocalSafListing(addr, sid, "folder_auth", "")
      }
    }
    appendAudit("Archivos SAF", "Carpeta autorizada mediante SAF: $label")
  }

  fun requestRemoteSafBrowse(subPath: String = "") {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.FILES !in state.grantedByRemote) {
      _uiState.update { it.copy(safError = "El par remoto no ha autorizado Archivos SAF.") }
      return
    }
    scheduler.enqueue(
      addr,
      BlueChatPacket.RemoteSafBrowseRequest("saf_${UUID.randomUUID().toString().take(6)}", sid, subPath),
      RemoteTrafficPriority.MEDIUM,
    )
  }

  fun requestPullRemoteSafFile(relativePath: String) {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.FILES !in state.grantedByRemote) {
      _uiState.update { it.copy(safError = "El par remoto no ha autorizado Archivos SAF.") }
      return
    }
    scheduler.enqueue(
      addr,
      BlueChatPacket.RemoteSafTransferControl(
        transferId = UUID.randomUUID().toString(),
        sessionId = sid,
        action = "PULL_FILE",
        filePathOrId = relativePath,
        duplicatePolicy = state.safDuplicatePolicy.wireName,
      ),
      RemoteTrafficPriority.MEDIUM,
    )
    appendAudit("Archivos SAF", "Solicitado archivo remoto: $relativePath")
  }

  fun setSafDuplicatePolicy(policy: RemoteSafDuplicatePolicy) {
    _uiState.update { it.copy(safDuplicatePolicy = policy) }
  }

  fun sendPickedFileToRemote(uri: Uri) {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    sendSafFileToPeer(uri, addr, state.targetPeerName)
    appendAudit("Archivos SAF", "Enviando archivo SAF con verificación SHA-256 a ${state.targetPeerName}.")
  }

  fun pauseTransfer(transferId: String) {
    pauseTransferHook(transferId)
  }

  fun resumeTransfer(transferId: String) {
    resumeTransferHook(transferId)
  }

  fun requestRemoteCameraList() {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.CAMERA !in state.grantedByRemote) {
      _uiState.update {
        it.copy(cameraState = it.cameraState.copy(lastError = "El par remoto no autorizó Cámara."))
      }
      return
    }
    scheduler.enqueue(
      addr,
      BlueChatPacket.RemoteCameraRequest("cam_${UUID.randomUUID().toString().take(6)}", sid, "LIST"),
      RemoteTrafficPriority.MEDIUM,
    )
  }

  fun selectCameraLens(lens: String) {
    _uiState.update { it.copy(cameraState = it.cameraState.copy(selectedLens = lens)) }
  }

  fun requestRemoteCameraCapture() {
    val state = _uiState.value
    val addr = state.targetPeerAddress ?: return
    val sid = state.sessionId ?: return
    if (RemoteCapability.CAMERA !in state.grantedByRemote) {
      _uiState.update {
        it.copy(cameraState = it.cameraState.copy(lastError = "El par remoto no autorizó Cámara."))
      }
      return
    }
    scheduler.enqueue(
      addr,
      BlueChatPacket.RemoteCameraRequest(
        requestId = "cam_${UUID.randomUUID().toString().take(6)}",
        sessionId = sid,
        action = "CAPTURE",
        lensFacing = state.cameraState.selectedLens,
      ),
      RemoteTrafficPriority.MEDIUM,
    )
    appendAudit("Cámara", "Captura remota solicitada (${state.cameraState.selectedLens}).")
  }

  fun setAppInForeground(inForeground: Boolean) {
    cameraController.isAppInForeground = inForeground
    if (!inForeground) {
      cameraController.closeCamera()
    }
    _uiState.update {
      it.copy(
        cameraState =
          it.cameraState.copy(
            isForegroundVisible = inForeground,
            isSharingLocally = if (inForeground) it.cameraState.isSharingLocally else false,
          )
      )
    }
  }

  fun handleIncomingPacket(fromAddress: String, fromName: String, packet: BlueChatPacket) {
    when (packet) {
      is BlueChatPacket.RemoteControlRequest -> {
        val caps = packet.requestedCapabilities.mapNotNull { RemoteCapability.fromWire(it) }.toSet()
        val desired =
          runCatching { RemoteRole.valueOf(packet.desiredRole) }.getOrDefault(RemoteRole.CONTROLLER)
        _uiState.update {
          it.copy(
            pendingIncomingRequest =
              PendingIncomingRemoteRequest(
                requestId = packet.requestId,
                sessionId = packet.sessionId,
                peerAddress = fromAddress,
                peerName = packet.requesterName.ifBlank { fromName },
                desiredRemoteRole = desired,
                requestedCapabilities = caps,
              )
          )
        }
        appendAudit("Seguridad", "Solicitud remota entrante de $fromName (${caps.size} funciones).")
      }

      is BlueChatPacket.RemoteControlResponse -> {
        val granted = packet.grantedCapabilities.mapNotNull { RemoteCapability.fromWire(it) }.toSet()
        _uiState.update { state ->
          val nextRole =
            when {
              !packet.accepted || granted.isEmpty() -> state.localRole
              state.grantedToRemote.isNotEmpty() -> RemoteRole.BIDIRECTIONAL
              else -> RemoteRole.CONTROLLER
            }
          state.copy(
            sessionId = packet.sessionId,
            targetPeerAddress = fromAddress,
            targetPeerName = fromName,
            isPeerConnected = true,
            isRequestPending = false,
            grantedByRemote = if (packet.accepted) granted else emptySet(),
            localRole = nextRole,
            statusMessage =
              if (packet.accepted && granted.isNotEmpty())
                "$fromName concedió: ${granted.joinToString { it.label }}"
              else "Solicitud denegada por $fromName: ${packet.reason}",
          )
        }
        appendAudit("Sesión", if (packet.accepted) "Permisos recibidos de $fromName." else "Solicitud rechazada.")
      }

      is BlueChatPacket.RemoteControlRevoke -> {
        val revoked = packet.revokedCapabilities.mapNotNull { RemoteCapability.fromWire(it) }.toSet()
        if (packet.stopAll) {
          RemoteScreenProjectionService.stop(appContext)
          cameraController.closeCamera()
          scheduler.clearPendingMedia()
        }
        _uiState.update { state ->
          state.copy(
            grantedByRemote = if (packet.stopAll) emptySet() else state.grantedByRemote - revoked,
            grantedToRemote = if (packet.stopAll) emptySet() else state.grantedToRemote,
            isViewingRemoteScreen = if (packet.stopAll || RemoteCapability.SCREEN in revoked) false else state.isViewingRemoteScreen,
            remoteScreenJpegBytes = if (packet.stopAll || RemoteCapability.SCREEN in revoked) null else state.remoteScreenJpegBytes,
            localRole = if (packet.stopAll) RemoteRole.NONE else state.localRole,
            statusMessage = packet.reason.ifBlank { "Sesión remota actualizada por $fromName." },
          )
        }
        appendAudit("Seguridad", packet.reason.ifBlank { "Permisos revocados por $fromName." })
      }

      is BlueChatPacket.RemoteScreenFrame -> {
        val state = _uiState.value
        if (RemoteCapability.SCREEN !in state.grantedByRemote) return
        val bytes = runCatching { Base64.decode(packet.jpegBase64, Base64.DEFAULT) }.getOrNull() ?: return
        _uiState.update {
          it.copy(
            isViewingRemoteScreen = true,
            remoteScreenJpegBytes = bytes,
            remoteScreenWidth = packet.width,
            remoteScreenHeight = packet.height,
            remoteScreenFps = packet.targetFps,
            remoteScreenQuality = packet.quality,
            remoteScreenCodec = packet.codec,
          )
        }
        scheduler.enqueue(
          fromAddress,
          BlueChatPacket.RemoteScreenAck(packet.sessionId, packet.seq, System.currentTimeMillis()),
          RemoteTrafficPriority.MEDIUM,
        )
      }

      is BlueChatPacket.RemoteScreenAck -> {
        val latency = (System.currentTimeMillis() - packet.receivedAtMs).coerceIn(10L, 4000L)
        _uiState.update { it.copy(linkRttMs = latency) }
      }

      is BlueChatPacket.RemoteInputCommand -> {
        val state = _uiState.value
        if (RemoteCapability.INPUT !in state.grantedToRemote) {
          scheduler.enqueue(
            fromAddress,
            BlueChatPacket.RemoteInputFeedback(
              commandId = packet.commandId,
              sessionId = packet.sessionId,
              executed = false,
              supported = true,
              message = "Bloqueado: no autorizaste Control in-app en este dispositivo.",
            ),
            RemoteTrafficPriority.HIGH,
          )
          return
        }
        scope.launch {
          val label =
            when (packet.actionType) {
              "TAP" -> "Toque remoto"
              "LONG_PRESS" -> "Pulsación prolongada"
              "SWIPE" -> "Desplazamiento"
              else -> packet.actionType
            }
          _uiState.update {
            it.copy(
              localPointerVisual =
                RemotePointerVisual(
                  xNorm = packet.xNorm,
                  yNorm = packet.yNorm,
                  actionType = packet.actionType,
                  label = label,
                  timestampMs = System.currentTimeMillis(),
                )
            )
          }
          val (executed, supported, detail) =
            inAppActionHandler(packet.actionType, packet.payload, packet.xNorm, packet.yNorm)
          val fallback =
            if (!supported)
              "Android restringe gestos sobre apps externas sin AccessibilityService (excluido por política de Google Play). Usa Navegación interna o Terminal."
            else ""
          scheduler.enqueue(
            fromAddress,
            BlueChatPacket.RemoteInputFeedback(
              commandId = packet.commandId,
              sessionId = packet.sessionId,
              executed = executed,
              supported = supported,
              message = detail,
              fallbackHint = fallback,
            ),
            RemoteTrafficPriority.HIGH,
          )
        }
      }

      is BlueChatPacket.RemoteInputFeedback -> {
        val text =
          if (packet.fallbackHint.isNotBlank()) "${packet.message} — ${packet.fallbackHint}"
          else packet.message
        _uiState.update { it.copy(lastInputFeedback = text) }
        appendAudit("Control", text, isError = !packet.executed)
      }

      is BlueChatPacket.RemoteDeviceInfoRequest -> {
        if (RemoteCapability.DEVICE_INFO !in _uiState.value.grantedToRemote) return
        pushLocalDeviceInfo(fromAddress, packet.sessionId, packet.requestId)
      }

      is BlueChatPacket.RemoteDeviceInfoResponse -> {
        val snap = RemoteDeviceInfoProvider.parseSnapshot(packet.sharedFieldsJson)
        _uiState.update { it.copy(remoteDeviceInfo = snap) }
      }

      is BlueChatPacket.RemoteCameraRequest -> {
        if (RemoteCapability.CAMERA !in _uiState.value.grantedToRemote) {
          scheduler.enqueue(
            fromAddress,
            BlueChatPacket.RemoteCameraResponse(
              requestId = packet.requestId,
              sessionId = packet.sessionId,
              success = false,
              availableCameras = emptyList(),
              activeLens = packet.lensFacing,
              width = 0,
              height = 0,
              jpegBase64 = "",
              savedFileName = "",
              errorMessage = "Cámara no autorizada por el dispositivo remoto.",
            ),
            RemoteTrafficPriority.MEDIUM,
          )
          return
        }
        scope.launch {
          when (packet.action) {
            "LIST" -> {
              val cams = cameraController.listAvailableLenses()
              scheduler.enqueue(
                fromAddress,
                BlueChatPacket.RemoteCameraResponse(
                  requestId = packet.requestId,
                  sessionId = packet.sessionId,
                  success = cams.isNotEmpty(),
                  availableCameras = cams,
                  activeLens = cams.firstOrNull() ?: "BACK",
                  width = 0,
                  height = 0,
                  jpegBase64 = "",
                  savedFileName = "",
                  errorMessage = if (cams.isEmpty()) "No hay cámaras detectadas." else "",
                ),
                RemoteTrafficPriority.MEDIUM,
              )
            }
            "STOP" -> {
              cameraController.closeCamera()
              _uiState.update { it.copy(cameraState = it.cameraState.copy(isSharingLocally = false)) }
            }
            else -> {
              _uiState.update { it.copy(cameraState = it.cameraState.copy(isSharingLocally = true)) }
              val res = cameraController.capturePhoto(packet.lensFacing)
              _uiState.update {
                it.copy(
                  cameraState =
                    it.cameraState.copy(
                      isSharingLocally = false,
                      availableCameras = res.availableCameras,
                      lastError = res.errorMessage.ifBlank { null },
                    )
                )
              }
              scheduler.enqueue(
                fromAddress,
                BlueChatPacket.RemoteCameraResponse(
                  requestId = packet.requestId,
                  sessionId = packet.sessionId,
                  success = res.success,
                  availableCameras = res.availableCameras,
                  activeLens = res.activeLens,
                  width = res.width,
                  height = res.height,
                  jpegBase64 = RemoteCameraController.encodeBase64(res.jpegBytes),
                  savedFileName = res.savedFileName,
                  errorMessage = res.errorMessage,
                ),
                RemoteTrafficPriority.MEDIUM,
              )
            }
          }
        }
      }

      is BlueChatPacket.RemoteCameraResponse -> {
        _uiState.update { state ->
          state.copy(
            cameraState =
              state.cameraState.copy(
                availableCameras = packet.availableCameras.ifEmpty { state.cameraState.availableCameras },
                selectedLens = packet.activeLens.ifBlank { state.cameraState.selectedLens },
                lastPhotoBase64 = packet.jpegBase64.ifBlank { state.cameraState.lastPhotoBase64 },
                lastPhotoSavedName = packet.savedFileName.ifBlank { state.cameraState.lastPhotoSavedName },
                lastCaptureWidth = if (packet.width > 0) packet.width else state.cameraState.lastCaptureWidth,
                lastCaptureHeight = if (packet.height > 0) packet.height else state.cameraState.lastCaptureHeight,
                lastError = packet.errorMessage.ifBlank { null },
              )
          )
        }
        if (packet.success && packet.jpegBase64.isNotBlank()) {
          appendAudit("Cámara", "Foto remota recibida (${packet.width}x${packet.height}, ${packet.savedFileName}).")
        } else if (packet.errorMessage.isNotBlank()) {
          appendAudit("Cámara", packet.errorMessage, isError = true)
        }
      }

      is BlueChatPacket.RemoteSafBrowseRequest -> {
        if (RemoteCapability.FILES !in _uiState.value.grantedToRemote) {
          scheduler.enqueue(
            fromAddress,
            BlueChatPacket.RemoteSafBrowseResponse(
              requestId = packet.requestId,
              sessionId = packet.sessionId,
              authorizedRootName = "",
              currentPath = packet.subPath,
              entriesJson = "[]",
              errorMessage = "El dispositivo no ha autorizado Archivos SAF.",
            ),
            RemoteTrafficPriority.MEDIUM,
          )
          return
        }
        scope.launch { pushLocalSafListing(fromAddress, packet.sessionId, packet.requestId, packet.subPath) }
      }

      is BlueChatPacket.RemoteSafBrowseResponse -> {
        val entries = RemoteSafFileManager.decodeEntriesJson(packet.entriesJson)
        _uiState.update {
          it.copy(
            remoteSafRootName = packet.authorizedRootName.ifBlank { null },
            remoteSafPath = packet.currentPath,
            remoteSafEntries = entries,
            safError = packet.errorMessage.ifBlank { null },
          )
        }
      }

      is BlueChatPacket.RemoteSafTransferControl -> {
        if (RemoteCapability.FILES !in _uiState.value.grantedToRemote) return
        when (packet.action) {
          "PULL_FILE" -> {
            scope.launch {
              val uri = safManager.resolveDocumentUriForPath(packet.filePathOrId)
              if (uri != null) {
                sendSafFileToPeer(uri, fromAddress, fromName)
              } else {
                appendAudit("Archivos SAF", "Archivo remoto no encontrado: ${packet.filePathOrId}", isError = true)
              }
            }
          }
          "PAUSE" -> pauseTransferHook(packet.transferId)
          "RESUME" -> resumeTransferHook(packet.transferId)
        }
      }

      else -> Unit
    }
  }

  private fun pushLocalDeviceInfo(targetAddress: String, sessionId: String, requestId: String) {
    val state = _uiState.value
    val json =
      deviceInfoProvider.collectAuthorizedJson(
        policy = state.deviceInfoPolicy,
        deviceName = getLocalUserName(),
        bluetoothStatus = getBluetoothStatusText(),
        sessionStatus = "${state.localRole.label} • Permisos=${state.grantedToRemote.size}",
      )
    scheduler.enqueue(
      targetAddress,
      BlueChatPacket.RemoteDeviceInfoResponse(requestId, sessionId, json),
      RemoteTrafficPriority.MEDIUM,
    )
  }

  private suspend fun pushLocalSafListing(
    targetAddress: String,
    sessionId: String,
    requestId: String,
    subPath: String,
  ) {
    val res = safManager.listEntries(subPath)
    val packet =
      res.fold(
        onSuccess = { (root, entries) ->
          BlueChatPacket.RemoteSafBrowseResponse(
            requestId = requestId,
            sessionId = sessionId,
            authorizedRootName = root,
            currentPath = subPath,
            entriesJson = RemoteSafFileManager.encodeEntriesJson(entries),
          )
        },
        onFailure = { err ->
          BlueChatPacket.RemoteSafBrowseResponse(
            requestId = requestId,
            sessionId = sessionId,
            authorizedRootName = safManager.getAuthorizedRootName().orEmpty(),
            currentPath = subPath,
            entriesJson = "[]",
            errorMessage = err.message ?: "Error al explorar SAF.",
          )
        },
      )
    scheduler.enqueue(targetAddress, packet, RemoteTrafficPriority.MEDIUM)
  }

  private fun appendAudit(category: String, message: String, isError: Boolean = false) {
    _uiState.update { state ->
      val entry = RemoteAuditEntry(System.currentTimeMillis(), category, message, isError)
      state.copy(auditLog = (listOf(entry) + state.auditLog).take(30))
    }
  }

  fun shutdown() {
    RemoteScreenProjectionService.stop(appContext)
    cameraController.closeCamera()
    scheduler.shutdown()
  }
}
