package com.example.bridge

import android.content.Context
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatNotifications
import com.example.bluetooth.BlueChatPacket
import com.example.security.NodeIdentityManager
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Decentralized multi-hop Bluetooth Puente coordinator.
 *
 * Uses strictly Bluetooth RFCOMM peer links provided by BluetoothChatManager (no Wi-Fi, no Wi-Fi
 * Direct, no mobile data, no external servers). Handles:
 * - Persisted 3-state BridgeMode (OFF / ON / MANUAL) + immediate revoke.
 * - Signed link-state topology dissemination across neighbors.
 * - Voluntary participation requests (auto-accept in ON, user prompt + notification in MANUAL,
 *   auto-reject in OFF).
 * - End-to-end encrypted multi-hop routing (Case A direct, Case B 1 bridge, Case C N-hop chain).
 * - Duplicate suppression, expiration, per-minute relay rate limiting, failover on disconnect,
 *   and real end-to-end ACK confirmation.
 */
class BluetoothBridgeCoordinator(
  private val context: Context?,
  private val localNodeId: String,
  private val localPublicKeyBase64: String,
  private val getLocalDisplayName: () -> String,
  private val signBytes: (ByteArray) -> String,
  private val deriveSharedSecret: (ephemeralPubKeyBase64: String) -> ByteArray,
  private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
  private val prefs =
    context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val seqCounter = AtomicLong(1L)

  private var sendToNodeOrAddress: (suspend (targetNodeOrAddr: String, packet: BlueChatPacket) -> Boolean)? =
    null
  private var directPeerAddresses: Map<String, String> = emptyMap() // nodeId -> btAddress
  private var directPeerMeta: Map<String, ActivePeerUi> = emptyMap() // nodeId -> ActivePeerUi

  private val knownNodes = ConcurrentHashMap<String, BridgeNodeInfo>()
  private val topologySeenSeq = ConcurrentHashMap<String, Long>()
  private val seenEnvelopeIds = ConcurrentHashMap<String, Long>() // id -> expiresAt
  private val pendingJoinRequestsMap = ConcurrentHashMap<String, BridgePendingJoinRequest>()
  private val authorizedRequestersMap = ConcurrentHashMap<String, BridgeAuthorizedPeer>()
  private val pendingOutgoingEnvelopes = ConcurrentHashMap<String, BlueChatPacket.BridgeRoutedEnvelope>()
  private val relayTimestamps = ArrayDeque<Long>()
  private val recordsList = ArrayList<BridgeMessageRecord>()
  private val logsList = ArrayList<BridgeConnectionLog>()
  private val stateLock = Any()

  @Volatile private var currentMode: BridgeMode = loadPersistedMode()
  @Volatile private var ttlMinutes: Int = 15
  @Volatile private var rateLimitPerMinute: Int = 30
  private var maintenanceJob: Job? = null

  private val _uiState = MutableStateFlow(BridgeUiState(localNodeId = localNodeId, mode = currentMode))
  val uiState: StateFlow<BridgeUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
  val events: SharedFlow<String> = _events.asSharedFlow()

  init {
    loadPersistedAuthorizedPeers()
    startMaintenanceLoop()
    rebuildUiState(statusBanner = bannerForMode(currentMode))
  }

  fun attachTransport(
    sendPacket: suspend (targetNodeOrAddr: String, packet: BlueChatPacket) -> Boolean,
  ) {
    sendToNodeOrAddress = sendPacket
  }

  fun startMaintenanceLoop() {
    if (maintenanceJob?.isActive == true) return
    maintenanceJob =
      scope.launch {
        while (isActive) {
          delay(MAINTENANCE_INTERVAL_MS)
          runMaintenanceTick()
        }
      }
  }

  fun shutdown() {
    maintenanceJob?.cancel()
    maintenanceJob = null
    scope.cancel()
  }

  fun canRelayTrafficFrom(originNodeId: String): Boolean =
    when (currentMode) {
      BridgeMode.ON -> true
      BridgeMode.MANUAL ->
        originNodeId.isNotBlank() && authorizedRequestersMap.containsKey(originNodeId)
      BridgeMode.OFF -> false
    }

  fun setBridgeMode(newMode: BridgeMode) {
    val previous = currentMode
    currentMode = newMode
    prefs?.edit()?.putString(KEY_BRIDGE_MODE, newMode.wireName)?.apply()
    if (newMode == BridgeMode.OFF) {
      pendingJoinRequestsMap.clear()
    }
    appendLog(
      event = "Modo cambiado: ${newMode.labelEs}",
      detail = "Anterior: ${previous.labelEs}. ${newMode.shortDescEs}",
    )
    rebuildUiState(statusBanner = bannerForMode(newMode))
    scope.launch { broadcastLocalTopology() }
  }

  fun revokeAuthorizedRequester(nodeId: String) {
    val removed = authorizedRequestersMap.remove(nodeId) ?: return
    persistAuthorizedPeers()
    appendLog(
      event = "Autorización revocada",
      detail = "${removed.displayName} (${shortId(nodeId)}) ya no puede usar este puente.",
    )
    rebuildUiState(statusBanner = "Permiso revocado para ${removed.displayName}.")
    scope.launch { broadcastLocalTopology() }
  }

  fun clearAllAuthorizedRequesters() {
    authorizedRequestersMap.clear()
    persistAuthorizedPeers()
    appendLog(
      event = "Autorizaciones limpiadas",
      detail = "Se revocaron todos los dispositivos autorizados en modo Manual.",
    )
    rebuildUiState(statusBanner = "Todas las autorizaciones de puente fueron revocadas.")
    scope.launch { broadcastLocalTopology() }
  }

  fun setTtlMinutes(minutes: Int) {
    ttlMinutes = minutes.coerceIn(1, 120)
    rebuildUiState()
  }

  fun onPeersUpdated(peers: List<ActivePeerUi>) {
    val prevIds = directPeerAddresses.keys.toSet()
    val newAddrMap = LinkedHashMap<String, String>()
    val newMetaMap = LinkedHashMap<String, ActivePeerUi>()
    val now = nowMs()

    peers.forEach { peer ->
      val nid = peer.nodeId.ifBlank { peer.address }
      newAddrMap[nid] = peer.address
      newMetaMap[nid] = peer
      val existing = knownNodes[nid]
      knownNodes[nid] =
        (existing
          ?: BridgeNodeInfo(
            nodeId = nid,
            displayName = peer.name,
            publicKeyBase64 = "",
            mode = BridgeMode.OFF,
            isDirectNeighbor = true,
            lastSeenMs = now,
            rssi = peer.rssi,
          ))
          .copy(
            displayName = peer.name.ifBlank { existing?.displayName ?: shortId(nid) },
            isDirectNeighbor = true,
            lastSeenMs = now,
            rssi = peer.rssi ?: existing?.rssi,
          )
    }

    // Mark dropped direct peers
    val droppedIds = prevIds - newAddrMap.keys
    val addedIds = newAddrMap.keys - prevIds
    droppedIds.forEach { nid ->
      knownNodes[nid]?.let { old ->
        knownNodes[nid] = old.copy(isDirectNeighbor = false, lastSeenMs = now)
      }
      appendLog(
        event = "Nodo desconectado",
        detail = "${directPeerMeta[nid]?.name ?: shortId(nid)} salió de alcance directo.",
      )
    }
    addedIds.forEach { nid ->
      appendLog(
        event = "Enlace Bluetooth directo",
        detail = "${newMetaMap[nid]?.name ?: shortId(nid)} conectado por RFCOMM.",
      )
    }

    directPeerAddresses = newAddrMap
    directPeerMeta = newMetaMap

    rebuildUiState()

    if (addedIds.isNotEmpty() || droppedIds.isNotEmpty()) {
      scope.launch {
        broadcastLocalTopology()
        if (droppedIds.isNotEmpty() || addedIds.isNotEmpty()) {
          reattemptPendingEnvelopes()
        }
      }
    }
  }

  suspend fun broadcastLocalTopology() {
    val sender = sendToNodeOrAddress ?: return
    val neighbors = directPeerAddresses.keys.sorted()
    if (neighbors.isEmpty()) return
    val ts = nowMs()
    val seq = seqCounter.incrementAndGet()
    val authIds =
      if (currentMode == BridgeMode.MANUAL) authorizedRequestersMap.keys.sorted() else emptyList()
    val displayName = getLocalDisplayName()
    val statement =
      buildTopologyStatement(
        originNodeId = localNodeId,
        displayName = displayName,
        mode = currentMode.wireName,
        neighbors = neighbors,
        authorizedRequesterIds = authIds,
        timestamp = ts,
        seq = seq,
      )
    val packet =
      BlueChatPacket.BridgeTopologyAnnounce(
        originNodeId = localNodeId,
        displayName = displayName,
        publicKeyBase64 = localPublicKeyBase64,
        bridgeMode = currentMode.wireName,
        neighbors = neighbors,
        authorizedRequesterIds = authIds,
        timestamp = ts,
        seq = seq,
        hopCount = 0,
        visitedNodeIds = listOf(localNodeId),
        signatureBase64 = signBytes(statement.toByteArray(StandardCharsets.UTF_8)),
      )
    neighbors.forEach { nid ->
      val targetAddr = directPeerAddresses[nid] ?: nid
      sender(targetAddr, packet)
    }
  }

  suspend fun handleIncomingPacket(
    fromAddress: String,
    fromName: String,
    fromNodeId: String,
    packet: BlueChatPacket,
  ) {
    val effectiveFromNodeId = fromNodeId.ifBlank { fromAddress }
    when (packet) {
      is BlueChatPacket.BridgeTopologyAnnounce ->
        handleTopologyAnnounce(effectiveFromNodeId, packet)
      is BlueChatPacket.BridgeJoinRequest ->
        handleJoinRequest(effectiveFromNodeId, fromName, packet)
      is BlueChatPacket.BridgeJoinResponse ->
        handleJoinResponse(packet)
      is BlueChatPacket.BridgeRoutedEnvelope ->
        handleRoutedEnvelope(effectiveFromNodeId, packet)
      else -> Unit
    }
  }

  private suspend fun handleTopologyAnnounce(
    fromNodeId: String,
    announce: BlueChatPacket.BridgeTopologyAnnounce,
  ) {
    if (announce.originNodeId.isBlank() || announce.originNodeId == localNodeId) return
    if (announce.originNodeId in announce.visitedNodeIds && announce.visitedNodeIds.size > 1) {
      // Allow origin being first entry only
      if (announce.visitedNodeIds.firstOrNull() != announce.originNodeId) return
    }
    if (localNodeId in announce.visitedNodeIds) return

    val now = nowMs()
    if (now - announce.timestamp > TOPOLOGY_STALE_MS) return

    // Verify signature when public key is present
    if (announce.publicKeyBase64.isNotBlank()) {
      val derived =
        NodeIdentityManager.deriveNodeIdFromPublicKeyBase64(announce.publicKeyBase64) ?: return
      if (!derived.equals(announce.originNodeId, ignoreCase = true)) return
      val statement =
        buildTopologyStatement(
          originNodeId = announce.originNodeId,
          displayName = announce.displayName,
          mode = announce.bridgeMode,
          neighbors = announce.neighbors,
          authorizedRequesterIds = announce.authorizedRequesterIds,
          timestamp = announce.timestamp,
          seq = announce.seq,
        )
      val valid =
        NodeIdentityManager.verifySignature(
          publicKeyBase64 = announce.publicKeyBase64,
          payload = statement.toByteArray(StandardCharsets.UTF_8),
          signatureBase64 = announce.signatureBase64,
        )
      if (!valid) return
    }

    val prevSeq = topologySeenSeq[announce.originNodeId] ?: 0L
    if (announce.seq <= prevSeq && announce.seq > 0L) return
    topologySeenSeq[announce.originNodeId] = announce.seq

    val mode = BridgeMode.fromWire(announce.bridgeMode)
    val isDirect = announce.originNodeId in directPeerAddresses
    val existing = knownNodes[announce.originNodeId]
    knownNodes[announce.originNodeId] =
      BridgeNodeInfo(
        nodeId = announce.originNodeId,
        displayName = announce.displayName.ifBlank { existing?.displayName ?: shortId(announce.originNodeId) },
        publicKeyBase64 = announce.publicKeyBase64.ifBlank { existing?.publicKeyBase64.orEmpty() },
        mode = mode,
        isDirectNeighbor = isDirect,
        neighbors = announce.neighbors.toSet(),
        authorizedRequesterIds = announce.authorizedRequesterIds.toSet(),
        lastSeenMs = now,
        lastSeq = announce.seq,
        rssi = existing?.rssi ?: directPeerMeta[announce.originNodeId]?.rssi,
      )

    rebuildUiState()

    // Forward topology announcements only if this node participates as a bridge (ON or MANUAL with auth)
    // OR strictly to neighbors if needed? Respect OFF mode: do not relay announcements either.
    val canPropagate =
      currentMode == BridgeMode.ON ||
        (currentMode == BridgeMode.MANUAL && authorizedRequestersMap.isNotEmpty())
    if (canPropagate) {
      val sender = sendToNodeOrAddress ?: return
      val updatedVisited = announce.visitedNodeIds + localNodeId
      val forwarded =
        announce.copy(
          hopCount = announce.hopCount + 1,
          visitedNodeIds = updatedVisited,
        )
      directPeerAddresses.keys
        .filter { it != fromNodeId && it !in updatedVisited }
        .forEach { neighborId ->
          sender(directPeerAddresses[neighborId] ?: neighborId, forwarded)
        }
    }

    reattemptPendingEnvelopes()
  }

  suspend fun requestBridgeParticipation(targetBridgeNodeId: String): Result<String> {
    val sender = sendToNodeOrAddress
      ?: return Result.failure(IllegalStateException("Transporte Bluetooth no disponible."))
    val targetInfo = knownNodes[targetBridgeNodeId]
      ?: return Result.failure(IllegalArgumentException("Nodo puente desconocido."))
    val req =
      BlueChatPacket.BridgeJoinRequest(
        requestId = UUID.randomUUID().toString(),
        requesterNodeId = localNodeId,
        requesterName = getLocalDisplayName(),
        requesterPublicKeyBase64 = localPublicKeyBase64,
        targetBridgeNodeId = targetBridgeNodeId,
        timestamp = nowMs(),
      )
    val nextHop =
      if (targetBridgeNodeId in directPeerAddresses) targetBridgeNodeId
      else findAnyRouteNextHop(targetBridgeNodeId)
        ?: return Result.failure(IllegalStateException("Sin enlace Bluetooth hacia ${targetInfo.displayName}."))
    val ok = sender(directPeerAddresses[nextHop] ?: nextHop, req)
    return if (ok) {
      appendLog(
        event = "Solicitud de puente enviada",
        detail = "Esperando autorización de ${targetInfo.displayName} (${targetInfo.mode.labelEs}).",
      )
      rebuildUiState()
      Result.success("Solicitud enviada a ${targetInfo.displayName}.")
    } else {
      Result.failure(IllegalStateException("No se pudo enviar la solicitud por Bluetooth."))
    }
  }

  private suspend fun handleJoinRequest(
    fromNodeId: String,
    fromName: String,
    request: BlueChatPacket.BridgeJoinRequest,
  ) {
    val sender = sendToNodeOrAddress ?: return
    if (request.targetBridgeNodeId != localNodeId) {
      // Forward if we can relay toward the target bridge
      if (currentMode == BridgeMode.ON || authorizedRequestersMap.containsKey(request.requesterNodeId)) {
        val nextHop = findAnyRouteNextHop(request.targetBridgeNodeId, excluded = setOf(fromNodeId))
        if (nextHop != null) {
          sender(directPeerAddresses[nextHop] ?: nextHop, request)
        }
      }
      return
    }

    when (currentMode) {
      BridgeMode.OFF -> {
        val res =
          BlueChatPacket.BridgeJoinResponse(
            requestId = request.requestId,
            bridgeNodeId = localNodeId,
            bridgeName = getLocalDisplayName(),
            accepted = false,
            mode = currentMode.wireName,
            reason = "Este teléfono tiene Bluetooth Puente en modo APAGADO.",
            timestamp = nowMs(),
          )
        sender(directPeerAddresses[fromNodeId] ?: fromNodeId, res)
        appendLog(
          event = "Solicitud rechazada (Apagado)",
          detail = "${request.requesterName.ifBlank { fromName }} solicitó puente.",
        )
        rebuildUiState()
      }
      BridgeMode.ON -> {
        val res =
          BlueChatPacket.BridgeJoinResponse(
            requestId = request.requestId,
            bridgeNodeId = localNodeId,
            bridgeName = getLocalDisplayName(),
            accepted = true,
            mode = currentMode.wireName,
            reason = "Aceptado automáticamente (modo PRENDIDO).",
            timestamp = nowMs(),
          )
        sender(directPeerAddresses[fromNodeId] ?: fromNodeId, res)
        appendLog(
          event = "Solicitud aceptada (Prendido)",
          detail = "${request.requesterName.ifBlank { fromName }} conectado al puente.",
        )
        rebuildUiState()
      }
      BridgeMode.MANUAL -> {
        if (authorizedRequestersMap.containsKey(request.requesterNodeId)) {
          val res =
            BlueChatPacket.BridgeJoinResponse(
              requestId = request.requestId,
              bridgeNodeId = localNodeId,
              bridgeName = getLocalDisplayName(),
              accepted = true,
              mode = currentMode.wireName,
              reason = "Dispositivo previamente autorizado en modo MANUAL.",
              timestamp = nowMs(),
            )
          sender(directPeerAddresses[fromNodeId] ?: fromNodeId, res)
          return
        }
        val pending =
          BridgePendingJoinRequest(
            requestId = request.requestId,
            requesterNodeId = request.requesterNodeId,
            requesterName = request.requesterName.ifBlank { fromName.ifBlank { shortId(request.requesterNodeId) } },
            requesterPublicKeyBase64 = request.requesterPublicKeyBase64,
            receivedAtMs = nowMs(),
          )
        pendingJoinRequestsMap[request.requestId] = pending
        appendLog(
          event = "Solicitud pendiente (Manual)",
          detail = "${pending.requesterName} solicita usar este teléfono como puente.",
        )
        context?.let { ctx ->
          BlueChatNotifications.notifyBridgeJoinRequest(
            context = ctx,
            requesterName = pending.requesterName,
            requestId = pending.requestId,
          )
        }
        _events.tryEmit("Solicitud Bluetooth Puente de ${pending.requesterName}. Revisa para aprobar o rechazar.")
        rebuildUiState(statusBanner = "Tienes ${pendingJoinRequestsMap.size} solicitud(es) de puente pendiente(s).")
      }
    }
  }

  fun respondToJoinRequest(requestId: String, accepted: Boolean) {
    val pending = pendingJoinRequestsMap.remove(requestId) ?: return
    if (accepted) {
      authorizedRequestersMap[pending.requesterNodeId] =
        BridgeAuthorizedPeer(
          nodeId = pending.requesterNodeId,
          displayName = pending.requesterName,
          authorizedAtMs = nowMs(),
        )
      persistAuthorizedPeers()
    }
    appendLog(
      event = if (accepted) "Puente autorizado (Manual)" else "Puente rechazado (Manual)",
      detail = "${pending.requesterName} (${shortId(pending.requesterNodeId)}).",
    )
    rebuildUiState(
      statusBanner =
        if (accepted) "${pending.requesterName} autorizado para retransmitir por este teléfono."
        else "Solicitud de ${pending.requesterName} rechazada.",
    )
    scope.launch {
      val res =
        BlueChatPacket.BridgeJoinResponse(
          requestId = pending.requestId,
          bridgeNodeId = localNodeId,
          bridgeName = getLocalDisplayName(),
          accepted = accepted,
          mode = currentMode.wireName,
          reason =
            if (accepted) "Autorizado manualmente por el usuario."
            else "Rechazado manualmente por el usuario.",
          timestamp = nowMs(),
        )
      val nextHop = findAnyRouteNextHop(pending.requesterNodeId)
      if (nextHop != null) {
        sendToNodeOrAddress?.invoke(directPeerAddresses[nextHop] ?: nextHop, res)
      }
      broadcastLocalTopology()
    }
  }

  private fun handleJoinResponse(response: BlueChatPacket.BridgeJoinResponse) {
    val existing = knownNodes[response.bridgeNodeId]
    if (existing != null) {
      val updatedAuth =
        if (response.accepted) existing.authorizedRequesterIds + localNodeId
        else existing.authorizedRequesterIds - localNodeId
      knownNodes[response.bridgeNodeId] =
        existing.copy(
          displayName = response.bridgeName.ifBlank { existing.displayName },
          mode = BridgeMode.fromWire(response.mode),
          authorizedRequesterIds = updatedAuth,
          lastSeenMs = nowMs(),
        )
    }
    val verb = if (response.accepted) "aceptó" else "rechazó"
    appendLog(
      event = "Respuesta de puente",
      detail = "${response.bridgeName} $verb: ${response.reason}",
    )
    _events.tryEmit("${response.bridgeName} $verb la solicitud de puente.")
    rebuildUiState()
    if (response.accepted) {
      scope.launch { reattemptPendingEnvelopes() }
    }
  }

  fun previewRouteFor(recipientNodeId: String): BridgeRoutePreview {
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val route =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = recipientNodeId,
        requesterNodeId = localNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
      )
    return BridgeRouter.classifyRoute(recipientNodeId, route)
  }

  fun getUnauthorizedManualBridges(): List<BridgeNodeInfo> {
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    return BridgeRouter.findUnauthorizedManualBridges(
      localNodeId = localNodeId,
      requesterNodeId = localNodeId,
      nodesById = knownNodes,
      adjacency = adjacency,
    )
  }

  suspend fun sendEncryptedMessage(
    recipientNodeId: String,
    plaintext: String,
    overrideRecipientPubKey: String? = null,
    customTtlMinutes: Int? = null,
  ): Result<BridgeMessageRecord> {
    val trimmed = plaintext.trim()
    if (trimmed.isEmpty()) {
      return Result.failure(IllegalArgumentException("Escribe un mensaje antes de enviar."))
    }
    val recipient = knownNodes[recipientNodeId]
    val recipientPubKey = overrideRecipientPubKey?.takeIf { it.isNotBlank() }
      ?: recipient?.publicKeyBase64.orEmpty()
    if (recipientPubKey.isBlank()) {
      return Result.failure(
        IllegalStateException("Aún no se recibió la clave pública de ${recipient?.displayName ?: shortId(recipientNodeId)}.")
      )
    }

    val now = nowMs()
    val ttlMs = (customTtlMinutes ?: ttlMinutes).coerceIn(1, 120) * 60_000L
    val expiresAt = now + ttlMs
    val messageId = UUID.randomUUID().toString()
    val sealed =
      runCatching {
        BridgeEndToEndCipher.sealPayload(
          messageId = messageId,
          senderNodeId = localNodeId,
          recipientNodeId = recipientNodeId,
          recipientPublicKeyBase64 = recipientPubKey,
          plaintext = trimmed,
          createdAt = now,
          expiresAt = expiresAt,
          isAck = false,
          ackForMessageId = "",
          signBytes = signBytes,
        )
      }.getOrElse { err ->
        return Result.failure(err)
      }

    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val route =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = recipientNodeId,
        requesterNodeId = localNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
      )
    val envelope =
      BlueChatPacket.BridgeRoutedEnvelope(
        messageId = messageId,
        senderNodeId = localNodeId,
        senderName = getLocalDisplayName(),
        senderPublicKeyBase64 = localPublicKeyBase64,
        recipientNodeId = recipientNodeId,
        ephemeralPubKeyBase64 = sealed.ephemeralPubKeyBase64,
        ivBase64 = sealed.ivBase64,
        ciphertextBase64 = sealed.ciphertextBase64,
        plannedRoute = route ?: emptyList(),
        visitedNodeIds = listOf(localNodeId),
        hopCount = 0,
        createdAt = now,
        expiresAt = expiresAt,
        isAck = false,
        ackForMessageId = "",
        signatureBase64 = sealed.signatureBase64,
      )
    seenEnvelopeIds[messageId] = expiresAt

    val recipientName = recipient?.displayName ?: shortId(recipientNodeId)
    val sentOk =
      if (route != null && route.size >= 2) {
        val nextHop = route[1]
        val ok = sendToNodeOrAddress?.invoke(directPeerAddresses[nextHop] ?: nextHop, envelope) == true
        if (ok) true else tryFailoverSend(envelope, excluded = setOf(nextHop))
      } else {
        false
      }

    val status =
      when {
        sentOk -> BridgeMessageStatus.IN_TRANSIT
        route == null -> BridgeMessageStatus.UNREACHABLE
        else -> BridgeMessageStatus.PENDING
      }
    if (!sentOk || status == BridgeMessageStatus.IN_TRANSIT) {
      pendingOutgoingEnvelopes[messageId] = envelope
    }

    val routePreview = BridgeRouter.classifyRoute(recipientNodeId, route)
    val note =
      when {
        sentOk -> "Ruta: ${routePreview.routeCase.labelEs} (${route?.size?.minus(1) ?: 0} salto(s)). Esperando ACK real."
        route == null -> "Destinatario inalcanzable ahora; guardado en cola hasta que exista ruta o caduque."
        else -> "Fallo al escribir en el primer enlace Bluetooth; en cola para reintento."
      }

    val record =
      BridgeMessageRecord(
        messageId = messageId,
        senderNodeId = localNodeId,
        senderName = getLocalDisplayName(),
        recipientNodeId = recipientNodeId,
        recipientName = recipientName,
        direction = BridgeMessageDirection.OUTGOING,
        status = status,
        previewText = trimmed,
        routePath = route ?: listOf(localNodeId),
        hopCount = (route?.size?.minus(1) ?: 0).coerceAtLeast(0),
        createdAtMs = now,
        expiresAtMs = expiresAt,
        note = note,
      )
    synchronized(stateLock) {
      recordsList.add(0, record)
      if (recordsList.size > MAX_RECORDS) recordsList.removeAt(recordsList.lastIndex)
    }
    appendLog(
      event = if (sentOk) "Mensaje cifrado enviado" else "Mensaje pendiente",
      detail = "Para $recipientName • $note",
    )
    rebuildUiState()
    return Result.success(record)
  }

  private suspend fun handleRoutedEnvelope(
    fromNodeId: String,
    envelope: BlueChatPacket.BridgeRoutedEnvelope,
  ) {
    val now = nowMs()
    if (envelope.messageId.isBlank() || envelope.senderNodeId.isBlank() || envelope.recipientNodeId.isBlank()) {
      return
    }
    // Check expiration
    if (envelope.expiresAt <= now) {
      appendLog(
        event = "Paquete caducado descartado",
        detail = "ID ${envelope.messageId.take(8)} superó su tiempo de vida.",
      )
      rebuildUiState()
      return
    }
    // Loop / duplicate suppression
    if (localNodeId in envelope.visitedNodeIds) return
    val prevSeen = seenEnvelopeIds.putIfAbsent(envelope.messageId, envelope.expiresAt)
    if (prevSeen != null) return

    // Always verify sender's signature over protected ciphertext/metadata before accepting or relaying
    val validProtected =
      BridgeEndToEndCipher.verifyProtectedFields(
        messageId = envelope.messageId,
        senderNodeId = envelope.senderNodeId,
        senderPublicKeyBase64 = envelope.senderPublicKeyBase64,
        recipientNodeId = envelope.recipientNodeId,
        ephemeralPubKeyBase64 = envelope.ephemeralPubKeyBase64,
        ivBase64 = envelope.ivBase64,
        ciphertextBase64 = envelope.ciphertextBase64,
        createdAt = envelope.createdAt,
        expiresAt = envelope.expiresAt,
        isAck = envelope.isAck,
        ackForMessageId = envelope.ackForMessageId,
        signatureBase64 = envelope.signatureBase64,
      )
    if (!validProtected) {
      appendLog(
        event = "Paquete alterado bloqueado",
        detail = "Firma E2E inválida para ID ${envelope.messageId.take(8)}.",
      )
      rebuildUiState()
      return
    }

    // Cache sender public key for ACK replies
    if (envelope.senderNodeId != localNodeId && envelope.senderPublicKeyBase64.isNotBlank()) {
      val prev = knownNodes[envelope.senderNodeId]
      knownNodes[envelope.senderNodeId] =
        (prev
          ?: BridgeNodeInfo(
            nodeId = envelope.senderNodeId,
            displayName = envelope.senderName.ifBlank { shortId(envelope.senderNodeId) },
            publicKeyBase64 = envelope.senderPublicKeyBase64,
            mode = BridgeMode.OFF,
            isDirectNeighbor = envelope.senderNodeId in directPeerAddresses,
            lastSeenMs = now,
          ))
          .copy(
            displayName = envelope.senderName.ifBlank { prev?.displayName ?: shortId(envelope.senderNodeId) },
            publicKeyBase64 = envelope.senderPublicKeyBase64,
            lastSeenMs = now,
          )
    }

    // Are we the intended recipient?
    if (envelope.recipientNodeId == localNodeId) {
      handleEnvelopeForLocalNode(envelope, now)
      return
    }

    // Otherwise we are an intermediate bridge relay — strictly enforce bridge mode & permissions
    val allowedToRelay =
      when (currentMode) {
        BridgeMode.OFF -> false
        BridgeMode.ON -> true
        BridgeMode.MANUAL ->
          authorizedRequestersMap.containsKey(envelope.senderNodeId) ||
            (envelope.isAck && authorizedRequestersMap.containsKey(envelope.recipientNodeId))
      }
    if (!allowedToRelay) {
      appendLog(
        event = "Retransmisión denegada (${currentMode.labelEs})",
        detail = "Paquete ${envelope.messageId.take(8)} de ${envelope.senderName.ifBlank { shortId(envelope.senderNodeId) }} no retransmitido.",
      )
      rebuildUiState()
      return
    }

    if (!consumeRelayRateLimit(now)) {
      appendLog(
        event = "Límite de tráfico alcanzado",
        detail = "Se limitó el reenvío (${rateLimitPerMinute}/min) para proteger el enlace Bluetooth.",
      )
      rebuildUiState()
      return
    }

    val updatedVisited = envelope.visitedNodeIds + localNodeId
    val forwarded =
      envelope.copy(
        visitedNodeIds = updatedVisited,
        hopCount = envelope.hopCount + 1,
      )

    val nextHop = selectNextRelayHop(forwarded, fromNodeId, updatedVisited.toSet())
    val sentOk =
      if (nextHop != null) {
        sendToNodeOrAddress?.invoke(directPeerAddresses[nextHop] ?: nextHop, forwarded) == true
      } else {
        false
      }

    val senderDisplay = knownNodes[envelope.senderNodeId]?.displayName ?: envelope.senderName.ifBlank { shortId(envelope.senderNodeId) }
    val recipientDisplay = knownNodes[envelope.recipientNodeId]?.displayName ?: shortId(envelope.recipientNodeId)

    synchronized(stateLock) {
      recordsList.add(
        0,
        BridgeMessageRecord(
          messageId = envelope.messageId,
          senderNodeId = envelope.senderNodeId,
          senderName = senderDisplay,
          recipientNodeId = envelope.recipientNodeId,
          recipientName = recipientDisplay,
          direction = BridgeMessageDirection.RELAYED,
          status = if (sentOk) BridgeMessageStatus.RELAYED else BridgeMessageStatus.UNREACHABLE,
          previewText =
            if (envelope.isAck) "[ACK cifrado — contenido oculto]"
            else "[Cifrado E2E — este puente no puede leerlo]",
          routePath = updatedVisited + listOfNotNull(nextHop),
          hopCount = forwarded.hopCount,
          createdAtMs = envelope.createdAt,
          expiresAtMs = envelope.expiresAt,
          note =
            if (sentOk) "Reenviado cifrado a ${knownNodes[nextHop]?.displayName ?: shortId(nextHop.orEmpty())}"
            else "Sin siguiente salto disponible para completar el envío.",
        ),
      )
      if (recordsList.size > MAX_RECORDS) recordsList.removeAt(recordsList.lastIndex)
    }
    appendLog(
      event = if (sentOk) "Paquete retransmitido" else "Retransmisión sin ruta",
      detail = "${shortId(envelope.senderNodeId)} → ${shortId(envelope.recipientNodeId)} (${forwarded.hopCount} salto(s)).",
    )
    rebuildUiState()
  }

  private suspend fun handleEnvelopeForLocalNode(
    envelope: BlueChatPacket.BridgeRoutedEnvelope,
    now: Long,
  ) {
    val opened =
      BridgeEndToEndCipher.openPayload(
        messageId = envelope.messageId,
        senderNodeId = envelope.senderNodeId,
        senderPublicKeyBase64 = envelope.senderPublicKeyBase64,
        recipientNodeId = envelope.recipientNodeId,
        ephemeralPubKeyBase64 = envelope.ephemeralPubKeyBase64,
        ivBase64 = envelope.ivBase64,
        ciphertextBase64 = envelope.ciphertextBase64,
        createdAt = envelope.createdAt,
        expiresAt = envelope.expiresAt,
        isAck = envelope.isAck,
        ackForMessageId = envelope.ackForMessageId,
        signatureBase64 = envelope.signatureBase64,
        deriveSharedSecret = deriveSharedSecret,
      )
    val plaintext =
      opened.getOrElse { err ->
        appendLog(
          event = "Fallo al descifrar E2E",
          detail = err.message ?: "Error de integridad",
        )
        rebuildUiState()
        return
      }

    val finalPath = envelope.visitedNodeIds + localNodeId
    if (envelope.isAck && envelope.ackForMessageId.isNotBlank()) {
      pendingOutgoingEnvelopes.remove(envelope.ackForMessageId)
      synchronized(stateLock) {
        val idx = recordsList.indexOfFirst { it.messageId == envelope.ackForMessageId }
        if (idx >= 0) {
          val old = recordsList[idx]
          recordsList[idx] =
            old.copy(
              status = BridgeMessageStatus.DELIVERED,
              ackReceivedAtMs = now,
              note = "Entrega confirmada con ACK E2E real (${envelope.hopCount + 1} salto(s) de retorno).",
            )
        }
      }
      appendLog(
        event = "ACK real recibido",
        detail = "Mensaje ${envelope.ackForMessageId.take(8)} confirmado por ${envelope.senderName.ifBlank { shortId(envelope.senderNodeId) }}.",
      )
      _events.tryEmit("Entrega confirmada por ${envelope.senderName.ifBlank { shortId(envelope.senderNodeId) }}!")
      rebuildUiState()
      return
    }

    // Regular incoming E2E message
    val record =
      BridgeMessageRecord(
        messageId = envelope.messageId,
        senderNodeId = envelope.senderNodeId,
        senderName = envelope.senderName.ifBlank { shortId(envelope.senderNodeId) },
        recipientNodeId = localNodeId,
        recipientName = getLocalDisplayName(),
        direction = BridgeMessageDirection.INCOMING,
        status = BridgeMessageStatus.RECEIVED,
        previewText = plaintext,
        routePath = finalPath,
        hopCount = (finalPath.size - 1).coerceAtLeast(1),
        createdAtMs = envelope.createdAt,
        expiresAtMs = envelope.expiresAt,
        note = "Descifrado solo en destino • ${finalPath.size - 1} salto(s).",
      )
    synchronized(stateLock) {
      recordsList.add(0, record)
      if (recordsList.size > MAX_RECORDS) recordsList.removeAt(recordsList.lastIndex)
    }
    appendLog(
      event = "Mensaje E2E recibido",
      detail = "De ${record.senderName} vía ${record.hopCount} salto(s).",
    )
    _events.tryEmit("Bluetooth Puente: mensaje cifrado de ${record.senderName}.")
    rebuildUiState()

    // Send real E2E-encrypted delivery ACK back to the sender
    sendRealAckBack(envelope.messageId, envelope.senderNodeId, envelope.senderPublicKeyBase64)
  }

  private suspend fun sendRealAckBack(
    originalMessageId: String,
    senderNodeId: String,
    senderPublicKeyBase64: String,
  ) {
    val now = nowMs()
    val expiresAt = now + (ttlMinutes * 60_000L)
    val ackId = "ack_${UUID.randomUUID()}"
    val sealed =
      runCatching {
        BridgeEndToEndCipher.sealPayload(
          messageId = ackId,
          senderNodeId = localNodeId,
          recipientNodeId = senderNodeId,
          recipientPublicKeyBase64 = senderPublicKeyBase64,
          plaintext = "ACK:$originalMessageId",
          createdAt = now,
          expiresAt = expiresAt,
          isAck = true,
          ackForMessageId = originalMessageId,
          signBytes = signBytes,
        )
      }.getOrNull() ?: return

    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val route =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = senderNodeId,
        requesterNodeId = localNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
        isAckReturn = true,
      ) ?: return

    if (route.size < 2) return
    val ackEnvelope =
      BlueChatPacket.BridgeRoutedEnvelope(
        messageId = ackId,
        senderNodeId = localNodeId,
        senderName = getLocalDisplayName(),
        senderPublicKeyBase64 = localPublicKeyBase64,
        recipientNodeId = senderNodeId,
        ephemeralPubKeyBase64 = sealed.ephemeralPubKeyBase64,
        ivBase64 = sealed.ivBase64,
        ciphertextBase64 = sealed.ciphertextBase64,
        plannedRoute = route,
        visitedNodeIds = listOf(localNodeId),
        hopCount = 0,
        createdAt = now,
        expiresAt = expiresAt,
        isAck = true,
        ackForMessageId = originalMessageId,
        signatureBase64 = sealed.signatureBase64,
      )
    seenEnvelopeIds[ackId] = expiresAt
    val nextHop = route[1]
    sendToNodeOrAddress?.invoke(directPeerAddresses[nextHop] ?: nextHop, ackEnvelope)
  }

  private fun selectNextRelayHop(
    forwarded: BlueChatPacket.BridgeRoutedEnvelope,
    fromNodeId: String,
    visitedSet: Set<String>,
  ): String? {
    // Prefer direct delivery if target is directly connected to this relay
    if (forwarded.recipientNodeId in directPeerAddresses && forwarded.recipientNodeId !in visitedSet) {
      return forwarded.recipientNodeId
    }
    // Check planned route next hop if valid and connected
    val myIdx = forwarded.plannedRoute.indexOf(localNodeId)
    if (myIdx >= 0 && myIdx + 1 < forwarded.plannedRoute.size) {
      val plannedNext = forwarded.plannedRoute[myIdx + 1]
      if (plannedNext in directPeerAddresses && plannedNext !in visitedSet) {
        return plannedNext
      }
    }
    // Dynamic reroute avoiding visited nodes and the incoming sender hop
    val excluded = visitedSet + fromNodeId
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val altRoute =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = forwarded.recipientNodeId,
        requesterNodeId = forwarded.senderNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
        excludedNodeIds = excluded,
        isAckReturn = forwarded.isAck,
      )
    return altRoute?.getOrNull(1)
  }

  private suspend fun tryFailoverSend(
    envelope: BlueChatPacket.BridgeRoutedEnvelope,
    excluded: Set<String>,
  ): Boolean {
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val altRoute =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = envelope.recipientNodeId,
        requesterNodeId = localNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
        excludedNodeIds = excluded,
      ) ?: return false
    if (altRoute.size < 2) return false
    val nextHop = altRoute[1]
    return sendToNodeOrAddress?.invoke(
      directPeerAddresses[nextHop] ?: nextHop,
      envelope.copy(plannedRoute = altRoute),
    ) == true
  }

  private fun findAnyRouteNextHop(
    targetNodeId: String,
    excluded: Set<String> = emptySet(),
  ): String? {
    if (targetNodeId in directPeerAddresses && targetNodeId !in excluded) return targetNodeId
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val route =
      BridgeRouter.findShortestRoute(
        sourceNodeId = localNodeId,
        targetNodeId = targetNodeId,
        requesterNodeId = localNodeId,
        nodesById = knownNodes,
        adjacency = adjacency,
        excludedNodeIds = excluded,
      )
    return route?.getOrNull(1)
  }

  suspend fun reattemptPendingEnvelopes() {
    val now = nowMs()
    val pendingCopy = pendingOutgoingEnvelopes.values.toList()
    var changed = false
    for (env in pendingCopy) {
      if (env.expiresAt <= now) {
        pendingOutgoingEnvelopes.remove(env.messageId)
        synchronized(stateLock) {
          val idx = recordsList.indexOfFirst { it.messageId == env.messageId }
          if (idx >= 0 && recordsList[idx].status != BridgeMessageStatus.DELIVERED) {
            recordsList[idx] =
              recordsList[idx].copy(
                status = BridgeMessageStatus.EXPIRED,
                note = "Expiró antes de recibir confirmación ACK del destinatario.",
              )
            changed = true
          }
        }
        continue
      }
      val statusNow = synchronized(stateLock) {
        recordsList.firstOrNull { it.messageId == env.messageId }?.status
      }
      if (statusNow == BridgeMessageStatus.DELIVERED) {
        pendingOutgoingEnvelopes.remove(env.messageId)
        continue
      }
      if (statusNow == BridgeMessageStatus.UNREACHABLE || statusNow == BridgeMessageStatus.PENDING) {
        val ok = tryFailoverSend(env, excluded = emptySet())
        if (ok) {
          synchronized(stateLock) {
            val idx = recordsList.indexOfFirst { it.messageId == env.messageId }
            if (idx >= 0) {
              recordsList[idx] =
                recordsList[idx].copy(
                  status = BridgeMessageStatus.IN_TRANSIT,
                  note = "Reenviado por ruta alternativa. Esperando ACK.",
                )
              changed = true
            }
          }
        }
      }
    }
    if (changed) rebuildUiState()
  }

  fun runMaintenanceTick() {
    val now = nowMs()
    var changed = false

    // Prune expired dedup cache entries
    val expiredIds = seenEnvelopeIds.entries.filter { it.value <= now }.map { it.key }
    expiredIds.forEach { seenEnvelopeIds.remove(it) }

    // Prune stale non-direct nodes
    val staleNodeIds =
      knownNodes.values
        .filter { !it.isDirectNeighbor && now - it.lastSeenMs > TOPOLOGY_STALE_MS }
        .map { it.nodeId }
    staleNodeIds.forEach {
      knownNodes.remove(it)
      changed = true
    }

    // Expire pending outgoing messages
    pendingOutgoingEnvelopes.values.toList().forEach { env ->
      if (env.expiresAt <= now) {
        pendingOutgoingEnvelopes.remove(env.messageId)
        synchronized(stateLock) {
          val idx = recordsList.indexOfFirst { it.messageId == env.messageId }
          if (idx >= 0 && recordsList[idx].status != BridgeMessageStatus.DELIVERED) {
            recordsList[idx] =
              recordsList[idx].copy(
                status = BridgeMessageStatus.EXPIRED,
                note = "Caducado sin ACK del destinatario.",
              )
            changed = true
          }
        }
      }
    }

    if (changed) rebuildUiState()
    if (directPeerAddresses.isNotEmpty()) {
      scope.launch { broadcastLocalTopology() }
    }
  }

  private fun consumeRelayRateLimit(now: Long): Boolean {
    val windowStart = now - 60_000L
    synchronized(relayTimestamps) {
      while (relayTimestamps.isNotEmpty() && relayTimestamps.first() < windowStart) {
        relayTimestamps.removeFirst()
      }
      if (relayTimestamps.size >= rateLimitPerMinute) return false
      relayTimestamps.addLast(now)
      return true
    }
  }

  private fun rebuildUiState(statusBanner: String? = null, lastError: String? = null) {
    val adjacency =
      BridgeRouter.buildUndirectedAdjacency(localNodeId, directPeerAddresses.keys, knownNodes)
    val distances = BridgeRouter.computeHopDistances(localNodeId, adjacency)
    val localNode =
      BridgeNodeInfo(
        nodeId = localNodeId,
        displayName = getLocalDisplayName(),
        publicKeyBase64 = localPublicKeyBase64,
        mode = currentMode,
        isDirectNeighbor = false,
        neighbors = directPeerAddresses.keys.toSet(),
        authorizedRequesterIds = authorizedRequestersMap.keys.toSet(),
        lastSeenMs = nowMs(),
        hopDistance = 0,
        isLocal = true,
      )
    val remoteNodes =
      knownNodes.values
        .map { it.copy(hopDistance = distances[it.nodeId] ?: Int.MAX_VALUE) }
        .sortedWith(compareBy({ it.hopDistance }, { it.displayName.lowercase() }))

    val allNodes = listOf(localNode) + remoteNodes
    val edges = BridgeRouter.buildEdges(adjacency)
    val recordsSnapshot = synchronized(stateLock) { recordsList.toList() }
    val logsSnapshot = synchronized(stateLock) { logsList.toList() }

    val participatingBridges =
      remoteNodes.count { it.mode == BridgeMode.ON || it.mode == BridgeMode.MANUAL } +
        if (currentMode == BridgeMode.ON || currentMode == BridgeMode.MANUAL) 1 else 0

    val counters =
      BridgeCounters(
        nearbyDevicesCount = remoteNodes.count { it.hopDistance != Int.MAX_VALUE },
        activeDirectLinksCount = directPeerAddresses.size,
        participatingBridgesCount = participatingBridges,
        sentCount = recordsSnapshot.count { it.direction == BridgeMessageDirection.OUTGOING },
        relayedCount =
          recordsSnapshot.count {
            it.direction == BridgeMessageDirection.RELAYED && it.status == BridgeMessageStatus.RELAYED
          },
        deliveredCount =
          recordsSnapshot.count {
            it.direction == BridgeMessageDirection.OUTGOING &&
              it.status == BridgeMessageStatus.DELIVERED
          },
        pendingCount =
          recordsSnapshot.count {
            it.direction == BridgeMessageDirection.OUTGOING &&
              (it.status == BridgeMessageStatus.PENDING ||
                it.status == BridgeMessageStatus.IN_TRANSIT ||
                it.status == BridgeMessageStatus.UNREACHABLE)
          },
        receivedCount = recordsSnapshot.count { it.direction == BridgeMessageDirection.INCOMING },
      )

    _uiState.value =
      BridgeUiState(
        localNodeId = localNodeId,
        localDisplayName = getLocalDisplayName(),
        mode = currentMode,
        nodes = allNodes,
        edges = edges,
        pendingJoinRequests = pendingJoinRequestsMap.values.sortedByDescending { it.receivedAtMs },
        authorizedRequesters = authorizedRequestersMap.values.sortedBy { it.displayName.lowercase() },
        messages = recordsSnapshot,
        connectionLogs = logsSnapshot,
        counters = counters,
        statusBanner = statusBanner ?: bannerForMode(currentMode),
        lastError = lastError,
        ttlMinutes = ttlMinutes,
        rateLimitPerMinute = rateLimitPerMinute,
      )
  }

  private fun appendLog(event: String, detail: String) {
    synchronized(stateLock) {
      logsList.add(
        0,
        BridgeConnectionLog(
          id = UUID.randomUUID().toString(),
          timestampMs = nowMs(),
          event = event,
          detail = detail,
        ),
      )
      if (logsList.size > MAX_LOGS) logsList.removeAt(logsList.lastIndex)
    }
  }

  private fun loadPersistedMode(): BridgeMode {
    val raw = prefs?.getString(KEY_BRIDGE_MODE, BridgeMode.OFF.wireName)
    return BridgeMode.fromWire(raw)
  }

  private fun loadPersistedAuthorizedPeers() {
    val raw = prefs?.getString(KEY_AUTHORIZED_PEERS, null) ?: return
    runCatching {
      val arr = JSONArray(raw)
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val nid = obj.optString("nodeId")
        if (nid.isNotBlank()) {
          authorizedRequestersMap[nid] =
            BridgeAuthorizedPeer(
              nodeId = nid,
              displayName = obj.optString("name", shortId(nid)),
              authorizedAtMs = obj.optLong("ts", 0L),
            )
        }
      }
    }
  }

  private fun persistAuthorizedPeers() {
    val arr = JSONArray()
    authorizedRequestersMap.values.forEach { peer ->
      arr.put(
        JSONObject().apply {
          put("nodeId", peer.nodeId)
          put("name", peer.displayName)
          put("ts", peer.authorizedAtMs)
        }
      )
    }
    prefs?.edit()?.putString(KEY_AUTHORIZED_PEERS, arr.toString())?.apply()
  }

  private fun bannerForMode(mode: BridgeMode): String =
    when (mode) {
      BridgeMode.OFF -> "Puente APAGADO • Solo envías/recibes tus mensajes directos."
      BridgeMode.ON -> "Puente PRENDIDO • Retransmites tráfico cifrado automáticamente."
      BridgeMode.MANUAL -> "Puente MANUAL • Pide tu permiso antes de aceptar cada dispositivo."
    }

  private fun buildTopologyStatement(
    originNodeId: String,
    displayName: String,
    mode: String,
    neighbors: List<String>,
    authorizedRequesterIds: List<String>,
    timestamp: Long,
    seq: Long,
  ): String =
    "BR_TOPO_V1|$originNodeId|$displayName|$mode|${neighbors.sorted().joinToString(",")}|${authorizedRequesterIds.sorted().joinToString(",")}|$timestamp|$seq"

  private fun shortId(nodeId: String): String =
    if (nodeId.length <= 8) nodeId.uppercase() else "${nodeId.take(4)}…${nodeId.takeLast(4)}".uppercase()

  companion object {
    private const val PREFS_NAME = "bluetooth_bridge_prefs"
    private const val KEY_BRIDGE_MODE = "bridge_mode"
    private const val KEY_AUTHORIZED_PEERS = "bridge_authorized_requesters"
    private const val TOPOLOGY_STALE_MS = 180_000L
    private const val MAINTENANCE_INTERVAL_MS = 10_000L
    private const val MAX_RECORDS = 100
    private const val MAX_LOGS = 80
  }
}
