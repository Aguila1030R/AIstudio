package com.example.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class BleRadarManager(private val context: Context) {

  private val _isActive = MutableStateFlow(false)
  val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

  private val _radarNodes = MutableStateFlow<List<BleRadarNodeUi>>(emptyList())
  val radarNodes: StateFlow<List<BleRadarNodeUi>> = _radarNodes.asStateFlow()

  private val seenNodes = ConcurrentHashMap<String, BleRadarNodeUi>()
  private var advertiser: BluetoothLeAdvertiser? = null
  private var scanner: BluetoothLeScanner? = null
  private var isAdvertising = false
  private var isScanning = false

  private val advertiseCallback =
    object : AdvertiseCallback() {
      override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
        isAdvertising = true
        updateActiveFlag()
      }

      override fun onStartFailure(errorCode: Int) {
        isAdvertising = false
        updateActiveFlag()
      }
    }

  private val scanCallback =
    object : ScanCallback() {
      @SuppressLint("MissingPermission")
      override fun onScanResult(callbackType: Int, result: ScanResult) {
        val mac = result.device?.address ?: return
        val record = result.scanRecord
        val serviceBytes = record?.getServiceData(RADAR_SERVICE_PARCEL_UUID)
        val decoded =
          serviceBytes?.let { bytes ->
            val raw = String(bytes, StandardCharsets.UTF_8)
            val parts = raw.split("|", limit = 2)
            val nid = parts.getOrNull(0).orEmpty()
            val name = parts.getOrNull(1).orEmpty()
            nid to name
          }
        val deviceName =
          decoded?.second?.takeIf { it.isNotBlank() }
            ?: runCatching { result.device?.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "Nodo BlueNet"
        val nodeShort = decoded?.first?.takeIf { it.isNotBlank() } ?: mac.takeLast(5)
        val now = System.currentTimeMillis()
        seenNodes[mac] =
          BleRadarNodeUi(
            macAddress = mac,
            nodeIdShort = nodeShort,
            displayName = deviceName,
            rssi = result.rssi,
            lastSeenMs = now,
          )
        publishFreshNodes(now)
      }

      override fun onScanFailed(errorCode: Int) {
        isScanning = false
        updateActiveFlag()
      }
    }

  @SuppressLint("MissingPermission")
  fun start(adapter: BluetoothAdapter?, localNodeId: String, localDisplayName: String) {
    if (adapter == null || !adapter.isEnabled) return
    val canScan = BluetoothPermissions.hasScanPermission(context)
    val canAdvertise = BluetoothPermissions.hasAdvertisePermission(context)

    if (canAdvertise && !isAdvertising) {
      runCatching {
        advertiser = adapter.bluetoothLeAdvertiser
        if (advertiser != null) {
          val settings =
            AdvertiseSettings.Builder()
              .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
              .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
              .setConnectable(false)
              .build()
          val data =
            AdvertiseData.Builder()
              .setIncludeDeviceName(false)
              .addServiceUuid(RADAR_SERVICE_PARCEL_UUID)
              .build()
          val payload = buildRadarPayload(localNodeId, localDisplayName)
          val scanResponse =
            AdvertiseData.Builder()
              .setIncludeDeviceName(false)
              .addServiceData(RADAR_SERVICE_PARCEL_UUID, payload)
              .build()
          advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
        }
      }
    }

    if (canScan && !isScanning) {
      runCatching {
        scanner = adapter.bluetoothLeScanner
        if (scanner != null) {
          val filter = ScanFilter.Builder().setServiceUuid(RADAR_SERVICE_PARCEL_UUID).build()
          val scanSettings =
            ScanSettings.Builder()
              .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
              .build()
          scanner?.startScan(listOf(filter), scanSettings, scanCallback)
          isScanning = true
          updateActiveFlag()
        }
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun stop() {
    if (isAdvertising && BluetoothPermissions.hasAdvertisePermission(context)) {
      runCatching { advertiser?.stopAdvertising(advertiseCallback) }
    }
    if (isScanning && BluetoothPermissions.hasScanPermission(context)) {
      runCatching { scanner?.stopScan(scanCallback) }
    }
    isAdvertising = false
    isScanning = false
    updateActiveFlag()
  }

  fun getLatestRssi(address: String): Int? {
    val item = seenNodes[address] ?: return null
    val age = System.currentTimeMillis() - item.lastSeenMs
    return if (age <= NODE_STALE_MS) item.rssi else null
  }

  fun pruneStale() {
    publishFreshNodes(System.currentTimeMillis())
  }

  private fun publishFreshNodes(now: Long) {
    seenNodes.entries.removeIf { (_, node) -> now - node.lastSeenMs > NODE_STALE_MS }
    _radarNodes.value = seenNodes.values.sortedByDescending { it.rssi }
  }

  private fun updateActiveFlag() {
    _isActive.value = isAdvertising || isScanning
  }

  companion object {
    val RADAR_SERVICE_UUID: UUID = UUID.fromString("b103c4a8-4e2d-4c8a-9f1b-00805f9b34fb")
    val RADAR_SERVICE_PARCEL_UUID: ParcelUuid = ParcelUuid(RADAR_SERVICE_UUID)
    private const val NODE_STALE_MS = 45_000L

    fun buildRadarPayload(nodeId: String, displayName: String): ByteArray {
      val shortId = nodeId.take(6)
      val cleanName = displayName.trim().take(12)
      return "$shortId|$cleanName".toByteArray(StandardCharsets.UTF_8).take(22).toByteArray()
    }
  }
}
