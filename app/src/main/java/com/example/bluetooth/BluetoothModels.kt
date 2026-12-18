package com.example.bluetooth

import com.example.data.repository.LastBluetoothRole

enum class RssiProximity(val label: String) {
  VERY_CLOSE("Muy cerca"),
  MEDIUM("Medio"),
  EDGE("Al límite");

  companion object {
    fun fromRssi(rssi: Int?): RssiProximity? {
      val dbm = rssi ?: return null
      return when {
        dbm >= -62 -> VERY_CLOSE
        dbm >= -80 -> MEDIUM
        else -> EDGE
      }
    }
  }
}

data class BluetoothDeviceUi(
  val name: String,
  val address: String,
  val isPaired: Boolean,
  val deviceTypeLabel: String,
  val rssi: Int? = null,
) {
  val proximity: RssiProximity?
    get() = RssiProximity.fromRssi(rssi)
}

data class BleRadarNodeUi(
  val macAddress: String,
  val nodeIdShort: String,
  val displayName: String,
  val rssi: Int,
  val lastSeenMs: Long,
) {
  val proximity: RssiProximity
    get() = RssiProximity.fromRssi(rssi) ?: RssiProximity.EDGE
}

data class ActivePeerUi(
  val address: String,
  val name: String,
  val nodeId: String = "",
  val isEncrypted: Boolean = false,
  val isVerified: Boolean = false,
  val rssi: Int? = null,
  val rttMs: Long? = null,
  val adaptiveChunkBytes: Int = 16 * 1024,
)

enum class BluetoothAvailability {
  UNAVAILABLE,
  MISSING_PERMISSIONS,
  DISABLED,
  READY,
}

data class ReconnectStatus(
  val peerAddress: String?,
  val peerName: String?,
  val role: LastBluetoothRole,
  val attempt: Int,
  val maxAttempts: Int,
  val secondsRemaining: Int,
  val waitingForBluetoothOn: Boolean = false,
)

sealed interface ConnectionState {
  data class Disconnected(
    val lastPeerAddress: String? = null,
    val lastPeerName: String? = null,
    val reason: String? = null,
    val isManual: Boolean = false,
  ) : ConnectionState

  data object Listening : ConnectionState

  data class Connecting(val peerAddress: String, val peerName: String) : ConnectionState

  data class Connected(
    val peerAddress: String,
    val peerName: String,
    val peerNodeId: String = "",
    val isEncrypted: Boolean = false,
    val isVerified: Boolean = false,
  ) : ConnectionState
}
