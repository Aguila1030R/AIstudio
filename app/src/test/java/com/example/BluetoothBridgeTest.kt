package com.example

import android.util.Base64
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BlueChatProtocol
import com.example.bluetooth.BluetoothAvailability
import com.example.bridge.BluetoothBridgeCoordinator
import com.example.bridge.BridgeEndToEndCipher
import com.example.bridge.BridgeMessageDirection
import com.example.bridge.BridgeMessageStatus
import com.example.bridge.BridgeMode
import com.example.bridge.BridgeNodeInfo
import com.example.bridge.BridgePendingJoinRequest
import com.example.bridge.BridgeRouteCase
import com.example.bridge.BridgeRouter
import com.example.bridge.BridgeUiState
import com.example.security.NodeIdentityManager
import com.example.ui.screens.BluetoothBridgeScreen
import com.example.ui.theme.BlueChatTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BluetoothBridgeTest {

  @get:Rule val composeTestRule = createComposeRule()

  private class TestIdentity(val label: String) {
    val pair: KeyPair =
      KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()
    val pubB64: String = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
    val nodeId: String = NodeIdentityManager.deriveNodeIdFromPublicKeyBytes(pair.public.encoded)

    fun signBytes(payload: ByteArray): String {
      val sig = Signature.getInstance("SHA256withECDSA")
      sig.initSign(pair.private)
      sig.update(payload)
      return Base64.encodeToString(sig.sign(), Base64.NO_WRAP)
    }

    fun deriveSecret(remotePubB64: String): ByteArray {
      val bytes = Base64.decode(remotePubB64, Base64.NO_WRAP)
      val remotePub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
      val agreement = KeyAgreement.getInstance("ECDH")
      agreement.init(pair.private)
      agreement.doPhase(remotePub, true)
      return agreement.generateSecret()
    }
  }

  @Test
  fun `protocol roundtrips all bluetooth puente packets`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val topo =
      BlueChatPacket.BridgeTopologyAnnounce(
        originNodeId = "node-a",
        displayName = "Tel A",
        publicKeyBase64 = "PUBKEY",
        bridgeMode = "ON",
        neighbors = listOf("node-b", "node-c"),
        authorizedRequesterIds = listOf("node-x"),
        timestamp = 1000L,
        seq = 7L,
        hopCount = 2,
        visitedNodeIds = listOf("node-a", "node-b"),
        signatureBase64 = "SIG",
      )
    val joinReq =
      BlueChatPacket.BridgeJoinRequest(
        requestId = "jr-1",
        requesterNodeId = "node-a",
        requesterName = "Tel A",
        requesterPublicKeyBase64 = "PUBA",
        targetBridgeNodeId = "node-b",
        timestamp = 2000L,
      )
    val joinRes =
      BlueChatPacket.BridgeJoinResponse(
        requestId = "jr-1",
        bridgeNodeId = "node-b",
        bridgeName = "Tel B",
        accepted = true,
        mode = "MANUAL",
        reason = "Autorizado",
        timestamp = 2100L,
      )
    val env =
      BlueChatPacket.BridgeRoutedEnvelope(
        messageId = "msg-1",
        senderNodeId = "node-a",
        senderName = "Tel A",
        senderPublicKeyBase64 = "PUBA",
        recipientNodeId = "node-e",
        ephemeralPubKeyBase64 = "EPH",
        ivBase64 = "IV",
        ciphertextBase64 = "CT",
        plannedRoute = listOf("node-a", "node-b", "node-c", "node-d", "node-e"),
        visitedNodeIds = listOf("node-a", "node-b"),
        hopCount = 1,
        createdAt = 3000L,
        expiresAt = 9000L,
        isAck = false,
        ackForMessageId = "",
        signatureBase64 = "SIGENV",
      )

    listOf(topo, joinReq, joinRes, env).forEach { BlueChatProtocol.writePacket(dataOut, it) }

    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    assertEquals(topo, BlueChatProtocol.readPacket(dataIn))
    assertEquals(joinReq, BlueChatProtocol.readPacket(dataIn))
    assertEquals(joinRes, BlueChatProtocol.readPacket(dataIn))
    assertEquals(env, BlueChatProtocol.readPacket(dataIn))
  }

  @Test
  fun `e2e cipher decrypts only at target recipient and rejects relays and tampering`() {
    val senderA = TestIdentity("A")
    val relayB = TestIdentity("B")
    val recipientE = TestIdentity("E")

    val sealed =
      BridgeEndToEndCipher.sealPayload(
        messageId = "m-e2e",
        senderNodeId = senderA.nodeId,
        recipientNodeId = recipientE.nodeId,
        recipientPublicKeyBase64 = recipientE.pubB64,
        plaintext = "Mensaje secreto multisalto",
        createdAt = 1000L,
        expiresAt = 50000L,
        signBytes = senderA::signBytes,
      )

    // Relay B cannot decrypt even if it has the sealed envelope
    val relayAttempt =
      BridgeEndToEndCipher.openPayload(
        messageId = "m-e2e",
        senderNodeId = senderA.nodeId,
        senderPublicKeyBase64 = senderA.pubB64,
        recipientNodeId = recipientE.nodeId,
        ephemeralPubKeyBase64 = sealed.ephemeralPubKeyBase64,
        ivBase64 = sealed.ivBase64,
        ciphertextBase64 = sealed.ciphertextBase64,
        createdAt = 1000L,
        expiresAt = 50000L,
        isAck = false,
        ackForMessageId = "",
        signatureBase64 = sealed.signatureBase64,
        deriveSharedSecret = relayB::deriveSecret,
      )
    assertTrue(relayAttempt.isFailure)

    // Target E decrypts cleanly
    val ok =
      BridgeEndToEndCipher.openPayload(
        messageId = "m-e2e",
        senderNodeId = senderA.nodeId,
        senderPublicKeyBase64 = senderA.pubB64,
        recipientNodeId = recipientE.nodeId,
        ephemeralPubKeyBase64 = sealed.ephemeralPubKeyBase64,
        ivBase64 = sealed.ivBase64,
        ciphertextBase64 = sealed.ciphertextBase64,
        createdAt = 1000L,
        expiresAt = 50000L,
        isAck = false,
        ackForMessageId = "",
        signatureBase64 = sealed.signatureBase64,
        deriveSharedSecret = recipientE::deriveSecret,
      )
    assertEquals("Mensaje secreto multisalto", ok.getOrThrow())

    // Tampered ciphertext is rejected by signature & GCM
    val tampered =
      BridgeEndToEndCipher.openPayload(
        messageId = "m-e2e",
        senderNodeId = senderA.nodeId,
        senderPublicKeyBase64 = senderA.pubB64,
        recipientNodeId = recipientE.nodeId,
        ephemeralPubKeyBase64 = sealed.ephemeralPubKeyBase64,
        ivBase64 = sealed.ivBase64,
        ciphertextBase64 = "AAAA" + sealed.ciphertextBase64,
        createdAt = 1000L,
        expiresAt = 50000L,
        isAck = false,
        ackForMessageId = "",
        signatureBase64 = sealed.signatureBase64,
        deriveSharedSecret = recipientE::deriveSecret,
      )
    assertTrue(tampered.isFailure)
  }

  @Test
  fun `router handles case A direct, case B single bridge, case C 5-hop chain, modes, and failover`() {
    fun node(id: String, mode: BridgeMode, auth: Set<String> = emptySet()) =
      BridgeNodeInfo(id, id, "pub-$id", mode, isDirectNeighbor = false, authorizedRequesterIds = auth)

    // Case A: Direct link wins even if bridge also exists
    val directAdj =
      mapOf(
        "A" to setOf("B", "E"),
        "B" to setOf("A", "E"),
        "E" to setOf("A", "B"),
      )
    val directNodes = mapOf("B" to node("B", BridgeMode.ON), "E" to node("E", BridgeMode.OFF))
    val caseA = BridgeRouter.findShortestRoute("A", "E", "A", directNodes, directAdj)
    assertEquals(listOf("A", "E"), caseA)
    assertEquals(BridgeRouteCase.DIRECT, BridgeRouter.classifyRoute("E", caseA).routeCase)

    // Case B: 1 bridge
    val oneBridgeAdj = mapOf("A" to setOf("B"), "B" to setOf("A", "E"), "E" to setOf("B"))
    val caseB = BridgeRouter.findShortestRoute("A", "E", "A", directNodes, oneBridgeAdj)
    assertEquals(listOf("A", "B", "E"), caseB)
    assertEquals(BridgeRouteCase.SINGLE_BRIDGE, BridgeRouter.classifyRoute("E", caseB).routeCase)

    // Case C: 5-hop chain A -> B -> C -> D -> E -> F (no artificial 2-3 hop cap!)
    val chainAdj =
      mapOf(
        "A" to setOf("B"),
        "B" to setOf("A", "C"),
        "C" to setOf("B", "D"),
        "D" to setOf("C", "E"),
        "E" to setOf("D", "F"),
        "F" to setOf("E"),
      )
    val chainNodes =
      mapOf(
        "B" to node("B", BridgeMode.ON),
        "C" to node("C", BridgeMode.MANUAL, auth = setOf("A")),
        "D" to node("D", BridgeMode.ON),
        "E" to node("E", BridgeMode.ON),
        "F" to node("F", BridgeMode.OFF),
      )
    val caseC = BridgeRouter.findShortestRoute("A", "F", "A", chainNodes, chainAdj)
    assertEquals(listOf("A", "B", "C", "D", "E", "F"), caseC)
    val preview = BridgeRouter.classifyRoute("F", caseC)
    assertEquals(BridgeRouteCase.MULTI_HOP, preview.routeCase)
    assertEquals(4, preview.relayCount)

    // Return ACK through MANUAL node C that authorized A
    val ackRoute =
      BridgeRouter.findShortestRoute("F", "A", "F", chainNodes, chainAdj, isAckReturn = true)
    assertEquals(listOf("F", "E", "D", "C", "B", "A"), ackRoute)

    // Unauthorized MANUAL node C blocks route
    val unauthNodes = chainNodes + ("C" to node("C", BridgeMode.MANUAL, auth = emptySet()))
    assertNull(BridgeRouter.findShortestRoute("A", "F", "A", unauthNodes, chainAdj))

    // OFF node D blocks route
    val offNodes = chainNodes + ("D" to node("D", BridgeMode.OFF))
    assertNull(BridgeRouter.findShortestRoute("A", "F", "A", offNodes, chainAdj))

    // Failover excludes dropped bridge B and picks alt path X -> C
    val altAdj =
      mapOf(
        "A" to setOf("B", "X"),
        "B" to setOf("A", "C"),
        "X" to setOf("A", "C"),
        "C" to setOf("B", "X", "F"),
        "F" to setOf("C"),
      )
    val altNodes = mapOf("B" to node("B", BridgeMode.ON), "X" to node("X", BridgeMode.ON), "C" to node("C", BridgeMode.ON), "F" to node("F", BridgeMode.OFF))
    assertEquals(
      listOf("A", "X", "C", "F"),
      BridgeRouter.findShortestRoute("A", "F", "A", altNodes, altAdj, excludedNodeIds = setOf("B")),
    )
  }

  @Test
  fun `5-node coordinator chain delivers encrypted message with manual approval and real ack`() =
    runTest {
      var clock = 1_000_000L
      val ids = listOf("A", "B", "C", "D", "E").associateWith { TestIdentity(it) }
      val coordinators = mutableMapOf<String, BluetoothBridgeCoordinator>()
      val inFlight = ConcurrentLinkedQueue<Triple<String, String, BlueChatPacket>>()

      ids.forEach { (label, id) ->
        coordinators[label] =
          BluetoothBridgeCoordinator(
            context = null,
            localNodeId = id.nodeId,
            localPublicKeyBase64 = id.pubB64,
            getLocalDisplayName = { "Tel $label" },
            signBytes = id::signBytes,
            deriveSharedSecret = id::deriveSecret,
            nowMs = { clock },
          )
      }

      // Wire transport strictly as chain A-B-C-D-E
      val links =
        mapOf(
          "A" to listOf("B"),
          "B" to listOf("A", "C"),
          "C" to listOf("B", "D"),
          "D" to listOf("C", "E"),
          "E" to listOf("D"),
        )
      val idToLabel = ids.entries.associate { it.value.nodeId to it.key }

      coordinators.forEach { (label, coord) ->
        coord.attachTransport { targetNodeOrAddr, packet ->
          val targetLabel = idToLabel[targetNodeOrAddr] ?: return@attachTransport false
          if (targetLabel !in links[label].orEmpty()) return@attachTransport false
          inFlight.add(Triple(label, targetLabel, packet))
          true
        }
        val peerUis =
          links[label].orEmpty().map { peerLabel ->
            val pId = ids[peerLabel]!!
            ActivePeerUi(address = pId.nodeId, name = "Tel $peerLabel", nodeId = pId.nodeId, isEncrypted = true)
          }
        coord.onPeersUpdated(peerUis)
      }

      suspend fun drainQueue() {
        var safety = 0
        while (safety < 300) {
          val item = inFlight.poll() ?: break
          safety++
          val (from, to, pkt) = item
          val fromId = ids[from]!!
          coordinators[to]!!.handleIncomingPacket(fromId.nodeId, "Tel $from", fromId.nodeId, pkt)
        }
      }

      // Set modes: B=ON, C=MANUAL, D=ON, E=OFF
      coordinators["B"]!!.setBridgeMode(BridgeMode.ON)
      coordinators["C"]!!.setBridgeMode(BridgeMode.MANUAL)
      coordinators["D"]!!.setBridgeMode(BridgeMode.ON)
      coordinators["E"]!!.setBridgeMode(BridgeMode.OFF)

      // Propagate topology so nodes know each other
      coordinators.values.forEach { it.broadcastLocalTopology() }
      drainQueue()

      // Before approving C, A should NOT be able to reach E
      val previewBefore = coordinators["A"]!!.previewRouteFor(ids["E"]!!.nodeId)
      assertEquals(BridgeRouteCase.NONE, previewBefore.routeCase)

      // Request participation from MANUAL bridge C
      val reqRes = coordinators["A"]!!.requestBridgeParticipation(ids["C"]!!.nodeId)
      assertTrue(reqRes.isSuccess)
      drainQueue()

      val pendingOnC = coordinators["C"]!!.uiState.value.pendingJoinRequests
      assertEquals(1, pendingOnC.size)
      coordinators["C"]!!.respondToJoinRequest(pendingOnC.first().requestId, accepted = true)
      drainQueue()

      // Re-announce topology so everyone sees updated authorization on C
      coordinators.values.forEach { it.broadcastLocalTopology() }
      drainQueue()

      val previewAfter = coordinators["A"]!!.previewRouteFor(ids["E"]!!.nodeId)
      assertEquals(BridgeRouteCase.MULTI_HOP, previewAfter.routeCase)
      assertEquals(3, previewAfter.relayCount) // B, C, D

      // Send real E2E encrypted message A -> B -> C -> D -> E
      val secret = "Hola desde A hasta E por 3 puentes!"
      val sendRes =
        coordinators["A"]!!.sendEncryptedMessage(
          recipientNodeId = ids["E"]!!.nodeId,
          plaintext = secret,
          overrideRecipientPubKey = ids["E"]!!.pubB64,
          customTtlMinutes = 10,
        )
      assertTrue(sendRes.isSuccess)
      val sentId = sendRes.getOrThrow().messageId

      // Before ACK arrives, status must be IN_TRANSIT (never fake DELIVERED!)
      assertEquals(
        BridgeMessageStatus.IN_TRANSIT,
        coordinators["A"]!!.uiState.value.messages.first { it.messageId == sentId }.status,
      )

      drainQueue()

      // Recipient E decrypted exact plaintext
      val msgOnE =
        coordinators["E"]!!.uiState.value.messages.firstOrNull {
          it.direction == BridgeMessageDirection.INCOMING && it.messageId == sentId
        }
      assertNotNull(msgOnE)
      assertEquals(secret, msgOnE!!.previewText)

      // Intermediate relays B, C, D NEVER see plaintext
      listOf("B", "C", "D").forEach { relay ->
        val relayed =
          coordinators[relay]!!.uiState.value.messages.firstOrNull { it.messageId == sentId }
        assertNotNull(relayed)
        assertFalse(relayed!!.previewText.contains(secret))
        assertTrue(relayed.previewText.contains("no puede leerlo"))
      }

      // Sender A received REAL E2E ACK back across D -> C -> B -> A and marked DELIVERED
      val finalOnA =
        coordinators["A"]!!.uiState.value.messages.first { it.messageId == sentId }
      assertEquals(BridgeMessageStatus.DELIVERED, finalOnA.status)
      assertNotNull(finalOnA.ackReceivedAtMs)

      // Test expiration for an unreachable/unacked message
      coordinators["B"]!!.setBridgeMode(BridgeMode.OFF)
      coordinators["B"]!!.broadcastLocalTopology()
      drainQueue()
      val unacked =
        coordinators["A"]!!.sendEncryptedMessage(
          recipientNodeId = ids["E"]!!.nodeId,
          plaintext = "Caducará",
          overrideRecipientPubKey = ids["E"]!!.pubB64,
          customTtlMinutes = 5,
        ).getOrThrow()
      clock += 6 * 60_000L
      coordinators["A"]!!.runMaintenanceTick()
      val expiredRecord =
        coordinators["A"]!!.uiState.value.messages.first { it.messageId == unacked.messageId }
      assertEquals(BridgeMessageStatus.EXPIRED, expiredRecord.status)

      coordinators.values.forEach { it.shutdown() }
    }

  @Test
  fun `bridge screen displays modes, map, pending manual request, and dispatches mode changes`() {
    var selectedMode = BridgeMode.OFF
    composeTestRule.setContent {
      BlueChatTheme {
        BluetoothBridgeScreen(
          state =
            BridgeUiState(
              localNodeId = "1111222233334444",
              localDisplayName = "Mi Teléfono",
              mode = BridgeMode.MANUAL,
              pendingJoinRequests =
                listOf(
                  BridgePendingJoinRequest(
                    requestId = "req-1",
                    requesterNodeId = "aaaabbbbccccdddd",
                    requesterName = "Tel Vecino",
                    requesterPublicKeyBase64 = "pub",
                    receivedAtMs = 1000L,
                  )
                ),
            ),
          availability = BluetoothAvailability.READY,
          snackbarHostState = SnackbarHostState(),
          onBack = {},
          onChangeMode = { selectedMode = it },
          onRespondJoinRequest = { _, _ -> },
          onRevokeAuthorizedPeer = {},
          onClearAuthorizedPeers = {},
          onRequestBridgeParticipation = {},
          onPreviewRoute = {
            com.example.bridge.BridgeRoutePreview(it, BridgeRouteCase.NONE, emptyList(), 0)
          },
          onGetUnauthorizedManualBridges = { emptyList() },
          onSendMessage = { _, _, _ -> },
          onRefreshTopology = {},
          onGoToBluetoothScan = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("bridge_mode_off").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bridge_mode_on").assertIsDisplayed().performClick()
    composeTestRule.onNodeWithTag("bridge_mode_manual").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bridge_lazy_list").performScrollToNode(hasTestTag("bridge_pending_request_card"))
    composeTestRule.onNodeWithTag("bridge_pending_request_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bridge_lazy_list").performScrollToNode(hasTestTag("bridge_topology_map"))
    composeTestRule.onNodeWithTag("bridge_topology_map").assertIsDisplayed()
    assertEquals(BridgeMode.ON, selectedMode)
  }
}
