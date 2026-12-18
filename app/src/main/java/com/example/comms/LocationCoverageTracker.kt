package com.example.comms

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Looper
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BluetoothPermissions
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class CoverageRankingEntry(
  val nodeId: String,
  val displayName: String,
  val hasLocation: Boolean,
  val latitude: Double,
  val longitude: Double,
  val localRadiusMeters: Int,
  val bridgeNodesCount: Int,
  val maxHopCount: Int,
  val coverageAreaKm2: Double,
  val supportsLongRangePhy: Boolean,
  val isLocal: Boolean,
  val lastUpdatedMs: Long,
)

data class LocationCoverageUiState(
  val hasLocationPermission: Boolean = false,
  val isTrackingGps: Boolean = false,
  val hasFix: Boolean = false,
  val latitude: Double = 0.0,
  val longitude: Double = 0.0,
  val accuracyMeters: Float = 0f,
  val providerName: String = "",
  val rangeProfile: HardwareRangeProfile? = null,
  val rankingEntries: List<CoverageRankingEntry> = emptyList(),
  val lastSyncStatus: String = "Sincronización por internet desactivada",
  val lastSyncTimestampMs: Long = 0L,
)

/**
 * Tracks real foreground GPS/network location (never background location),
 * calculates local + bridge coverage area, keeps a persistent ranking of
 * local + peer-reported nodes, and optionally pushes snapshots over HTTPS
 * when internet coverage sharing is enabled and an endpoint URL is configured.
 */
