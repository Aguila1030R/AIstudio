package com.example.blueserver

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.StatFs
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ClusterNodeRole(val label: String) {
  COORDINATOR("Coordinador"),
  WORKER_SERVER("Servidor"),
  PARTICIPANT("Participante"),
}

data class ClusterNodeInfo(
  val nodeId: String,
  val displayName: String,
  val bluetoothAddress: String,
  val batteryPercent: Int,
  val isCharging: Boolean,
  val freeRamMb: Long,
  val freeStorageMb: Long,
  val rttMs: Long,
  val capabilityScore: Int,
  val activePorts: List<Int>,
  val role: ClusterNodeRole,
  val lastSeenMs: Long,
  val isLocal: Boolean,
)

data class ClusterOverviewUi(
  val leaderNodeId: String = "",
  val leaderName: String = "",
  val leaderTerm: Long = 1L,
  val isLocalLeader: Boolean = true,
  val localScore: Int = 0,
  val nodes: List<ClusterNodeInfo> = emptyList(),
  val lastFailoverReason: String = "",
)

class ClusterCoordinator(
  context: Context,
  private val localNodeId: String,
) {
  private val appContext = context.applicationContext
  private val remoteNodes = ConcurrentHashMap<String, ClusterNodeInfo>()

  @Volatile private var localName: String = "Nodo Local"
  @Volatile private var localActivePorts: List<Int> = emptyList()
  @Volatile private var pinnedLeaderNodeId: String? = null
  @Volatile private var leaderTerm: Long = 1L
  @Volatile private var currentLeaderId: String = localNodeId
  @Volatile private var lastFailoverReason: String = ""

  private val _overview = MutableStateFlow(ClusterOverviewUi())
  val overview: StateFlow<ClusterOverviewUi> = _overview.asStateFlow()

  fun updateLocalState(displayName: String, activePorts: List<Int>) {
    localName = displayName.ifBlank { "Nodo Local" }
    localActivePorts = activePorts.sorted()
    recomputeCluster()
  }

  fun sampleLocalResources(averageRttMs: Long = 20L): ClusterNodeInfo {
    val (batteryPct, charging) = readBattery()
    val freeRamMb = readFreeRamMb()
    val freeStorageMb = readFreeStorageMb()
    val score =
      computeCapabilityScore(
        batteryPercent = batteryPct,
        isCharging = charging,
        freeRamMb = freeRamMb,
        freeStorageMb = freeStorageMb,
        rttMs = averageRttMs,
        activePortsCount = localActivePorts.size,
      )
    return ClusterNodeInfo(
      nodeId = localNodeId,
      displayName = localName,
      bluetoothAddress = "LOCAL",
      batteryPercent = batteryPct,
      isCharging = charging,
      freeRamMb = freeRamMb,
      freeStorageMb = freeStorageMb,
      rttMs = averageRttMs,
      capabilityScore = score,
      activePorts = localActivePorts,
      role = ClusterNodeRole.PARTICIPANT,
      lastSeenMs = System.currentTimeMillis(),
      isLocal = true,
    )
  }

  fun onRemoteHeartbeat(
    nodeId: String,
    displayName: String,
    address: String,
    batteryPercent: Int,
    isCharging: Boolean,
    freeRamMb: Long,
    freeStorageMb: Long,
    capabilityScore: Int,
    activePorts: List<Int>,
    remoteLeaderNodeId: String,
    remoteLeaderTerm: Long,
    rttMs: Long,
  ) {
    if (nodeId.isBlank() || nodeId == localNodeId) return
    remoteNodes[nodeId] =
      ClusterNodeInfo(
        nodeId = nodeId,
        displayName = displayName.ifBlank { nodeId.take(8) },
        bluetoothAddress = address,
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        freeRamMb = freeRamMb,
        freeStorageMb = freeStorageMb,
        rttMs = rttMs,
        capabilityScore = capabilityScore,
        activePorts = activePorts,
        role = ClusterNodeRole.PARTICIPANT,
        lastSeenMs = System.currentTimeMillis(),
        isLocal = false,
      )

    if (remoteLeaderTerm > leaderTerm && remoteLeaderNodeId.isNotBlank()) {
      leaderTerm = remoteLeaderTerm
      pinnedLeaderNodeId = remoteLeaderNodeId
      lastFailoverReason = "Sincronizado con término #$remoteLeaderTerm"
    }
    recomputeCluster()
  }

  fun onPeerDisconnected(nodeIdOrAddress: String) {
    val target =
      remoteNodes.values.firstOrNull {
        it.nodeId == nodeIdOrAddress || it.bluetoothAddress == nodeIdOrAddress
      } ?: return
    remoteNodes.remove(target.nodeId)
    if (pinnedLeaderNodeId == target.nodeId || currentLeaderId == target.nodeId) {
      pinnedLeaderNodeId = null
      leaderTerm += 1L
      lastFailoverReason = "Relevo automático tras desconexión de ${target.displayName}"
    }
    recomputeCluster()
  }

  fun applyLeaderTransfer(toNodeId: String, newTerm: Long, reason: String = "Transferencia manual") {
    if (newTerm >= leaderTerm) {
      leaderTerm = newTerm
    } else {
      leaderTerm += 1L
    }
    pinnedLeaderNodeId = toNodeId
    lastFailoverReason = reason
    recomputeCluster()
  }

  fun forceElection(): ClusterOverviewUi {
    pinnedLeaderNodeId = null
    leaderTerm += 1L
    lastFailoverReason = "Elección recalculada manualmente (término #$leaderTerm)"
    return recomputeCluster()
  }

  fun pickBestWorkerForTask(): ClusterNodeInfo? {
    val state = recomputeCluster()
    return state.nodes
      .filter { !it.isLocal }
      .maxByOrNull { it.capabilityScore }
      ?: state.nodes.firstOrNull { it.isLocal }
  }

  fun recomputeCluster(): ClusterOverviewUi {
    val now = System.currentTimeMillis()
    // Evict stale remote nodes whose link vanished without clean callback
    remoteNodes.entries.removeIf { now - it.value.lastSeenMs > 90_000L }

    val localSample = sampleLocalResources()
    val allRaw = listOf(localSample) + remoteNodes.values.toList()

    val pinnedValid =
      pinnedLeaderNodeId?.takeIf { pin -> allRaw.any { it.nodeId == pin } }
    if (pinnedLeaderNodeId != null && pinnedValid == null) {
      pinnedLeaderNodeId = null
      leaderTerm += 1L
      lastFailoverReason = "Relevo automático por pérdida de líder"
    }

    val chosenLeader =
      if (pinnedValid != null) {
        allRaw.first { it.nodeId == pinnedValid }
      } else {
        allRaw.maxWithOrNull(
          compareBy<ClusterNodeInfo> { it.capabilityScore }.thenByDescending { it.nodeId }
        ) ?: localSample
      }

    if (chosenLeader.nodeId != currentLeaderId) {
      currentLeaderId = chosenLeader.nodeId
    }

    val assigned =
      allRaw
        .map { node ->
          val role =
            when {
              node.nodeId == chosenLeader.nodeId -> ClusterNodeRole.COORDINATOR
              node.activePorts.isNotEmpty() || node.capabilityScore >= 55 ->
                ClusterNodeRole.WORKER_SERVER
              else -> ClusterNodeRole.PARTICIPANT
            }
          node.copy(role = role)
        }
        .sortedWith(compareBy<ClusterNodeInfo> { it.role.ordinal }.thenByDescending { it.capabilityScore })

    val ui =
      ClusterOverviewUi(
        leaderNodeId = chosenLeader.nodeId,
        leaderName = chosenLeader.displayName,
        leaderTerm = leaderTerm,
        isLocalLeader = chosenLeader.nodeId == localNodeId,
        localScore = localSample.capabilityScore,
        nodes = assigned,
        lastFailoverReason = lastFailoverReason,
      )
    _overview.value = ui
    return ui
  }

  fun formatSummaryText(): String {
    val st = recomputeCluster()
    return buildString {
      appendLine("Líder lógico: ${st.leaderName} (${st.leaderNodeId.take(8)}) | Término #${st.leaderTerm}")
      if (st.lastFailoverReason.isNotBlank()) appendLine("Estado: ${st.lastFailoverReason}")
      st.nodes.forEach { n ->
        val tag = if (n.isLocal) " (Tú)" else ""
        val ports = if (n.activePorts.isEmpty()) "-" else n.activePorts.joinToString(",") { ":$it" }
        appendLine(
          "• ${n.displayName}$tag [${n.role.label}] score=${n.capabilityScore} bat=${n.batteryPercent}% RAM=${n.freeRamMb}MB puertos=$ports"
        )
      }
    }.trimEnd()
  }

  private fun readBattery(): Pair<Int, Boolean> {
    return runCatching {
      val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
      val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 80
      val charging =
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
          status == BatteryManager.BATTERY_STATUS_FULL
      pct to charging
    }.getOrDefault(80 to false)
  }

  private fun readFreeRamMb(): Long {
    return runCatching {
      val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      val mi = ActivityManager.MemoryInfo()
      am?.getMemoryInfo(mi)
      (mi.availMem / (1024L * 1024L)).coerceAtLeast(128L)
    }.getOrDefault(1024L)
  }

  private fun readFreeStorageMb(): Long {
    return runCatching {
      val stat = StatFs(appContext.filesDir.absolutePath)
      (stat.availableBytes / (1024L * 1024L)).coerceAtLeast(64L)
    }.getOrDefault(1024L)
  }

  companion object {
    fun computeCapabilityScore(
      batteryPercent: Int,
      isCharging: Boolean,
      freeRamMb: Long,
      freeStorageMb: Long,
      rttMs: Long,
      activePortsCount: Int,
    ): Int {
      val batteryPts = (batteryPercent * 0.40).toInt() + if (isCharging) 15 else 0
      val ramPts = (freeRamMb / 128L).coerceAtMost(25L).toInt()
      val storagePts = (freeStorageMb / 512L).coerceAtMost(10L).toInt()
      val linkPts =
        when {
          rttMs <= 45L -> 15
          rttMs <= 120L -> 10
          else -> 5
        }
      val hostingPts = (activePortsCount * 4).coerceAtMost(12)
      return (batteryPts + ramPts + storagePts + linkPts + hostingPts).coerceIn(1, 120)
    }
  }
}
