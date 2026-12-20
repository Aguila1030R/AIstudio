package com.example

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BlueChatProtocol
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothDeviceUi
import com.example.bluetooth.ConnectionState
import com.example.bridge.BluetoothBridgeCoordinator
import com.example.bridge.BridgeMode
import com.example.comms.CallManager
import com.example.comms.CallPhase
import com.example.comms.CallUiState
import com.example.comms.CoverageRankingEntry
import com.example.comms.HardwareRangeProfile
import com.example.comms.LocationCoverageTracker
import com.example.comms.LocationCoverageUiState
import com.example.comms.NearbyShareUiState
import com.example.comms.RangeCapabilitiesInspector
import com.example.comms.WalkieTalkieEngine
import com.example.comms.WalkieTalkieUiState
import com.example.comms.WebMercator
import com.example.comms.WorldMapTileCache
import com.example.ui.designsystem.BlueCollapsibleSection
import com.example.ui.modules.AppModuleCategory
import com.example.ui.modules.AppModuleId
import com.example.ui.modules.AppModuleRegistry
import com.example.ui.modules.AppModuleSnapshot
import com.example.ui.screens.CallsAndWalkieScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MapCoverageScreen
import com.example.ui.screens.ModulesHubScreen
import com.example.ui.screens.QuickShareScreen
import com.example.ui.screens.TermsAgreementScreen
import com.example.ui.screens.ToolsDirectoryScreen
import com.example.ui.theme.BlueChatTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DesignSystemAndHubTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun appModuleRegistry_buildsLiveStatusesAndFiltersCleanly() {
    val modules =
      AppModuleRegistry.buildModules(
        AppModuleSnapshot(
          activePeerCount = 2,
          remoteControlActive = true,
          remotePeerName = "Pixel",
          bridgeModeLabel = "Prendido",
          bridgeActiveNodesCount = 4,
          serversCount = 3,
          localAiLoaded = true,
        )
      )

    assertTrue(modules.size >= 10)
    val bridge = modules.first { it.id == AppModuleId.BRIDGE }
    assertTrue(bridge.isActive)
    assertEquals("Prendido", bridge.badgeText)

    val ai = modules.first { it.id == AppModuleId.LOCAL_AI }
    assertTrue(ai.isActive)
    assertEquals("LLM", ai.badgeText)

    val labOnly = AppModuleRegistry.filterModules(modules, AppModuleCategory.LAB, "")
    assertTrue(labOnly.all { it.category == AppModuleCategory.LAB })
    assertTrue(labOnly.any { it.id == AppModuleId.TERMINAL })

    val byKeyword = AppModuleRegistry.filterModules(modules, null, "ecdh")
    assertEquals(listOf(AppModuleId.BRIDGE), byKeyword.map { it.id })
  }

  @Test
  fun modulesHubScreen_filtersAndDispatchesOpenAndPin() {
    val modules = AppModuleRegistry.buildModules(AppModuleSnapshot())
    var openedId: AppModuleId? = null
    var toggledPin: AppModuleId? = null

    composeTestRule.setContent {
      BlueChatTheme {
        ModulesHubScreen(
          modules = modules,
          pinnedIds = AppModuleRegistry.defaultPinnedIds,
          onTogglePin = { toggledPin = it },
          onOpenModule = { openedId = it },
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("modules_hub_search_input").performTextInput("terminal")
    composeTestRule.onNodeWithTag("hub_module_terminal").assertIsDisplayed()
    composeTestRule.onNodeWithTag("pin_module_terminal").performClick()
    assertEquals(AppModuleId.TERMINAL, toggledPin)

    composeTestRule.onNodeWithTag("hub_module_terminal").performClick()
    assertEquals(AppModuleId.TERMINAL, openedId)
  }

  @Test
  fun homeScreen_showsCalmChatsLayoutQueueChipAndExpandsPairedDevices() {
    var flushed = false
    val paired =
      listOf(
        BluetoothDeviceUi(
          address = "AA:BB:CC:DD:EE:01",
          name = "Pixel 8",
          isPaired = true,
          deviceTypeLabel = "Teléfono",
        )
      )

    composeTestRule.setContent {
      BlueChatTheme {
        HomeScreen(
          userName = "Alex",
          profileAvatarPath = null,
          profileColorIndex = 0,
          availability = BluetoothAvailability.READY,
          connectionState = ConnectionState.Disconnected(),
          reconnectStatus = null,
          isDiscovering = false,
          pairedDevices = paired,
          discoveredDevices = emptyList(),
          conversations = emptyList(),
          contacts = emptyList(),
          queuedMessagesCount = 3,
          onFlushAllQueued = { flushed = true },
          onOpenProfile = {},
          onRequestPermissions = {},
          onEnableBluetooth = {},
          onStartDiscovery = {},
          onStopDiscovery = {},
          onStartWaiting = {},
          onStopWaiting = {},
          onConnectDevice = {},
          onSaveDeviceAsContact = {},
          onRetryReconnectNow = { _, _ -> },
          onCancelAutoReconnect = {},
          onOpenChat = { _, _ -> },
          onDisconnect = {},
          onDeleteConversation = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("search_devices_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("wait_connection_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("home_queue_chip").assertIsDisplayed().performClick()
    assertTrue(flushed)

    composeTestRule
      .onNodeWithTag("home_lazy_list")
      .performScrollToNode(hasTestTag("home_paired_devices_toggle"))
    composeTestRule.onNodeWithTag("home_paired_devices_toggle").performClick()
    composeTestRule.onNodeWithText("Pixel 8").assertIsDisplayed()
  }

  @Test
  fun termsAgreementScreen_opensFullTermsAndAccepts() {
    var accepted = false
    composeTestRule.setContent {
      BlueChatTheme {
        TermsAgreementScreen(onAccept = { accepted = true })
      }
    }

    composeTestRule.onNodeWithTag("terms_agreement_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("terms_full_link").assertIsDisplayed().performClick()
    composeTestRule.onNodeWithText("Términos y condiciones").assertIsDisplayed()
    composeTestRule.onNodeWithText("Cerrar").performClick()
    composeTestRule
      .onNodeWithTag("terms_accept_button")
      .performScrollTo()
      .assertIsDisplayed()
      .performClick()
    assertTrue(accepted)
  }

  @Test
  fun mapCoverageScreen_switchesToRankingAndTogglesInternetSync() {
    var toggled = false
    val state =
      LocationCoverageUiState(
        hasLocationPermission = true,
        rangeProfile =
          HardwareRangeProfile(
            supportsBluetoothClassic = true,
            supportsBle = true,
            supportsBleCodedPhy = false,
            supportsBle2MPhy = true,
            supportsWifiDirect = true,
            singleHopRadiusMeters = 100,
            maxEstimatedChainKm = 0.3,
            summaryLabel = "BT + Wi-Fi Direct",
          ),
        rankingEntries =
          listOf(
            CoverageRankingEntry(
              nodeId = "local",
              displayName = "Mi Teléfono",
              hasLocation = true,
              latitude = 19.4326,
              longitude = -99.1332,
              localRadiusMeters = 100,
              bridgeNodesCount = 2,
              maxHopCount = 2,
              coverageAreaKm2 = 0.09,
              supportsLongRangePhy = false,
              isLocal = true,
              lastUpdatedMs = System.currentTimeMillis(),
            )
          ),
      )

    composeTestRule.setContent {
      BlueChatTheme {
        MapCoverageScreen(
          coverageState = state,
          bridgeNodes = emptyList(),
          coverageShareEnabled = false,
          coverageEndpointUrl = "",
          onToggleCoverageShare = { toggled = it },
          onUpdateEndpointUrl = {},
          onRequestLocationPermission = {},
          onRefresh = {},
          onOpenBridge = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("coverage_map_canvas").assertIsDisplayed()
    composeTestRule.onNodeWithTag("map_tab_ranking").performClick()
    composeTestRule.onNodeWithTag("coverage_ranking_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("coverage_internet_switch").performClick()
    assertTrue(toggled)
  }

  @Test
  fun callsAndWalkieScreen_switchesBetweenWalkieAndCalls() {
    composeTestRule.setContent {
      BlueChatTheme {
        CallsAndWalkieScreen(
          walkieState = WalkieTalkieUiState(),
          callState = CallUiState(),
          activePeers = emptyList(),
          onSelectWalkieChannel = {},
          onStartPushToTalk = {},
          onStopPushToTalk = {},
          onStartCall = { _, _, _ -> },
          onAcceptCall = {},
          onRejectCall = {},
          onHangupCall = {},
          onToggleMute = {},
          onToggleCamera = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("walkie_ptt_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("calls_tab_voice_video").performClick()
    composeTestRule.onNodeWithTag("calls_tab_walkie").performClick()
    composeTestRule.onNodeWithTag("walkie_ptt_button").assertIsDisplayed()
  }

  @Test
  fun quickShareAndToolsDirectory_renderPrimaryActions() {
    var quickShareOpened = false
    var bridgeOpened = false
    composeTestRule.setContent {
      BlueChatTheme {
        ToolsDirectoryScreen(
          queuedMessagesCount = 2,
          bridgeModeLabel = "Prendido",
          activePeersCount = 1,
          onFlushQueue = {},
          onOpenQuickShare = { quickShareOpened = true },
          onOpenBlueNet = {},
          onOpenBridge = { bridgeOpened = true },
          onOpenRemoteControl = {},
          onOpenServer = {},
          onOpenLocalAi = {},
          onOpenContacts = {},
          onOpenProfile = {},
          onOpenSettings = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("tools_queue_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tools_quick_share").performClick()
    composeTestRule.onNodeWithTag("tools_bridge").performClick()
    assertTrue(quickShareOpened)
    assertTrue(bridgeOpened)
  }

  @Test
  fun quickShareScreen_displaysWifiDirectAndSystemButtons() {
    composeTestRule.setContent {
      BlueChatTheme {
        QuickShareScreen(
          state = NearbyShareUiState(isSupported = true),
          onStartDiscovery = {},
          onConnectPeer = { _, _ -> },
          onDisconnectGroup = {},
          onSendWifiDirectFile = {},
          onLaunchQuickShare = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("wifidirect_primary_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("quick_share_system_button").assertIsDisplayed()
  }

  @Test
  fun protocol_roundTripsWalkieCallsAndCoveragePackets() {
    val packets =
      listOf(
        BlueChatPacket.WalkieTalkieFrame(
          channel = 3,
          senderName = "Nadia",
          sampleRateHz = 8000,
          pcmBase64 = "AAECAw==",
          isEndBeep = false,
          timestamp = 1700000001000L,
          frameId = "wt-frame-123",
          originNodeId = "node-nadia",
          hopCount = 2,
          ttl = 3,
        ),
        BlueChatPacket.CallInvite(
          callId = "call-1",
          callerName = "Leo",
          isVideo = true,
          timestamp = 1700000002000L,
        ),
        BlueChatPacket.CallAudioFrame(
          callId = "call-1",
          pcmBase64 = "BAUGBw==",
          sampleRateHz = 8000,
        ),
        BlueChatPacket.CallVideoFrame(
          callId = "call-1",
          width = 160,
          height = 120,
          jpegBase64 = "/9j/4AAQ",
          timestamp = 1700000003000L,
        ),
        BlueChatPacket.CoverageBeacon(
          nodeId = "node-9",
          displayName = "Puente Norte",
          hasLocation = true,
          latitude = 19.4326,
          longitude = -99.1332,
          accuracyMeters = 12.5f,
          localRadiusMeters = 450,
          bridgeNodesCount = 3,
          maxHopCount = 3,
          coverageAreaKm2 = 1.85,
          supportsLongRangePhy = true,
          timestamp = 1700000004000L,
        ),
      )

    val out = ByteArrayOutputStream()
    val dataOut = DataOutputStream(out)
    packets.forEach { BlueChatProtocol.writePacket(dataOut, it) }

    val dataIn = DataInputStream(ByteArrayInputStream(out.toByteArray()))
    val decoded = packets.map { BlueChatProtocol.readPacket(dataIn) }
    assertEquals(packets, decoded)
  }

  @Test
  fun collapsibleSection_togglesContentVisibility() {
    var expanded by mutableStateOf(false)
    composeTestRule.setContent {
      BlueChatTheme {
        BlueCollapsibleSection(
          title = "Detalles",
          summary = "Contraído",
          expanded = expanded,
          onToggle = { expanded = !expanded },
          headerTestTag = "test_collapsible_header",
        ) {
          Text("Contenido desplegado")
        }
      }
    }

    composeTestRule.onNodeWithText("Contraído").assertIsDisplayed()
    composeTestRule.onNodeWithTag("test_collapsible_header").performClick()
    composeTestRule.onNodeWithText("Contenido desplegado").assertIsDisplayed()
  }

  @Test
  fun walkieTalkieEngine_deduplicatesRelayedFramesAndIgnoresOwnEcho() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val engine =
      WalkieTalkieEngine(
        context = context,
        getLocalName = { "Local" },
        broadcastPacket = { true },
        localNodeId = "node-local",
      )
    try {
      engine.setChannel(2)
      // 1) Own origin echo must be ignored
      engine.handleIncomingFrame(
        BlueChatPacket.WalkieTalkieFrame(
          channel = 2,
          senderName = "Local",
          pcmBase64 = "AAECAw==",
          frameId = "echo-1",
          originNodeId = "node-local",
          hopCount = 1,
        )
      )
      assertEquals(0, engine.uiState.value.relayedFramesReceived)

      // 2) Relayed frame from peer on channel 2 should increment relayed counter and update hop count
      engine.handleIncomingFrame(
        BlueChatPacket.WalkieTalkieFrame(
          channel = 2,
          senderName = "Ana",
          pcmBase64 = "AAECAw==",
          frameId = "relay-1",
          originNodeId = "node-ana",
          hopCount = 2,
        )
      )
      assertEquals(1, engine.uiState.value.relayedFramesReceived)
      assertEquals(2, engine.uiState.value.lastHopCount)

      // 3) Duplicate frameId must not replay or increment counter again
      engine.handleIncomingFrame(
        BlueChatPacket.WalkieTalkieFrame(
          channel = 2,
          senderName = "Ana",
          pcmBase64 = "AAECAw==",
          frameId = "relay-1",
          originNodeId = "node-ana",
          hopCount = 2,
        )
      )
      assertEquals(1, engine.uiState.value.relayedFramesReceived)
    } finally {
      engine.release()
    }
  }

  @Test
  fun rangeCapabilitiesInspector_usesRealRssiTelemetryWhenObserved() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val baseline = RangeCapabilitiesInspector.inspect(context)
    assertFalse(baseline.isMeasuredSignal)
    assertNull(baseline.measuredRssiDbm)

    val measured =
      RangeCapabilitiesInspector.inspect(
        context = context,
        activeBridgeNodes = 2,
        maxHopsReached = 2,
        observedRssiDbm = listOf(-86, -64),
        isWifiDirectConnected = true,
      )
    assertTrue(measured.isMeasuredSignal)
    assertEquals(-64, measured.measuredRssiDbm)
    assertTrue(measured.wifiDirectLinked)
    assertNotNull(measured.nearestPeerDistanceMeters)
    assertTrue(measured.maxEstimatedChainKm > 0.0)
  }

  @Test
  fun bridgeCoordinator_respectsRelayModesForWalkieAndMesh() {
    val coord =
      BluetoothBridgeCoordinator(
        context = null,
        localNodeId = "local-node",
        localPublicKeyBase64 = "",
        getLocalDisplayName = { "Local" },
        signBytes = { "" },
        deriveSharedSecret = { ByteArray(32) },
      )
    try {
      coord.setBridgeMode(BridgeMode.OFF)
      assertFalse(coord.canRelayTrafficFrom("peer-a"))

      coord.setBridgeMode(BridgeMode.ON)
      assertTrue(coord.canRelayTrafficFrom("peer-a"))

      coord.setBridgeMode(BridgeMode.MANUAL)
      assertFalse(coord.canRelayTrafficFrom("unapproved-peer"))
    } finally {
      coord.shutdown()
    }
  }

  @Test
  fun callManager_endsActiveCallWhenPeerDisconnectsUnexpectedly() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val manager =
      CallManager(
        context = context,
        getLocalName = { "Yo" },
        sendPacketToPeer = { _, _ -> true },
      )
    try {
      val started = manager.startOutgoingCall("AA:BB:CC:DD:EE:99", "Carlos", isVideo = false)
      assertTrue(started)
      assertEquals(CallPhase.OUTGOING_RINGING, manager.uiState.value.phase)

      // Keeping the peer connected keeps the call alive
      manager.onActivePeersChanged(
        listOf(ActivePeerUi(address = "AA:BB:CC:DD:EE:99", name = "Carlos", nodeId = "c1"))
      )
      assertEquals(CallPhase.OUTGOING_RINGING, manager.uiState.value.phase)

      // Dropping the peer must cleanly tear down the call to IDLE
      manager.onActivePeersChanged(emptyList())
      assertEquals(CallPhase.IDLE, manager.uiState.value.phase)
      assertTrue(manager.uiState.value.statusMessage.contains("Carlos"))
    } finally {
      manager.release()
    }
  }

  @Test
  fun callsAndWalkieScreen_switchesToCallsModeWhenIncomingCallArrives() {
    var callState by mutableStateOf(CallUiState(phase = CallPhase.IDLE))
    composeTestRule.setContent {
      BlueChatTheme {
        CallsAndWalkieScreen(
          walkieState = WalkieTalkieUiState(),
          callState = callState,
          activePeers = emptyList(),
          onSelectWalkieChannel = {},
          onStartPushToTalk = {},
          onStopPushToTalk = {},
          onStartCall = { _, _, _ -> },
          onAcceptCall = {},
          onRejectCall = {},
          onHangupCall = {},
          onToggleMute = {},
          onToggleCamera = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("walkie_ptt_button").assertIsDisplayed()
    callState =
      CallUiState(
        phase = CallPhase.INCOMING_RINGING,
        callId = "call-99",
        peerAddress = "11:22:33:44:55:66",
        peerName = "Elena",
        isVideo = true,
      )
    composeTestRule.onNodeWithTag("call_accept_button").assertIsDisplayed()
  }

  @Test
  fun webMercatorAndTileCache_handleWideWorldViewAndCleanupSafely() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val ws = WebMercator.worldSize(2.0)
    assertEquals(-270.0, WebMercator.unwrappedWorldXToLon(-0.25 * ws, 2.0), 0.01)
    assertEquals(270.0, WebMercator.unwrappedWorldXToLon(1.25 * ws, 2.0), 0.01)

    val tileCache = WorldMapTileCache(context)
    try {
      assertNull(tileCache.getTile(z = 2, x = 1, y = 1, allowNetwork = false))
    } finally {
      tileCache.release()
    }
  }

  @Test
  fun locationCoverageTracker_doesNotOverwriteStatusWithMissingUrlErrorWhenFirestoreActive() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val tracker =
      LocationCoverageTracker(
        context = context,
        localNodeId = "node-test-1",
        getLocalName = { "Tester" },
        getBridgeStats = { 1 to 1 },
        isInternetShareEnabled = { true },
        getEndpointUrl = { "" },
      )
    tracker.refreshCapabilitiesAndMetrics(forceSync = false)
    val status = tracker.uiState.value.lastSyncStatus
    assertFalse(status.contains("Sin URL de servidor"))
  }
}
