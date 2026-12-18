package com.example.comms

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

data class HardwareRangeProfile(
  val supportsBluetoothClassic: Boolean,
  val supportsBle: Boolean,
  val supportsBleCodedPhy: Boolean,
  val supportsBle2MPhy: Boolean,
  val supportsWifiDirect: Boolean,
  val singleHopRadiusMeters: Int,
  val maxEstimatedChainKm: Double,
  val summaryLabel: String,
)

/**
 * Inspects real Android radio hardware capabilities and computes honest
 * direct vs. multi-hop relay coverage estimates. Never promises multi-km
 * reach from a single phone without line-of-sight Coded PHY or relay bridges.
 */
object RangeCapabilitiesInspector {

  fun inspect(
    context: Context,
    activeBridgeNodes: Int = 0,
    maxHopsReached: Int = 0,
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

    // Conservative realistic outdoor line-of-sight estimates per single hop
    val singleHopMeters =
      when {
        hasCodedPhy -> 450 // BLE Coded PHY outdoor line-of-sight (up to ~1 km in open field)
        hasWifiDirect -> 160 // Wi-Fi Direct direct P2P link
        hasClassic -> 60 // Standard Bluetooth Classic Class 2/1 phone radio
        else -> 0
      }

    // Multi-hop chain reach: your phone + connected relay bridges (no artificial 2-3 hop cap)
    val effectiveHops = maxOf(1, maxHopsReached + 1, activeBridgeNodes + 1)
    val totalRadiusMeters = singleHopMeters * effectiveHops
    val chainKm = (totalRadiusMeters / 1000.0)

    val label =
      when {
        hasCodedPhy -> "Largo alcance BLE Coded PHY + Puentes"
        hasWifiDirect -> "Wi-Fi Direct + Puentes Bluetooth"
        hasClassic -> "Bluetooth estándar + Puentes"
        else -> "Sin adaptador de radio detectado"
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
    )
  }
}