class LocationCoverageTracker(
  private val context: Context,
  private val localNodeId: String,
  private val getLocalName: () -> String,
  private val getBridgeStats: () -> Pair<Int, Int>, // (bridgeNodesCount, maxHopCount)
  private val isInternetShareEnabled: () -> Boolean,
  private val getEndpointUrl: () -> String,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

  private val _uiState =
    MutableStateFlow(
      LocationCoverageUiState(
        hasLocationPermission = BluetoothPermissions.hasLocationPermission(context),
        rangeProfile = RangeCapabilitiesInspector.inspect(context),
        rankingEntries = loadSavedRanking(),
      )
    )
  val uiState: StateFlow<LocationCoverageUiState> = _uiState.asStateFlow()

  private var locationListener: LocationListener? = null

  fun refreshCapabilitiesAndMetrics(bridgeNodesCount: Int? = null, maxHopCount: Int? = null) {
    val (bridges, hops) = getBridgeStats()
    val effectiveBridges = bridgeNodesCount ?: bridges
    val effectiveHops = maxHopCount ?: hops
    val profile = RangeCapabilitiesInspector.inspect(context, effectiveBridges, effectiveHops)
    val totalRadiusM = profile.singleHopRadiusMeters * maxOf(1, effectiveBridges + 1, effectiveHops + 1)
    val areaKm2 = PI * (totalRadiusM / 1000.0) * (totalRadiusM / 1000.0)
    val current = _uiState.value

    val localEntry =
      CoverageRankingEntry(
        nodeId = localNodeId,
        displayName = getLocalName(),
        hasLocation = current.hasFix,
        latitude = current.latitude,
        longitude = current.longitude,
        localRadiusMeters = totalRadiusM,
        bridgeNodesCount = effectiveBridges,
        maxHopCount = effectiveHops,
        coverageAreaKm2 = areaKm2,
        supportsLongRangePhy = profile.supportsBleCodedPhy,
        isLocal = true,
        lastUpdatedMs = System.currentTimeMillis(),
      )

    val merged = upsertAndSortRanking(localEntry)
    val syncStatus =
      when {
        !isInternetShareEnabled() -> "Solo local (envío por internet desactivado)"
        getEndpointUrl().isBlank() -> "Automático activo (compartiendo por Bluetooth; sin servidor externo)"
        else -> current.lastSyncStatus
      }

    _uiState.value =
      current.copy(
        hasLocationPermission = BluetoothPermissions.hasLocationPermission(context),
        rangeProfile = profile,
        rankingEntries = merged,
        lastSyncStatus = syncStatus,
      )

    if (isInternetShareEnabled()) {
      scope.launch { maybeUploadCoverageSnapshot(localEntry) }
    }
  }

  @SuppressLint("MissingPermission")
  fun startForegroundLocationUpdates() {
    val granted = BluetoothPermissions.hasLocationPermission(context)
    val lm = locationManager
    if (!granted || lm == null) {
      _uiState.value =
        _uiState.value.copy(hasLocationPermission = granted, isTrackingGps = false)
      return
    }

    stopLocationUpdates()

    // Use last known fix immediately for snappy UI
    val lastGps = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
    val lastNet = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
    val bestLast =
      when {
        lastGps != null && lastNet != null -> if (lastGps.time >= lastNet.time) lastGps else lastNet
        else -> lastGps ?: lastNet
      }
    if (bestLast != null) {
      applyLocation(bestLast)
    }

    val listener =
      object : LocationListener {
        override fun onLocationChanged(location: Location) {
          applyLocation(location)
        }

        @Deprecated("Deprecated in Android API")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
      }
    locationListener = listener

    val providers = buildList {
      if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
        add(LocationManager.GPS_PROVIDER)
      }
      if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
        add(LocationManager.NETWORK_PROVIDER)
      }
    }

    providers.forEach { provider ->
      runCatching {
        lm.requestLocationUpdates(
          provider,
          5_000L,
          5f,
          listener,
          Looper.getMainLooper(),
        )
      }
    }

    _uiState.value =
      _uiState.value.copy(
        hasLocationPermission = true,
        isTrackingGps = providers.isNotEmpty(),
      )
  }

  fun stopLocationUpdates() {
    val listener = locationListener ?: return
    runCatching { locationManager?.removeUpdates(listener) }
    locationListener = null
    _uiState.value = _uiState.value.copy(isTrackingGps = false)
  }

  fun buildLocalCoverageBeacon(): BlueChatPacket.CoverageBeacon {
    val (bridges, hops) = getBridgeStats()
    val profile = RangeCapabilitiesInspector.inspect(context, bridges, hops)
    val totalRadiusM = profile.singleHopRadiusMeters * maxOf(1, bridges + 1, hops + 1)
    val areaKm2 = PI * (totalRadiusM / 1000.0) * (totalRadiusM / 1000.0)
    val cur = _uiState.value
    return BlueChatPacket.CoverageBeacon(
      nodeId = localNodeId,
      displayName = getLocalName(),
      hasLocation = cur.hasFix,
      latitude = cur.latitude,
      longitude = cur.longitude,
      accuracyMeters = cur.accuracyMeters,
      localRadiusMeters = totalRadiusM,
      bridgeNodesCount = bridges,
      maxHopCount = hops,
      coverageAreaKm2 = areaKm2,
      supportsLongRangePhy = profile.supportsBleCodedPhy,
      timestamp = System.currentTimeMillis(),
    )
  }

  fun ingestRemoteBeacon(beacon: BlueChatPacket.CoverageBeacon) {
    if (beacon.nodeId.isBlank() || beacon.nodeId == localNodeId) return
    val entry =
      CoverageRankingEntry(
        nodeId = beacon.nodeId,
        displayName = beacon.displayName.ifBlank { beacon.nodeId.take(8) },
        hasLocation = beacon.hasLocation,
        latitude = beacon.latitude,
        longitude = beacon.longitude,
        localRadiusMeters = beacon.localRadiusMeters,
        bridgeNodesCount = beacon.bridgeNodesCount,
        maxHopCount = beacon.maxHopCount,
        coverageAreaKm2 = beacon.coverageAreaKm2,
        supportsLongRangePhy = beacon.supportsLongRangePhy,
        isLocal = false,
        lastUpdatedMs = beacon.timestamp,
      )
    val merged = upsertAndSortRanking(entry)
    _uiState.value = _uiState.value.copy(rankingEntries = merged)
  }

  private fun applyLocation(location: Location) {
    _uiState.value =
      _uiState.value.copy(
        hasLocationPermission = true,
        hasFix = true,
        latitude = location.latitude,
        longitude = location.longitude,
        accuracyMeters = location.accuracy,
        providerName = location.provider ?: "GPS",
      )
    refreshCapabilitiesAndMetrics()
  }

  private fun isInternetAvailable(): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val active = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(active) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }

  private fun maybeUploadCoverageSnapshot(entry: CoverageRankingEntry) {
    val endpoint = getEndpointUrl().trim()
    if (!isInternetShareEnabled()) return
    if (endpoint.isBlank()) {
      _uiState.value =
        _uiState.value.copy(
          lastSyncStatus = "Sin URL de servidor • ranking activo por Bluetooth Mesh",
        )
      return
    }
    if (!isInternetAvailable()) {
      _uiState.value =
        _uiState.value.copy(lastSyncStatus = "Sin internet ahora • pendiente de subida automática")
      return
    }
    if (!endpoint.startsWith("https://")) {
      _uiState.value =
        _uiState.value.copy(lastSyncStatus = "Usa un enlace https:// para enviar cobertura segura")
      return
    }

    runCatching {
      val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 6_000
        readTimeout = 6_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
      }
      val payload =
        JSONObject().apply {
          put("nodeId", entry.nodeId)
          put("displayName", entry.displayName)
          put("hasLocation", entry.hasLocation)
          put("latitude", entry.latitude)
          put("longitude", entry.longitude)
          put("localRadiusMeters", entry.localRadiusMeters)
          put("bridgeNodesCount", entry.bridgeNodesCount)
          put("maxHopCount", entry.maxHopCount)
          put("coverageAreaKm2", entry.coverageAreaKm2)
          put("supportsLongRangePhy", entry.supportsLongRangePhy)
          put("timestamp", entry.lastUpdatedMs)
        }
      OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
      val code = conn.responseCode
      conn.disconnect()
      if (code in 200..299) {
        _uiState.value =
          _uiState.value.copy(
            lastSyncStatus = "Cobertura enviada al ranking global",
            lastSyncTimestampMs = System.currentTimeMillis(),
          )
      } else {
        _uiState.value =
          _uiState.value.copy(lastSyncStatus = "Servidor respondió HTTP $code (se reintentará)")
      }
    }.onFailure { err ->
      _uiState.value =
        _uiState.value.copy(
          lastSyncStatus = "No se pudo sincronizar: ${err.message?.take(48) ?: "error"}",
        )
    }
  }

  private fun upsertAndSortRanking(entry: CoverageRankingEntry): List<CoverageRankingEntry> {
    val current = _uiState.value.rankingEntries.filterNot { it.nodeId == entry.nodeId }.toMutableList()
    current.add(entry)
    val sorted =
      current.sortedWith(
        compareByDescending<CoverageRankingEntry> { it.coverageAreaKm2 }
          .thenByDescending { it.bridgeNodesCount }
          .thenByDescending { it.lastUpdatedMs }
      ).take(50)
    saveRanking(sorted)
    return sorted
  }

  private fun saveRanking(entries: List<CoverageRankingEntry>) {
    val arr = JSONArray()
    entries.forEach { e ->
      arr.put(
        JSONObject().apply {
          put("nodeId", e.nodeId)
          put("displayName", e.displayName)
          put("hasLocation", e.hasLocation)
          put("latitude", e.latitude)
          put("longitude", e.longitude)
          put("radiusM", e.localRadiusMeters)
          put("bridges", e.bridgeNodesCount)
          put("hops", e.maxHopCount)
          put("km2", e.coverageAreaKm2)
          put("lrPhy", e.supportsLongRangePhy)
          put("isLocal", e.isLocal)
          put("ts", e.lastUpdatedMs)
        }
      )
    }
    prefs.edit().putString(KEY_RANKING_JSON, arr.toString()).apply()
  }

  private fun loadSavedRanking(): List<CoverageRankingEntry> {
    val raw = prefs.getString(KEY_RANKING_JSON, null) ?: return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList(arr.length()) {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          add(
            CoverageRankingEntry(
              nodeId = obj.optString("nodeId"),
              displayName = obj.optString("displayName"),
              hasLocation = obj.optBoolean("hasLocation", false),
              latitude = obj.optDouble("latitude", 0.0),
              longitude = obj.optDouble("longitude", 0.0),
              localRadiusMeters = obj.optInt("radiusM", 60),
              bridgeNodesCount = obj.optInt("bridges", 0),
              maxHopCount = obj.optInt("hops", 0),
              coverageAreaKm2 = obj.optDouble("km2", 0.0),
              supportsLongRangePhy = obj.optBoolean("lrPhy", false),
              isLocal = obj.optBoolean("isLocal", false) || obj.optString("nodeId") == localNodeId,
              lastUpdatedMs = obj.optLong("ts", 0L),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  companion object {
    private const val PREFS_NAME = "bluechat_coverage_prefs"
    private const val KEY_RANKING_JSON = "coverage_ranking_json"
  }
}
