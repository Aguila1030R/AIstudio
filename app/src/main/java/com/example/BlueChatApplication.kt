package com.example

import android.app.Application
import com.example.bluenet.BlueNetMeshRepository
import com.example.blueserver.BlueServerCoordinator
import com.example.bluetooth.BluetoothChatManager
import com.example.bridge.BluetoothBridgeCoordinator
import com.example.comms.CallManager
import com.example.comms.LocationCoverageTracker
import com.example.comms.NearbyShareManager
import com.example.comms.WalkieTalkieEngine
import com.example.data.local.BlueChatDatabase
import com.example.data.repository.ChatRepository
import com.example.remotecontrol.RemoteControlCoordinator
import com.example.security.NodeIdentityManager

class BlueChatApplication : Application() {

  val database: BlueChatDatabase by lazy { BlueChatDatabase.getInstance(this) }

  val nodeIdentityManager: NodeIdentityManager by lazy { NodeIdentityManager(applicationContext) }

  val chatRepository: ChatRepository by lazy {
    ChatRepository(applicationContext, database.blueChatDao())
  }

  val blueNetRepository: BlueNetMeshRepository by lazy {
    BlueNetMeshRepository(database.blueNetDao(), nodeIdentityManager)
  }

  val blueServerCoordinator: BlueServerCoordinator by lazy {
    BlueServerCoordinator(
      context = applicationContext,
      dao = database.blueServerDao(),
      repository = chatRepository,
      localNodeId = nodeIdentityManager.nodeId,
    )
  }

  val remoteControlCoordinator: RemoteControlCoordinator by lazy {
    RemoteControlCoordinator(
      context = applicationContext,
      getLocalUserName = { chatRepository.userName.value },
      getBluetoothStatusText = {
        val state = bluetoothManager.connectionState.value
        val count = bluetoothManager.activePeerSessions.value.size
        "Disponibilidad: ${bluetoothManager.availability.value.name} • Pares activos: $count • ${state::class.simpleName}"
      },
    )
  }

  val bluetoothBridgeCoordinator: BluetoothBridgeCoordinator by lazy {
    BluetoothBridgeCoordinator(
      context = applicationContext,
      localNodeId = nodeIdentityManager.nodeId,
      localPublicKeyBase64 = nodeIdentityManager.publicKeyBase64,
      getLocalDisplayName = { chatRepository.userName.value },
      signBytes = { bytes -> nodeIdentityManager.signBytes(bytes) },
      deriveSharedSecret = { ephPub -> nodeIdentityManager.deriveEcdhSharedSecret(ephPub) },
    )
  }

  val walkieTalkieEngine: WalkieTalkieEngine by lazy {
    WalkieTalkieEngine(
      context = applicationContext,
      getLocalName = { chatRepository.userName.value },
      broadcastPacket = { frame -> bluetoothManager.broadcastCommsPacket(frame) },
      localNodeId = nodeIdentityManager.nodeId,
    )
  }

  val callManager: CallManager by lazy {
    CallManager(
      context = applicationContext,
      getLocalName = { chatRepository.userName.value },
      sendPacketToPeer = { addr, pkt -> bluetoothManager.sendCommsPacketToPeer(addr, pkt) },
    )
  }

  val nearbyShareManager: NearbyShareManager by lazy {
    NearbyShareManager(context = applicationContext)
  }

  val locationCoverageTracker: LocationCoverageTracker by lazy {
    LocationCoverageTracker(
      context = applicationContext,
      localNodeId = nodeIdentityManager.nodeId,
      getLocalName = { chatRepository.userName.value },
      getBridgeStats = {
        val state = bluetoothBridgeCoordinator.uiState.value
        val activePeers = bluetoothManager.activePeerSessions.value.size
        val bridges = maxOf(state.counters.nearbyDevicesCount, activePeers)
        val hops = maxOf(state.counters.activeDirectLinksCount, if (bridges > 0) 1 else 0)
        bridges to hops
      },
      isInternetShareEnabled = { chatRepository.coverageShareEnabled.value },
      getEndpointUrl = { chatRepository.coverageEndpointUrl.value },
      getConnectedBridgeNodeIds = {
        val state = bluetoothBridgeCoordinator.uiState.value
        val directIds = state.nodes.filter { it.isDirectNeighbor }.map { it.nodeId }
        directIds.distinct().take(20)
      },
      getSignalTelemetry = {
        val peerRssi = bluetoothManager.activePeerSessions.value.mapNotNull { it.rssi }
        val radarRssi = bluetoothManager.bleRadarNodes.value.map { it.rssi }
        val wifiLinked = nearbyShareManager.uiState.value.isConnected
        (peerRssi + radarRssi) to wifiLinked
      },
    )
  }

  val bluetoothManager: BluetoothChatManager by lazy {
    BluetoothChatManager(
      context = applicationContext,
      repository = chatRepository,
      blueNetRepository = blueNetRepository,
      identity = nodeIdentityManager,
    ).also { mgr ->
      mgr.attachServerCoordinator(blueServerCoordinator)
      mgr.attachBridgeCoordinator(bluetoothBridgeCoordinator)
      mgr.attachCommsHandlers(
        onWalkieFrame = { frame -> walkieTalkieEngine.handleIncomingFrame(frame) },
        onCallPacket = { addr, name, pkt -> callManager.handleIncomingPacket(addr, name, pkt) },
        onCoverageBeacon = { beacon -> locationCoverageTracker.ingestRemoteBeacon(beacon) },
        onPeersChanged = {
          callManager.onActivePeersChanged(mgr.activePeerSessions.value)
          locationCoverageTracker.refreshCapabilitiesAndMetrics()
          val beacon = locationCoverageTracker.buildLocalCoverageBeacon()
          mgr.broadcastCommsPacket(beacon)
        },
      )
      mgr.attachRemoteControlCoordinator(remoteControlCoordinator) { actionType, payload, xNorm, yNorm ->
        when (actionType) {
          "TAP", "LONG_PRESS", "SWIPE" -> {
            Triple(
              true,
              true,
              "Puntero visual en (${(xNorm * 100).toInt()}%, ${(yNorm * 100).toInt()}%) dentro de BlueChat",
            )
          }
          "BACK", "NAV_TAB", "APP_ACTION" -> {
            val res =
              blueServerCoordinator.deviceController.handleDeviceOrAppCommand(
                "app",
                if (actionType == "BACK") listOf("nav", "home")
                else payload.split(" ").filter { it.isNotBlank() },
              )
            if (res != null) {
              Triple(res.first == 0, true, res.second)
            } else {
              Triple(false, true, "Comando interno no reconocido.")
            }
          }
          "TERMINAL_CMD" -> {
            val project = blueServerCoordinator.sandboxManager.createProjectWithTemplate(
              "RemoteExec",
              com.example.data.local.ServerRuntimeType.PYTHON,
              nodeIdentityManager.nodeId,
            )
            val out = blueServerCoordinator.terminalEngine.executeCommand(payload, project, "") {}
            Triple(out.exitCode == 0, true, out.stdout.ifBlank { out.stderr.ifBlank { "Ejecutado" } })
          }
          "EXTERNAL_OS_GESTURE" -> {
            Triple(
              false,
              false,
              "Acción fuera de la app no ejecutada",
            )
          }
          else -> Triple(false, false, "Acción $actionType no compatible sin AccessibilityService")
        }
      }
    }
  }
}
