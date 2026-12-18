package com.example.bridge

enum class BridgeMode(val wireName: String, val labelEs: String, val shortDescEs: String) {
  OFF(
    wireName = "OFF",
    labelEs = "Apagado",
    shortDescEs = "No retransmite mensajes de otros. El resto de la app sigue funcionando.",
  ),
  ON(
    wireName = "ON",
    labelEs = "Prendido",
    shortDescEs = "Acepta automáticamente participar como puente cifrado para la red.",
  ),
  MANUAL(
    wireName = "MANUAL",
    labelEs = "Manual",
    shortDescEs = "Pide tu autorización antes de retransmitir mensajes de otro dispositivo.",
  );

  companion object {
    fun fromWire(value: String?): BridgeMode =
      entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: OFF
  }
}

enum class BridgeMessageDirection {
  OUTGOING,
  INCOMING,
  RELAYED,
}

enum class BridgeMessageStatus(val labelEs: String) {
  PENDING("Pendiente"),
  IN_TRANSIT("En tránsito"),
  RELAYED("Retransmitido"),
  DELIVERED("Entregado (ACK)"),
  RECEIVED("Recibido"),
  UNREACHABLE("Sin ruta"),
  EXPIRED("Caducado"),
  REJECTED("Rechazado"),
}

enum class BridgeRouteCase(val labelEs: String) {
  DIRECT("Directo (A → B)"),
  SINGLE_BRIDGE("1 puente (A → P → B)"),
  MULTI_HOP("Multisalto"),
  NONE("Sin ruta disponible"),
}

data class BridgeNodeInfo(
  val nodeId: String,
  val displayName: String,
  val publicKeyBase64: String,
  val mode: BridgeMode,
  val isDirectNeighbor: Boolean,
  val neighbors: Set<String> = emptySet(),
  val authorizedRequesterIds: Set<String> = emptySet(),
  val lastSeenMs: Long = System.currentTimeMillis(),
  val lastSeq: Long = 0L,
  val hopDistance: Int = 1,
  val isLocal: Boolean = false,
  val rssi: Int? = null,
)

data class BridgeEdge(
  val fromNodeId: String,
  val toNodeId: String,
)

data class BridgePendingJoinRequest(
  val requestId: String,
  val requesterNodeId: String,
  val requesterName: String,
  val requesterPublicKeyBase64: String,
  val receivedAtMs: Long,
)

data class BridgeAuthorizedPeer(
  val nodeId: String,
  val displayName: String,
  val authorizedAtMs: Long,
)

data class BridgeRoutePreview(
  val recipientNodeId: String,
  val routeCase: BridgeRouteCase,
  val path: List<String>,
  val relayCount: Int,
)

data class BridgeMessageRecord(
  val messageId: String,
  val senderNodeId: String,
  val senderName: String,
  val recipientNodeId: String,
  val recipientName: String,
  val direction: BridgeMessageDirection,
  val status: BridgeMessageStatus,
  val previewText: String,
  val routePath: List<String>,
  val hopCount: Int,
  val createdAtMs: Long,
  val expiresAtMs: Long,
  val ackReceivedAtMs: Long? = null,
  val note: String = "",
)

data class BridgeConnectionLog(
  val id: String,
  val timestampMs: Long,
  val event: String,
  val detail: String,
)

data class BridgeCounters(
  val nearbyDevicesCount: Int = 0,
  val activeDirectLinksCount: Int = 0,
  val participatingBridgesCount: Int = 0,
  val sentCount: Int = 0,
  val relayedCount: Int = 0,
  val deliveredCount: Int = 0,
  val pendingCount: Int = 0,
  val receivedCount: Int = 0,
)

data class BridgeUiState(
  val localNodeId: String = "",
  val localDisplayName: String = "",
  val mode: BridgeMode = BridgeMode.OFF,
  val nodes: List<BridgeNodeInfo> = emptyList(),
  val edges: List<BridgeEdge> = emptyList(),
  val pendingJoinRequests: List<BridgePendingJoinRequest> = emptyList(),
  val authorizedRequesters: List<BridgeAuthorizedPeer> = emptyList(),
  val messages: List<BridgeMessageRecord> = emptyList(),
  val connectionLogs: List<BridgeConnectionLog> = emptyList(),
  val counters: BridgeCounters = BridgeCounters(),
  val statusBanner: String = "",
  val lastError: String? = null,
  val ttlMinutes: Int = 15,
  val rateLimitPerMinute: Int = 30,
)
