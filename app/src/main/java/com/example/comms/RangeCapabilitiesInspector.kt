package com.example.comms

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlin.math.pow
import kotlin.math.roundToInt

data class HardwareRangeProfile(
  val supportsBluetoothClassic: Boolean,
  val supportsBle: Boolean,
  val supportsBleCodedPhy: Boolean,
  val supportsBle2MPhy: Boolean,
  val supportsWifiDirect: Boolean,
  val singleHopRadiusMeters: Int,
  val maxEstimatedChainKm: Double,
  val summaryLabel: String,
  val measuredRssiDbm: Int? = null,
  val isMeasuredSignal: Boolean = false,
  val wifiDirectLinked: Boolean = false,
  val nearestPeerDistanceMeters: Int? = null,
)

/**
 * Inspects real Android radio hardware capabilities and live Bluetooth/BLE RSSI
 * + Wi-Fi Direct telemetry to compute honest direct vs. multi-hop coverage.
 * Falls back transparently to hardware radio baseline estimates when no peers
 * or BLE beacons are currently observed.
 */
object RangeCapabilitiesInspector {

  fun estimateDistanceMetersFromRssi(rssiDbm: Int, supportsCodedPhy: Boolean = false): Int {
    val txPowerAtOneMeter = -58.0
    val pathLossExponent = if (supportsCodedPhy) 2.2 else 2.5
    val raw = 10.0.pow((txPowerAtOneMeter - rssiDbm) / (10.0 * pathLossExponent))
    return raw.roundToInt().coerceIn(1, 950)
  }

  fun inspect(
    context: Context,
    activeBridgeNodes: Int = 0,
    maxHopsReached: Int = 0,
    observedRssiDbm: List<Int> = emptyList(),
    isWifiDirectConnected: Boolean = false,
  ): HardwareRangeProfile {
    val pm = context.packageManager
    val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = btManager?.adapter

    val hasClassic = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) && adapter != null
    val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) && adapter != null
    val hasWifiDirect = pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    val hasCodedPhy =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && adapter != null) {
        runCatching { adapter.isLeCodedPhySupported }.getOrDefault(false)
      } else {
        false
      }

    val has2MPhy =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && adapter != null) {
        runCatching { adapter.isLe2MPhySupported }.getOrDefault(false)
      } else {
        false
      }

    val validRssi = observedRssiDbm.filter { it in -120..-15 }
    val strongestRssi = validRssi.maxOrNull()
    val isMeasured = strongestRssi != null || isWifiDirectConnected
    val nearestMeters = strongestRssi?.let { estimateDistanceMetersFromRssi(it, hasCodedPhy) }

    val baselineSingleHopMeters =
      when {
        hasCodedPhy -> 450 // BLE Coded PHY outdoor line-of-sight
        hasWifiDirect -> 160 // Wi-Fi Direct P2P theoretical baseline
        hasClassic -> 60 // Standard Bluetooth Classic Class 2/1 phone radio
        else -> 0
      }

    val singleHopMeters =
      when {
        baselineSingleHopMeters == 0 -> 0
        isWifiDirectConnected -> maxOf(160, nearestMeters ?: 160)
        strongestRssi != null -> {
          // Attenuate or validate baseline using real signal headroom:
          // Strong RSSI (>= -70 dBm) keeps full radio baseline; weak RSSI (< -78 dBm)
          // reflects real environmental attenuation (walls/obstructions).
          when {
            strongestRssi >= -70 -> baselineSingleHopMeters
            strongestRssi >= -82 -> (baselineSingleHopMeters * 0.72).roundToInt().coerceAtLeast(nearestMeters ?: 25)
            else -> (baselineSingleHopMeters * 0.45).roundToInt().coerceAtLeast(nearestMeters ?: 15)
          }
        }
        else -> baselineSingleHopMeters
      }

    // Multi-hop chain reach: your phone + connected relay bridges (no artificial 2-3 hop cap)
    val effectiveHops = maxOf(1, maxHopsReached + 1, activeBridgeNodes + 1)
    val totalRadiusMeters = singleHopMeters * effectiveHops
    val chainKm = totalRadiusMeters / 1000.0

    val label =
      when {
        baselineSingleHopMeters == 0 -> "Sin adaptador de radio detectado"
        strongestRssi != null && isWifiDirectConnected ->
          "Señal real ($strongestRssi dBm) + Wi-Fi Direct"
        strongestRssi != null ->
          "Señal Bluetooth real ($strongestRssi dBm • ~${nearestMeters}m par)"
        isWifiDirectConnected -> "Enlace Wi-Fi Direct activo + Puentes"
        hasCodedPhy -> "Est. BLE Coded PHY (sin pares medidos aún)"
        hasWifiDirect -> "Est. Wi-Fi Direct / BT (sin pares medidos)"
        else -> "Est. Bluetooth estándar (sin pares medidos)"
      }

    return HardwareRangeProfile(
      supportsBluetoothClassic = hasClassic,
      supportsBle = hasBle,
      supportsBleCodedPhy = hasCodedPhy,
      supportsBle2MPhy = has2MPhy,
      supportsWifiDirect = hasWifiDirect,
      singleHopRadiusMeters = singleHopMeters,
      maxEstimatedChainKm = chainKm,
      summaryLabel = label,
      measuredRssiDbm = strongestRssi,
      isMeasuredSignal = isMeasured,
      wifiDirectLinked = isWifiDirectConnected,
      nearestPeerDistanceMeters = nearestMeters,
    )
  }
}
