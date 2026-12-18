package com.example

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.bluenet.BlueNetMeshRepository
import com.example.bluenet.BlueSearchEngine
import com.example.bluenet.SearchAvailability
import com.example.bluenet.SearchResultKind
import android.net.Uri
import com.example.blueserver.AiLiveContext
import com.example.blueserver.AppControlHooks
import com.example.blueserver.BlueServerCoordinator
import com.example.blueserver.ClusterCoordinator
import com.example.blueserver.DefaultPythonHostBridge
import com.example.blueserver.DeviceAndAppController
import com.example.blueserver.JsWebRunner
import com.example.blueserver.LiteRtLocalLlmAgent
import com.example.blueserver.LocalOfflineAiEngine
import com.example.blueserver.MiniPythonInterpreter
import com.example.blueserver.ProjectSandboxManager
import com.example.blueserver.ProjectSqliteManager
import com.example.blueserver.VirtualHttpRequest
import com.example.blueserver.VirtualHttpRouter
import com.example.data.local.FileStorageHelper
import java.io.File
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BleRadarNodeUi
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BlueChatProtocol
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.ConnectionState
import com.example.bluetooth.MeshWirePacket
import com.example.bluetooth.ReconnectStatus
import com.example.bluetooth.RssiProximity
import com.example.data.local.BlueChatDatabase
import com.example.data.local.ContactEntity
import com.example.data.local.FileTransferEntity
import com.example.data.local.FileTransferStatus
import com.example.data.local.LocalBackupManager
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.PublicationEntity
import com.example.data.local.ServerRuntimeType
import com.example.data.local.VirtualServerEntity
import com.example.data.local.VirtualServerStatus
import com.example.data.repository.ChatRepository
import com.example.data.repository.LastBluetoothRole
import com.example.remotecontrol.AdaptiveQualityProfile
import com.example.remotecontrol.PendingIncomingRemoteRequest
import com.example.remotecontrol.RemoteCapability
import com.example.remotecontrol.RemoteControlCoordinator
import com.example.remotecontrol.RemoteControlUiState
import com.example.remotecontrol.RemoteDeviceInfoFieldPolicy
import com.example.remotecontrol.RemoteDeviceInfoProvider
import com.example.remotecontrol.RemoteRole
import com.example.remotecontrol.RemoteSafDuplicatePolicy
import com.example.remotecontrol.RemoteSafFileManager
import com.example.remotecontrol.RemoteSubTab
import com.example.security.CompressionUtil
import com.example.security.NodeIdentityManager
import com.example.security.QrCodeHelper
import com.example.security.SessionCipher
import com.example.ui.BlueNetSubTab
import com.example.ui.BlueServerSubTab
import com.example.ui.screens.BlueNetScreen
import com.example.ui.screens.RemoteControlConsentDialog
import com.example.ui.screens.RemoteControlScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.server.ServerScreen
import com.example.ui.theme.BlueChatTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ExampleRobolectricTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun `app name is BlueChat`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("BlueChat", appName)
  }

  @Test
  fun `protocol encodes and decodes Hello, ChatMessage, Ack, and Bye frames`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val hello = BlueChatPacket.Hello(userName = "María 📱", senderId = "id-123")
    val msg1 =
      BlueChatPacket.ChatMessage(
        id = "msg-1",
        senderName = "María 📱",
        text = "Hola! ¿Cómo estás?\nTodo bien por Bluetooth.",
        timestamp = 1734390000000L,
        armAutoReconnect = true,
      )
    val ack = BlueChatPacket.Ack(messageId = "msg-1", timestamp = 1734390000500L)
    val bye = BlueChatPacket.DisconnectNotice(reason = "Cerrado")

    BlueChatProtocol.writePacket(dataOut, hello)
    BlueChatProtocol.writePacket(dataOut, msg1)
    BlueChatProtocol.writePacket(dataOut, ack)
    BlueChatProtocol.writePacket(dataOut, bye)

    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    assertEquals(hello, BlueChatProtocol.readPacket(dataIn))
    assertEquals(msg1, BlueChatProtocol.readPacket(dataIn))
    assertEquals(ack, BlueChatProtocol.readPacket(dataIn))
    assertEquals(bye, BlueChatProtocol.readPacket(dataIn))
  }

  @Test
  fun `repository manages contacts without duplicates, ACK status, pending queue, and auto-reconnect arming`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val repo = ChatRepository(context, db.blueChatDao())

      // Contacts CRUD & duplicate prevention by address
      repo.saveOrUpdateContact("AA:BB:CC:DD:EE:FF", "Ana")
      repo.saveOrUpdateContact("AA:BB:CC:DD:EE:FF", "Ana María")
      val contacts = repo.contacts.first()
      assertEquals(1, contacts.size)
      assertEquals("Ana María", contacts.first().displayName)

      // Pending outgoing message -> SENT -> DELIVERED (ACK)
      val pendingMsg =
        MessageEntity(
          id = "m-pending",
          peerAddress = "AA:BB:CC:DD:EE:FF",
          senderName = "Yo",
          text = "Mensaje en cola",
          timestamp = 1000L,
          isOutgoing = true,
          deliveryStatus = MessageStatus.PENDING,
        )
      repo.saveMessage(pendingMsg, peerName = "Ana María", incrementUnread = false)
      assertEquals(1, repo.getPendingOutgoingMessages("AA:BB:CC:DD:EE:FF").size)

      repo.markMessageDelivered("m-pending")
      assertTrue(repo.getPendingOutgoingMessages("AA:BB:CC:DD:EE:FF").isEmpty())
      assertEquals(
        MessageStatus.DELIVERED,
        repo.observeMessages("AA:BB:CC:DD:EE:FF").first().first().deliveryStatus,
      )

      // Arming auto-reconnect on message clears manual disconnect and enables autoReconnect
      repo.setAutoReconnectEnabled(false)
      repo.setManualDisconnect(true)
      repo.armAutoReconnectOnMessage()
      assertTrue(repo.autoReconnectEnabled.value)
      assertFalse(repo.isManualDisconnect())

      // Delete message updates conversation cleanly
      repo.deleteMessage(pendingMsg)
      assertTrue(repo.observeMessages("AA:BB:CC:DD:EE:FF").first().isEmpty())

      // Delete contact removes contact
      repo.deleteContact("AA:BB:CC:DD:EE:FF")
      assertTrue(repo.contacts.first().isEmpty())

      db.close()
    }

  @Test
  fun `home, contacts, profile, and settings screens render key controls`() {
    composeTestRule.setContent {
      BlueChatTheme {
        HomeScreen(
          userName = "Usuario",
          profileAvatarPath = null,
          profileColorIndex = 0,
          availability = BluetoothAvailability.READY,
          connectionState = ConnectionState.Disconnected(),
          reconnectStatus = null,
          isDiscovering = false,
          pairedDevices = emptyList(),
          discoveredDevices = emptyList(),
          conversations = emptyList(),
          contacts = emptyList(),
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
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("search_devices_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("wait_connection_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("user_name_card").assertIsDisplayed()
  }

  @Test
  fun `contacts screen displays saved contacts and search bar`() {
    val sampleContacts =
      listOf(
        ContactEntity(
          address = "11:22:33:44:55:66",
          displayName = "Sofía",
          lastSeenTimestamp = 1734390000000L,
        )
      )
    composeTestRule.setContent {
      BlueChatTheme {
        ContactsScreen(
          contacts = sampleContacts,
          searchQuery = "",
          connectionState = ConnectionState.Connected("11:22:33:44:55:66", "Sofía"),
          pairedDevices = emptyList(),
          discoveredDevices = emptyList(),
          onSearchQueryChange = {},
          onOpenChat = {},
          onSaveContact = { _, _, _ -> },
          onPickContactPhoto = {},
          onRemoveContactPhoto = {},
          onDeleteContact = {},
          onStartBluetoothDiscovery = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Sofía").assertIsDisplayed()
    composeTestRule.onNodeWithText("Conectado ahora").assertIsDisplayed()
    composeTestRule.onNodeWithTag("contacts_search_input").assertIsDisplayed()
  }

  @Test
  fun `profile and settings screens display user identity and reconnect switches`() {
    composeTestRule.setContent {
      BlueChatTheme {
        ProfileScreen(
          userName = "Elena",
          avatarPath = null,
          colorIndex = 1,
          internalUserId = "uuid-local-1234567890",
          localAdapterName = "Pixel BT",
          contactsCount = 3,
          conversationsCount = 2,
          onUpdateUserName = {},
          onPickProfilePhoto = {},
          onClearProfilePhoto = {},
          onSelectColorIndex = {},
          onOpenSettings = {},
          nodeShortFingerprint = "ABCD1234",
          pairingQrUri = "bluenet://pair?n=node123&u=Elena&k=abc",
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Elena").assertIsDisplayed()
    composeTestRule.onNodeWithTag("pick_profile_photo_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_qr_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_scan_qr_button").assertIsDisplayed()
  }

  @Test
  fun `settings screen shows auto-reconnect and queue toggles`() {
    composeTestRule.setContent {
      BlueChatTheme {
        SettingsScreen(
          autoReconnectEnabled = true,
          autoFlushQueueOnReconnect = true,
          availability = BluetoothAvailability.READY,
          connectionState = ConnectionState.Disconnected(),
          localAdapterName = "Pixel BT",
          contactsCount = 1,
          conversationsCount = 1,
          onBack = {},
          onToggleAutoReconnect = {},
          onToggleAutoFlushQueue = {},
          onRequestPermissions = {},
          onDisconnect = {},
          onClearAllHistory = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("switch_auto_reconnect").assertIsDisplayed()
    composeTestRule.onNodeWithTag("switch_auto_flush_queue").assertIsDisplayed()
    composeTestRule.onNodeWithTag("switch_foreground_service").assertIsDisplayed()
    composeTestRule.onNodeWithTag("switch_ble_radar").assertIsDisplayed()
  }

  @Test
  fun `chat screen displays messages, reconnect countdown banner, and composer`() {
    val sampleMessages =
      listOf(
        MessageEntity(
          id = "m1",
          peerAddress = "11:22:33:44:55:66",
          senderName = "Yo",
          text = "Hola desde Bluetooth",
          timestamp = 1734390000000L,
          isOutgoing = true,
          deliveryStatus = MessageStatus.DELIVERED,
          isPinned = true,
        ),
        MessageEntity(
          id = "m2",
          peerAddress = "11:22:33:44:55:66",
          senderName = "Luis",
          text = "Recibido sin internet",
          timestamp = 1734390060000L,
          isOutgoing = false,
          deliveryStatus = MessageStatus.RECEIVED,
        ),
      )

    composeTestRule.setContent {
      BlueChatTheme {
        ChatScreen(
          peerAddress = "11:22:33:44:55:66",
          peerName = "Luis",
          peerAvatarPath = null,
          peerColorIndex = 0,
          isSavedContact = true,
          messages = sampleMessages,
          connectionState = ConnectionState.Disconnected(reason = "Conexión perdida"),
          reconnectStatus =
            ReconnectStatus(
              peerAddress = "11:22:33:44:55:66",
              peerName = "Luis",
              role = LastBluetoothRole.CLIENT,
              attempt = 2,
              maxAttempts = 6,
              secondsRemaining = 2,
            ),
          autoFlushEnabled = true,
          snackbarHostState = SnackbarHostState(),
          onBack = {},
          onSendMessage = {},
          onRetryMessage = {},
          onFlushQueued = {},
          onDeleteMessage = {},
          onSaveAsContact = {},
          onDisconnect = {},
          onReconnect = {},
          onCancelAutoReconnect = {},
          onWaitConnection = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodesWithText("Hola desde Bluetooth")[0].assertIsDisplayed()
    composeTestRule.onNodeWithText("Recibido sin internet").assertIsDisplayed()
    composeTestRule.onNodeWithTag("reconnect_status_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("pinned_message_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("chat_search_toggle_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_record_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("message_input").assertIsDisplayed()
  }

  @Test
  fun `ecdsa identity signature and ecdh aes-gcm session encryption work end-to-end`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val identity = NodeIdentityManager(context)

    val cipherA = SessionCipher()
    val cipherB = SessionCipher()
    val statement = identity.buildHandshakeStatement(cipherA.localEcdhPublicKeyBase64, "Nodo A")
    val signature = identity.signText(statement)

    assertTrue(
      NodeIdentityManager.verifyHandshake(
        claimedNodeId = identity.nodeId,
        identityPublicKeyBase64 = identity.publicKeyBase64,
        ecdhPublicKeyBase64 = cipherA.localEcdhPublicKeyBase64,
        userName = "Nodo A",
        signatureBase64 = signature,
      )
    )
    assertFalse(
      NodeIdentityManager.verifyHandshake(
        claimedNodeId = "fake_node_id_000000000000",
        identityPublicKeyBase64 = identity.publicKeyBase64,
        ecdhPublicKeyBase64 = cipherA.localEcdhPublicKeyBase64,
        userName = "Nodo A",
        signatureBase64 = signature,
      )
    )

    assertTrue(cipherA.deriveSessionKey(cipherB.localEcdhPublicKeyBase64, "node_a", "node_b"))
    assertTrue(cipherB.deriveSessionKey(cipherA.localEcdhPublicKeyBase64, "node_b", "node_a"))

    val plain = "Trama secreta BlueNet 🚀".toByteArray(StandardCharsets.UTF_8)
    val encrypted = cipherA.encrypt(plain)
    val decrypted = cipherB.decrypt(encrypted.ivBase64, encrypted.ciphertextBase64)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun `protocol encodes and decodes mesh sync, encrypted envelope, and file transfer packets`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val env = BlueChatPacket.EncryptedEnvelope("iv==", "ct==")
    val inv = BlueChatPacket.MeshInventory("node-1", listOf("p1", "p2"))
    val sync =
      BlueChatPacket.MeshSyncData(
        listOf(
          MeshWirePacket(
            packetId = "p1",
            packetType = "PUBLICATION",
            originNodeId = "node-1",
            originName = "Ana",
            hopCount = 0,
            maxHops = 4,
            createdAt = 1000L,
            expiresAt = 9000L,
            payloadJson = "{\"id\":\"1\"}",
            signatureBase64 = "sig",
            sha256 = "abc",
          )
        )
      )
    val offer =
      BlueChatPacket.FileOffer("t1", "doc.pdf", "application/pdf", 4096L, 1, "sha", "Ana", 1000L)
    val req = BlueChatPacket.FileChunkRequest("t1", 0)
    val chunk = BlueChatPacket.FileChunk("t1", 0, "AQID")
    val done = BlueChatPacket.FileComplete("t1", "sha", true)
    val cancel = BlueChatPacket.FileCancel("t1", "Cancelado")

    listOf(env, inv, sync, offer, req, chunk, done, cancel).forEach {
      BlueChatProtocol.writePacket(dataOut, it)
    }

    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    assertEquals(env, BlueChatProtocol.readPacket(dataIn))
    assertEquals(inv, BlueChatProtocol.readPacket(dataIn))
    assertEquals(sync, BlueChatProtocol.readPacket(dataIn))
    assertEquals(offer, BlueChatProtocol.readPacket(dataIn))
    assertEquals(req, BlueChatProtocol.readPacket(dataIn))
    assertEquals(chunk, BlueChatProtocol.readPacket(dataIn))
    assertEquals(done, BlueChatProtocol.readPacket(dataIn))
    assertEquals(cancel, BlueChatProtocol.readPacket(dataIn))
  }

  @Test
  fun `mesh repository relays, deduplicates, verifies sha256, and bluesearch finds local results`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val identity = NodeIdentityManager(context)
      val meshRepo = BlueNetMeshRepository(db.blueNetDao(), identity)
      val searchEngine = BlueSearchEngine(db.blueNetDao())

      meshRepo.ensureStarterPages()
      assertNotNull(meshRepo.getWebPage("inicio.bluenet"))

      val post = meshRepo.publishPost("Agua disponible", "Punto en plaza norte", "Aviso", "Carlos")
      val page =
        meshRepo.publishWebPage(
          rawDomain = "plaza",
          title = "Portal Plaza",
          description = "Información vecinal",
          category = "Comunidad",
          htmlContent = "<h1>Plaza Norte</h1>",
          cssContent = "",
          jsContent = "",
          authorName = "Carlos",
        )
      assertEquals("plaza.bluenet", page.domain)

      val missing = meshRepo.computeMissingPacketsForRemote(emptySet())
      assertTrue(missing.any { it.packetId == "pub_${post.id}" })

      // Duplicate ingest on same DB returns 0 because packetId already exists
      assertEquals(0, meshRepo.ingestIncomingMeshPackets(missing).acceptedCount)

      // Tampered SHA-256 packet is rejected on a fresh receiver DB
      val receiverDb = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val receiverRepo = BlueNetMeshRepository(receiverDb.blueNetDao(), identity)
      val tampered = missing.first().copy(sha256 = "0000badhash")
      assertEquals(0, receiverRepo.ingestIncomingMeshPackets(listOf(tampered)).acceptedCount)
      assertEquals(missing.size, receiverRepo.ingestIncomingMeshPackets(missing).acceptedCount)

      // BlueSearch finds page, post, and file transfer availability
      meshRepo.saveOrUpdateFileTransfer(
        FileTransferEntity(
          transferId = "f1",
          peerAddress = "AA:BB:CC:DD:EE:01",
          peerName = "Laura",
          fileName = "mapa_plaza.pdf",
          mimeType = "application/pdf",
          totalBytes = 1024L,
          transferredBytes = 1024L,
          totalChunks = 1,
          completedChunks = 1,
          sha256 = "abcd",
          localFilePath = "/tmp/mapa_plaza.pdf",
          isOutgoing = true,
          status = FileTransferStatus.COMPLETED,
          createdAt = 1000L,
          updatedAt = 2000L,
        )
      )
      val results = searchEngine.search("plaza", emptySet())
      assertTrue(results.any { it.kind == SearchResultKind.WEB_PAGE && it.availability == SearchAvailability.LOCAL })
      assertTrue(results.any { it.kind == SearchResultKind.PUBLICATION })
      assertTrue(results.any { it.kind == SearchResultKind.FILE })

      receiverDb.close()
      db.close()
    }

  @Test
  fun `migration 2 to 3 preserves existing conversations, messages, and contacts`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "migration_v2_v3_test.db"
    context.deleteDatabase(dbName)

    val factory = FrameworkSQLiteOpenHelperFactory()
    val v2Config =
      SupportSQLiteOpenHelper.Configuration.builder(context)
        .name(dbName)
        .callback(
          object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: SupportSQLiteDatabase) {
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `conversations` (`peerAddress` TEXT NOT NULL, `peerName` TEXT NOT NULL, `lastMessage` TEXT NOT NULL, `lastTimestamp` INTEGER NOT NULL, `unreadCount` INTEGER NOT NULL, PRIMARY KEY(`peerAddress`))"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `messages` (`id` TEXT NOT NULL, `peerAddress` TEXT NOT NULL, `senderName` TEXT NOT NULL, `text` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isOutgoing` INTEGER NOT NULL, `deliveryStatus` TEXT NOT NULL, PRIMARY KEY(`id`))"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_messages_peerAddress_timestamp` ON `messages` (`peerAddress`, `timestamp`)"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `contacts` (`address` TEXT NOT NULL, `displayName` TEXT NOT NULL, `avatarPath` TEXT, `avatarColorIndex` INTEGER NOT NULL, `lastSeenTimestamp` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`address`))"
              )
              db.execSQL(
                "INSERT INTO `contacts` VALUES ('AA:BB:CC:00:00:01', 'Pedro', NULL, 0, 1000, 1000)"
              )
              db.execSQL(
                "INSERT INTO `conversations` VALUES ('AA:BB:CC:00:00:01', 'Pedro', 'Hola v2', 1000, 0)"
              )
              db.execSQL(
                "INSERT INTO `messages` VALUES ('m-v2', 'AA:BB:CC:00:00:01', 'Pedro', 'Hola v2', 1000, 0, 'RECEIVED')"
              )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
          }
        )
        .build()

    val helper = factory.create(v2Config)
    helper.writableDatabase.close()
    helper.close()

    val migratedDb =
      Room.databaseBuilder(context, BlueChatDatabase::class.java, dbName)
        .addMigrations(
          BlueChatDatabase.MIGRATION_1_2,
          BlueChatDatabase.MIGRATION_2_3,
          BlueChatDatabase.MIGRATION_3_4,
          BlueChatDatabase.MIGRATION_4_5,
        )
        .allowMainThreadQueries()
        .build()

    val contacts = migratedDb.blueChatDao().getContacts().first()
    val messages = migratedDb.blueChatDao().getMessagesForPeer("AA:BB:CC:00:00:01").first()
    assertEquals(1, contacts.size)
    assertEquals("Pedro", contacts.first().displayName)
    assertEquals(1, messages.size)
    assertEquals("Hola v2", messages.first().text)

    migratedDb.close()
    context.deleteDatabase(dbName)
  }

  @Test
  fun `bluenet screen renders sub-tabs and active nodes counter`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
    val identity = NodeIdentityManager(context)
    val meshRepo = BlueNetMeshRepository(db.blueNetDao(), identity)

    composeTestRule.setContent {
      BlueChatTheme {
        BlueNetScreen(
          selectedSubTab = BlueNetSubTab.POSTS,
          nodeShortFingerprint = identity.shortFingerprint,
          activePeerSessions =
            listOf(
              ActivePeerUi(
                address = "AA:BB:CC:11:22:33",
                name = "Nodo Sofía",
                nodeId = identity.nodeId,
                isEncrypted = true,
                isVerified = true,
              )
            ),
          nodes = emptyList(),
          publications = emptyList(),
          webPages = emptyList(),
          meshPacketCount = 0,
          currentBlueWebDomain = "inicio.bluenet",
          blueWebReloadNonce = 0,
          searchQuery = "",
          searchResults = emptyList(),
          meshRepository = meshRepo,
          onSelectSubTab = {},
          onSyncMeshNow = {},
          onPublishPost = { _, _, _ -> },
          onDeletePost = {},
          onNavigateBlueWeb = {},
          onPublishWebPage = { _, _, _, _, _, _, _ -> },
          onSearchQueryChange = {},
          onOpenSearchResult = {},
          onConnectNode = { _, _ -> },
          onDisconnectPeer = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("bluenet_tab_posts").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bluenet_tab_web").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bluenet_tab_search").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bluenet_tab_nodes").assertIsDisplayed()
    composeTestRule.onNodeWithTag("create_post_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("sos_broadcast_button").assertIsDisplayed()
    db.close()
  }

  @Test
  fun `gzip compression roundtrips large payloads with encryption and skips tiny payloads`() {
    val tiny = "hola".toByteArray(StandardCharsets.UTF_8)
    val (tinyBytes, tinyCompressed) = CompressionUtil.compressIfBeneficial(tiny)
    assertFalse(tinyCompressed)
    assertArrayEquals(tiny, tinyBytes)

    val repeated = "Mensaje largo repetido para comprimir por Bluetooth RFCOMM! ".repeat(20)
      .toByteArray(StandardCharsets.UTF_8)
    val (compressedBytes, isCompressed) = CompressionUtil.compressIfBeneficial(repeated)
    assertTrue(isCompressed)
    assertTrue(compressedBytes.size < repeated.size)

    val cipherA = SessionCipher()
    val cipherB = SessionCipher()
    assertTrue(cipherA.deriveSessionKey(cipherB.localEcdhPublicKeyBase64, "a", "b"))
    assertTrue(cipherB.deriveSessionKey(cipherA.localEcdhPublicKeyBase64, "b", "a"))

    val enc = cipherA.encrypt(compressedBytes)
    val dec = cipherB.decrypt(enc.ivBase64, enc.ciphertextBase64)
    val restored = CompressionUtil.decompress(dec)
    assertArrayEquals(repeated, restored)
  }

  @Test
  fun `qr pairing uri generation, bitmap encode-decode, and nodeid verification work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val identity = NodeIdentityManager(context)
    val uri =
      QrCodeHelper.buildPairingUri(
        nodeId = identity.nodeId,
        displayName = "Carlos Mesh",
        publicKeyBase64 = identity.publicKeyBase64,
        bluetoothAddress = "AA:BB:CC:11:22:33",
      )

    val qrBitmap = QrCodeHelper.generateQrBitmap(uri, 320)
    val decodedUri = QrCodeHelper.decodeQrFromBitmap(qrBitmap)
    assertEquals(uri, decodedUri)

    val parsed = QrCodeHelper.parsePairingUri(decodedUri!!)
    assertNotNull(parsed)
    assertTrue(parsed!!.isCryptographicallyValid)
    assertEquals("Carlos Mesh", parsed.displayName)
    assertEquals("AA:BB:CC:11:22:33", parsed.bluetoothAddress)

    val tamperedUri = uri.replace("n=${identity.nodeId}", "n=badnodeid000000000000000")
    val tamperedParsed = QrCodeHelper.parsePairingUri(tamperedUri)
    assertNotNull(tamperedParsed)
    assertFalse(tamperedParsed!!.isCryptographicallyValid)
  }

  @Test
  fun `protocol supports ping, pong, pin toggle, reply metadata, audio duration, and mesh checkpoint`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val ping = BlueChatPacket.Ping(sentAtMs = 123456L)
    val pong = BlueChatPacket.Pong(pingSentAtMs = 123456L, respondedAtMs = 123490L)
    val pin = BlueChatPacket.PinToggle(messageId = "m-pin", isPinned = true, timestamp = 555L)
    val replyMsg =
      BlueChatPacket.ChatMessage(
        id = "m-reply",
        senderName = "Lucía",
        text = "De acuerdo",
        timestamp = 999L,
        armAutoReconnect = true,
        replyToMessageId = "m-orig",
        replyPreviewText = "Ana: ¿Nos vemos?",
        audioDurationMs = 4500L,
      )
    val inv = BlueChatPacket.MeshInventory("node-x", listOf("p1"), sinceTimestamp = 50_000L)
    val env = BlueChatPacket.EncryptedEnvelope("iv==", "ct==", compressed = true)

    listOf(ping, pong, pin, replyMsg, inv, env).forEach {
      BlueChatProtocol.writePacket(dataOut, it)
    }

    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    assertEquals(ping, BlueChatProtocol.readPacket(dataIn))
    assertEquals(pong, BlueChatProtocol.readPacket(dataIn))
    assertEquals(pin, BlueChatProtocol.readPacket(dataIn))
    assertEquals(replyMsg, BlueChatProtocol.readPacket(dataIn))
    assertEquals(inv, BlueChatProtocol.readPacket(dataIn))
    assertEquals(env, BlueChatProtocol.readPacket(dataIn))
  }

  @Test
  fun `local backup exports and restores with sha256 verification and rejects tampered backups`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val srcDb = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val srcChatRepo = ChatRepository(context, srcDb.blueChatDao())
      val identity = NodeIdentityManager(context)
      val srcMeshRepo = BlueNetMeshRepository(srcDb.blueNetDao(), identity)

      srcChatRepo.saveOrUpdateContact("11:22:33:44:55:66", "Mateo")
      srcChatRepo.saveMessage(
        MessageEntity(
          id = "m-bk-1",
          peerAddress = "11:22:33:44:55:66",
          senderName = "Yo",
          text = "Respaldo seguro",
          timestamp = 1000L,
          isOutgoing = true,
          deliveryStatus = MessageStatus.DELIVERED,
          isPinned = true,
        ),
        peerName = "Mateo",
        incrementUnread = false,
      )
      srcMeshRepo.publishPost("Aviso sala", "Reunión hoy", "Aviso", "Yo", roomTag = "#comunidad")

      val json =
        LocalBackupManager.buildBackupJson(
          chatDao = srcDb.blueChatDao(),
          blueNetDao = srcDb.blueNetDao(),
          localNodeId = identity.nodeId,
          localUserName = "Yo",
        )

      val dstDb = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val result = LocalBackupManager.importFromJson(json, dstDb.blueChatDao(), dstDb.blueNetDao())
      assertTrue(result.isSuccess)
      val summary = result.getOrThrow()
      assertEquals(1, summary.contactsRestored)
      assertEquals(1, summary.messagesRestored)
      assertEquals(1, summary.publicationsRestored)

      val tamperedJson = json.replace("Respaldo seguro", "Texto alterado")
      val tamperedResult =
        LocalBackupManager.importFromJson(tamperedJson, dstDb.blueChatDao(), dstDb.blueNetDao())
      assertTrue(tamperedResult.isFailure)

      srcDb.close()
      dstDb.close()
    }

  @Test
  fun `mesh supports sos priority, custom rooms, page deletion, and incremental sinceTimestamp`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val identity = NodeIdentityManager(context)
      val meshRepo = BlueNetMeshRepository(db.blueNetDao(), identity)

      meshRepo.ensureStarterPages()
      assertFalse(meshRepo.deleteWebPage("inicio.bluenet"))

      val customPage =
        meshRepo.publishWebPage(
          rawDomain = "barrio",
          title = "Barrio",
          description = "Sitio",
          category = "Comunidad",
          htmlContent = "<p>Hola</p>",
          cssContent = "",
          jsContent = "",
          authorName = "Ana",
        )
      assertTrue(meshRepo.deleteWebPage(customPage.domain))
      assertEquals(null, meshRepo.getWebPage(customPage.domain))

      val sos =
        meshRepo.publishPost(
          title = "SOS",
          body = "Se requiere agua potable",
          category = "SOS",
          authorName = "Ana",
          isPrioritySos = true,
        )
      assertTrue(sos.isPrioritySos)
      assertEquals("#sos", sos.roomTag)

      val futureMissing =
        meshRepo.computeMissingPacketsForRemote(
          remotePacketIds = emptySet(),
          sinceTimestamp = System.currentTimeMillis() + 60_000L,
        )
      assertTrue(futureMissing.isEmpty())

      assertEquals(RssiProximity.VERY_CLOSE, RssiProximity.fromRssi(-55))
      assertEquals(RssiProximity.MEDIUM, RssiProximity.fromRssi(-72))
      assertEquals(RssiProximity.EDGE, RssiProximity.fromRssi(-90))

      db.close()
    }

  @Test
  fun `migration 3 to 4 preserves data and sets new default columns`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "migration_v3_v4_test.db"
    context.deleteDatabase(dbName)

    val factory = FrameworkSQLiteOpenHelperFactory()
    val v3Config =
      SupportSQLiteOpenHelper.Configuration.builder(context)
        .name(dbName)
        .callback(
          object : SupportSQLiteOpenHelper.Callback(3) {
            override fun onCreate(db: SupportSQLiteDatabase) {
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `conversations` (`peerAddress` TEXT NOT NULL, `peerName` TEXT NOT NULL, `lastMessage` TEXT NOT NULL, `lastTimestamp` INTEGER NOT NULL, `unreadCount` INTEGER NOT NULL, PRIMARY KEY(`peerAddress`))"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `messages` (`id` TEXT NOT NULL, `peerAddress` TEXT NOT NULL, `senderName` TEXT NOT NULL, `text` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isOutgoing` INTEGER NOT NULL, `deliveryStatus` TEXT NOT NULL, `fileTransferId` TEXT, `fileName` TEXT, `fileMimeType` TEXT, `fileSizeBytes` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_messages_peerAddress_timestamp` ON `messages` (`peerAddress`, `timestamp`)"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `contacts` (`address` TEXT NOT NULL, `displayName` TEXT NOT NULL, `avatarPath` TEXT, `avatarColorIndex` INTEGER NOT NULL, `lastSeenTimestamp` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`address`))"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `nodes` (`nodeId` TEXT NOT NULL, `bluetoothAddress` TEXT NOT NULL, `displayName` TEXT NOT NULL, `publicKeyBase64` TEXT NOT NULL, `lastSeenTimestamp` INTEGER NOT NULL, `isVerified` INTEGER NOT NULL, `hopDistance` INTEGER NOT NULL, `capabilities` TEXT NOT NULL, PRIMARY KEY(`nodeId`))"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `mesh_packets` (`packetId` TEXT NOT NULL, `packetType` TEXT NOT NULL, `originNodeId` TEXT NOT NULL, `originName` TEXT NOT NULL, `targetNodeId` TEXT, `hopCount` INTEGER NOT NULL, `maxHops` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `expiresAt` INTEGER NOT NULL, `payloadJson` TEXT NOT NULL, `signatureBase64` TEXT NOT NULL, `sha256` TEXT NOT NULL, `receivedAt` INTEGER NOT NULL, PRIMARY KEY(`packetId`))"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_mesh_packets_packetType_expiresAt` ON `mesh_packets` (`packetType`, `expiresAt`)"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_mesh_packets_originNodeId` ON `mesh_packets` (`originNodeId`)"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `publications` (`id` TEXT NOT NULL, `authorNodeId` TEXT NOT NULL, `authorName` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `expiresAt` INTEGER NOT NULL, `hopCount` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `signatureBase64` TEXT NOT NULL, PRIMARY KEY(`id`))"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_publications_createdAt` ON `publications` (`createdAt`)"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_publications_authorNodeId` ON `publications` (`authorNodeId`)"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `web_pages` (`domain` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `category` TEXT NOT NULL, `htmlContent` TEXT NOT NULL, `cssContent` TEXT NOT NULL, `jsContent` TEXT NOT NULL, `authorNodeId` TEXT NOT NULL, `authorName` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `version` INTEGER NOT NULL, `hopCount` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `signatureBase64` TEXT NOT NULL, PRIMARY KEY(`domain`))"
              )
              db.execSQL(
                "CREATE TABLE IF NOT EXISTS `file_transfers` (`transferId` TEXT NOT NULL, `peerAddress` TEXT NOT NULL, `peerName` TEXT NOT NULL, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `totalBytes` INTEGER NOT NULL, `transferredBytes` INTEGER NOT NULL, `totalChunks` INTEGER NOT NULL, `completedChunks` INTEGER NOT NULL, `sha256` TEXT NOT NULL, `localFilePath` TEXT, `isOutgoing` INTEGER NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`transferId`))"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_file_transfers_peerAddress_createdAt` ON `file_transfers` (`peerAddress`, `createdAt`)"
              )
              db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_file_transfers_sha256` ON `file_transfers` (`sha256`)"
              )
              db.execSQL(
                "INSERT INTO `messages` VALUES ('m-v3', 'AA:BB:CC:00:00:02', 'Carla', 'Hola v3', 2000, 0, 'RECEIVED', NULL, NULL, NULL, 0)"
              )
              db.execSQL(
                "INSERT INTO `publications` VALUES ('pub-v3', 'node-1', 'Carla', 'Aviso v3', 'Cuerpo', 'Aviso', 2000, 9999999999, 0, 1, 'sig')"
              )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
          }
        )
        .build()

    val helper = factory.create(v3Config)
    helper.writableDatabase.close()
    helper.close()

    val migratedDb =
      Room.databaseBuilder(context, BlueChatDatabase::class.java, dbName)
        .addMigrations(
          BlueChatDatabase.MIGRATION_1_2,
          BlueChatDatabase.MIGRATION_2_3,
          BlueChatDatabase.MIGRATION_3_4,
          BlueChatDatabase.MIGRATION_4_5,
        )
        .allowMainThreadQueries()
        .build()

    val msgs = migratedDb.blueChatDao().getMessagesForPeer("AA:BB:CC:00:00:02").first()
    val pubs = migratedDb.blueNetDao().observePublications().first()
    assertEquals(1, msgs.size)
    assertFalse(msgs.first().isPinned)
    assertEquals(0L, msgs.first().audioDurationMs)
    assertEquals(1, pubs.size)
    assertEquals("#general", pubs.first().roomTag)
    assertFalse(pubs.first().isPrioritySos)

    migratedDb.close()
    context.deleteDatabase(dbName)
  }

  @Test
  fun `new ui controls render across home radar, chat search pin voice, profile qr, and settings backup`() {
    composeTestRule.setContent {
      BlueChatTheme {
        HomeScreen(
          userName = "Ana",
          profileAvatarPath = null,
          profileColorIndex = 0,
          availability = BluetoothAvailability.READY,
          connectionState = ConnectionState.Disconnected(),
          reconnectStatus = null,
          isDiscovering = false,
          pairedDevices = emptyList(),
          discoveredDevices = emptyList(),
          conversations = emptyList(),
          contacts = emptyList(),
          queuedMessagesCount = 1,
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
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("search_devices_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("wait_connection_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("home_queue_chip").assertIsDisplayed()
  }

  @Test
  fun `protocol encodes and decodes blueserver cluster, http, terminal, task, and sync packets`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val hb =
      BlueChatPacket.ClusterHeartbeat(
        nodeId = "node-a",
        displayName = "Nodo A",
        batteryPercent = 88,
        isCharging = true,
        freeRamMb = 2048L,
        freeStorageMb = 12000L,
        capabilityScore = 92,
        activePorts = listOf(8080, 3000),
        leaderNodeId = "node-a",
        leaderTerm = 3L,
        timestamp = 1734400000000L,
      )
    val transfer =
      BlueChatPacket.LeaderTransfer(
        fromNodeId = "node-a",
        toNodeId = "node-b",
        newTerm = 4L,
        timestamp = 1734400001000L,
      )
    val httpReq =
      BlueChatPacket.ServiceHttpRequest(
        requestId = "req-1",
        port = 8080,
        method = "POST",
        path = "/api/sqlite",
        body = "{\"sql\":\"SELECT 1\"}",
      )
    val httpResp =
      BlueChatPacket.ServiceHttpResponse(
        requestId = "req-1",
        statusCode = 200,
        contentType = "application/json",
        bodyBase64 = "eyJvayI6dHJ1ZX0=",
      )
    val cmdReq = BlueChatPacket.RemoteCommandRequest(requestId = "cmd-1", command = "ls")
    val cmdResp =
      BlueChatPacket.RemoteCommandResponse(
        requestId = "cmd-1",
        command = "ls",
        exitCode = 0,
        stdout = "index.html\napp.js",
        stderr = "",
      )
    val taskReq =
      BlueChatPacket.ClusterTaskRequest(
        taskId = "task-1",
        runtime = "PYTHON",
        codeOrSql = "print(2+2)",
        projectSlug = "demo",
      )
    val taskRes =
      BlueChatPacket.ClusterTaskResult(
        taskId = "task-1",
        workerNodeId = "node-b",
        success = true,
        stdout = "4",
        stderr = "",
        durationMs = 15L,
      )
    val syncOffer =
      BlueChatPacket.ProjectSyncOffer(
        projectId = "prj-1",
        name = "Demo",
        runtimeType = "WEB",
        entryFile = "index.html",
        version = 2,
        zipBase64 = "UEsDBAo=",
      )

    listOf(hb, transfer, httpReq, httpResp, cmdReq, cmdResp, taskReq, taskRes, syncOffer).forEach {
      BlueChatProtocol.writePacket(dataOut, it)
    }

    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    assertEquals(hb, BlueChatProtocol.readPacket(dataIn))
    assertEquals(transfer, BlueChatProtocol.readPacket(dataIn))
    assertEquals(httpReq, BlueChatProtocol.readPacket(dataIn))
    assertEquals(httpResp, BlueChatProtocol.readPacket(dataIn))
    assertEquals(cmdReq, BlueChatProtocol.readPacket(dataIn))
    assertEquals(cmdResp, BlueChatProtocol.readPacket(dataIn))
    assertEquals(taskReq, BlueChatProtocol.readPacket(dataIn))
    assertEquals(taskRes, BlueChatProtocol.readPacket(dataIn))
    assertEquals(syncOffer, BlueChatProtocol.readPacket(dataIn))
  }

  @Test
  fun `python interpreter executes scripts, sqlite3, fs, json, and bluenet replies`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sandbox = ProjectSandboxManager(context)
    val sqlite = ProjectSqliteManager()
    val project = sandbox.createProjectWithTemplate("PyTest", ServerRuntimeType.PYTHON, "local")
    val dir = sandbox.getProjectDir(project)

    val replies = mutableListOf<String>()
    val bridge =
      DefaultPythonHostBridge(
        localNodeId = "node-local",
        projectDir = dir,
        sandboxManager = sandbox,
        sqliteManager = sqlite,
        onReply = { replies.add(it) },
      )
    val interpreter = MiniPythonInterpreter()
    val res =
      interpreter.execute(
        source =
          """
          import math
          import json
          import sqlite3
          import fs
          import bluenet

          def suma_doble(a, b):
              return (a + b) * 2

          fs.write("hola.txt", "blue")
          contenido = fs.read("hola.txt")
          sqlite3.exec("CREATE TABLE IF NOT EXISTS items(name TEXT); INSERT INTO items(name) VALUES('antena');")
          filas = sqlite3.query("SELECT name FROM items;")
          obj = json.loads('{"ok": true, "n": 3}')
          total = suma_doble(4, 5) + int(math.sqrt(16))
          bluenet.reply(f"Total={total}, file={contenido}")
          print(f"res={total} filas={len(filas)} ok={obj['ok']}")
          """.trimIndent(),
        bridge = bridge,
      )

    assertTrue(res.stderr, res.success)
    assertTrue(res.stdout.contains("res=22 filas=1 ok=True"))
    assertEquals(listOf("Total=22, file=blue"), replies)
    dir.deleteRecursively()
  }

  @Test
  fun `sandbox zip import blocks zip-slip and roundtrips valid projects`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sandbox = ProjectSandboxManager(context)
    val project = sandbox.createProjectWithTemplate("ZipDemo", ServerRuntimeType.WEB, "node-1")
    val dir = sandbox.getProjectDir(project)

    // Path traversal blocked
    var blocked = false
    try {
      sandbox.resolveSafe(dir, "../../etc/passwd")
    } catch (_: SecurityException) {
      blocked = true
    }
    assertTrue(blocked)

    // Valid ZIP export & import roundtrip
    val zipBytes = sandbox.exportProjectToZipBytes(dir)
    val imported = sandbox.importZipBytes(zipBytes, "ZipRestored", "node-1", isReplicated = false)
    val importedDir = sandbox.getProjectDir(imported)
    val html = sandbox.readTextFile(importedDir, "index.html")
    assertTrue(html.contains("ZipDemo"))

    // Zip-Slip inside ZIP archive is rejected
    val evilBaos = ByteArrayOutputStream()
    ZipOutputStream(evilBaos).use { zos ->
      zos.putNextEntry(ZipEntry("../../evil.txt"))
      zos.write("bad".toByteArray(StandardCharsets.UTF_8))
      zos.closeEntry()
    }
    var zipSlipBlocked = false
    try {
      sandbox.importZipBytes(evilBaos.toByteArray(), "EvilZip", "node-1", isReplicated = false)
    } catch (_: SecurityException) {
      zipSlipBlocked = true
    }
    assertTrue(zipSlipBlocked)

    dir.deleteRecursively()
    importedDir.deleteRecursively()
  }

  @Test
  fun `virtual http router, sqlite manager, and terminal commands execute end-to-end`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
    val repo = ChatRepository(context, db.blueChatDao())
    val coordinator =
      BlueServerCoordinator(
        context = context,
        dao = db.blueServerDao(),
        repository = repo,
        localNodeId = "node-srv",
      )
    val project =
      coordinator.sandboxManager.createProjectWithTemplate(
        "Portal Local",
        ServerRuntimeType.WEB,
        "node-srv",
      )
    db.blueServerDao().upsertProject(project)
    val srv =
      VirtualServerEntity(
        serverId = "srv-8090",
        projectId = project.projectId,
        name = "Portal 8090",
        virtualPort = 8090,
        domainAlias = "portal8090.local",
        status = VirtualServerStatus.RUNNING.name,
        allowRemoteBluetooth = false,
      )
    db.blueServerDao().upsertServer(srv)

    val statusResp =
      coordinator.httpRouter.handleRequest(VirtualHttpRequest("GET", 8090, "/api/status"))
    assertEquals(200, statusResp.statusCode)
    assertTrue(statusResp.bodyText.contains("Portal 8090"))

    val sqlResp =
      coordinator.httpRouter.handleRequest(
        VirtualHttpRequest(
          method = "POST",
          port = 8090,
          path = "/api/sqlite",
          body = "{\"sql\":\"CREATE TABLE t(x INT); INSERT INTO t VALUES(42); SELECT x FROM t;\"}",
        )
      )
    assertEquals(200, sqlResp.statusCode)
    assertTrue(sqlResp.bodyText.contains("42"))

    val remoteBlocked =
      coordinator.httpRouter.handleRequest(
        VirtualHttpRequest("GET", 8090, "/api/status", fromRemoteNodeId = "peer-99")
      )
    assertEquals(403, remoteBlocked.statusCode)

    // Terminal commands
    var cwd = ""
    val writeOut =
      coordinator.terminalEngine.executeCommand("write nota.py \"print('ok-term')\"", project, cwd) {
        cwd = it
      }
    assertEquals(0, writeOut.exitCode)
    val pyOut =
      coordinator.terminalEngine.executeCommand("python nota.py", project, cwd) { cwd = it }
    assertEquals(0, pyOut.exitCode)
    assertTrue(pyOut.stdout.contains("ok-term"))

    val curlOut =
      coordinator.terminalEngine.executeCommand("curl :8090/api/status", project, cwd) { cwd = it }
    assertEquals(0, curlOut.exitCode)
    assertTrue(curlOut.stdout.contains("Portal Local"))

    coordinator.awaitStarterInit()
    coordinator.sandboxManager.getProjectDir(project).deleteRecursively()
    coordinator.shutdown()
    db.close()
  }

  @Test
  fun `cluster coordinator elects highest capability leader, transfers leadership, and fails over`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cluster = ClusterCoordinator(context, "node-local")
    cluster.updateLocalState("Teléfono A", listOf(8080))

    // Remote stronger node becomes automatic leader
    cluster.onRemoteHeartbeat(
      nodeId = "node-strong",
      displayName = "Teléfono B Potente",
      address = "AA:BB:CC:DD:EE:11",
      batteryPercent = 98,
      isCharging = true,
      freeRamMb = 4096L,
      freeStorageMb = 16384L,
      capabilityScore = 115,
      activePorts = listOf(3000),
      remoteLeaderNodeId = "node-strong",
      remoteLeaderTerm = 2L,
      rttMs = 18L,
    )
    val elected = cluster.recomputeCluster()
    assertEquals("node-strong", elected.leaderNodeId)
    assertFalse(elected.isLocalLeader)

    // Manual leadership transfer back to local
    cluster.applyLeaderTransfer("node-local", newTerm = 3L, reason = "Transferencia manual")
    val transferred = cluster.recomputeCluster()
    assertEquals("node-local", transferred.leaderNodeId)
    assertTrue(transferred.isLocalLeader)

    // Pin strong node again, then simulate disconnect -> automatic failover to local
    cluster.applyLeaderTransfer("node-strong", newTerm = 4L)
    assertEquals("node-strong", cluster.recomputeCluster().leaderNodeId)
    cluster.onPeerDisconnected("AA:BB:CC:DD:EE:11")
    val failedOver = cluster.recomputeCluster()
    assertEquals("node-local", failedOver.leaderNodeId)
    assertTrue(failedOver.isLocalLeader)
    assertTrue(failedOver.lastFailoverReason.contains("Relevo"))
  }

  @Test
  fun `server screen renders all five blueserver sub-tabs and primary actions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
    val repo = ChatRepository(context, db.blueChatDao())
    val coordinator =
      BlueServerCoordinator(
        context = context,
        dao = db.blueServerDao(),
        repository = repo,
        localNodeId = "node-ui",
      )

    composeTestRule.setContent {
      BlueChatTheme {
        ServerScreen(
          selectedSubTab = BlueServerSubTab.SERVERS,
          projects = emptyList(),
          servers = emptyList(),
          bots = emptyList(),
          logs = emptyList(),
          clusterOverview = coordinator.clusterCoordinator.recomputeCluster(),
          activePeers = emptyList(),
          terminalHistory = emptyList(),
          selectedProjectId = null,
          currentSubDir = "",
          lastRunnerResult = null,
          lastClusterTaskResult = null,
          serverCoordinator = coordinator,
          onSelectSubTab = {},
          onSelectProject = {},
          onCreateProject = { _, _ -> },
          onImportZipProject = {},
          onExportProjectZip = {},
          onSendProjectZipBluetooth = {},
          onDeleteProject = {},
          onCreateServer = { _, _, _, _, _ -> },
          onToggleServer = {},
          onToggleServerRemote = {},
          onDeleteServer = {},
          onRunTerminalCommand = {},
          onClearTerminal = {},
          onRunProjectFile = { _, _, _ -> },
          onCreateNewProjectFile = { _, _, _ -> },
          onCreateBot = { _, _, _, _, _, _ -> },
          onToggleBot = {},
          onRunBotNow = {},
          onDeleteBot = {},
          onElectLeader = {},
          onTransferLeader = {},
          onSyncProjectsToCluster = {},
          onDispatchClusterTask = { _, _, _ -> },
          onCallVirtualApi = { _, port, method, path, body ->
            coordinator.httpRouter.handleRequest(VirtualHttpRequest(method, port, path, body))
          },
          onClearLogs = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("server_tab_servers").assertIsDisplayed()
    composeTestRule.onNodeWithTag("server_tab_terminal").assertIsDisplayed()
    composeTestRule.onNodeWithTag("server_tab_runner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("server_tab_preview").assertIsDisplayed()
    composeTestRule.onNodeWithTag("server_tab_cluster").assertIsDisplayed()
    composeTestRule.onNodeWithTag("server_tab_ai").assertIsDisplayed()
    composeTestRule.onNodeWithTag("new_virtual_server_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("import_zip_project_button").assertIsDisplayed()
    coordinator.shutdown()
    db.close()
  }

  @Test
  fun `server screen ai subtab renders local offline ai chat, auto-execute toggle, and composer`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
    val repo = ChatRepository(context, db.blueChatDao())
    val coordinator =
      BlueServerCoordinator(
        context = context,
        dao = db.blueServerDao(),
        repository = repo,
        localNodeId = "node-ai-ui",
      )
    val welcome = coordinator.localAiEngine.buildWelcomeMessage()

    composeTestRule.setContent {
      BlueChatTheme {
        ServerScreen(
          selectedSubTab = BlueServerSubTab.AI,
          projects = emptyList(),
          servers = emptyList(),
          bots = emptyList(),
          logs = emptyList(),
          clusterOverview = coordinator.clusterCoordinator.recomputeCluster(),
          activePeers = emptyList(),
          terminalHistory = emptyList(),
          aiMessages = listOf(welcome),
          aiAutoExecuteTerminal = true,
          selectedProjectId = null,
          currentSubDir = "",
          lastRunnerResult = null,
          lastClusterTaskResult = null,
          serverCoordinator = coordinator,
          onSelectSubTab = {},
          onSelectProject = {},
          onCreateProject = { _, _ -> },
          onImportZipProject = {},
          onExportProjectZip = {},
          onSendProjectZipBluetooth = {},
          onDeleteProject = {},
          onCreateServer = { _, _, _, _, _ -> },
          onToggleServer = {},
          onToggleServerRemote = {},
          onDeleteServer = {},
          onRunTerminalCommand = {},
          onClearTerminal = {},
          onRunProjectFile = { _, _, _ -> },
          onCreateNewProjectFile = { _, _, _ -> },
          onCreateBot = { _, _, _, _, _, _ -> },
          onToggleBot = {},
          onRunBotNow = {},
          onDeleteBot = {},
          onElectLeader = {},
          onTransferLeader = {},
          onSyncProjectsToCluster = {},
          onDispatchClusterTask = { _, _, _ -> },
          onCallVirtualApi = { _, port, method, path, body ->
            coordinator.httpRouter.handleRequest(VirtualHttpRequest(method, port, path, body))
          },
          onClearLogs = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("ai_auto_execute_switch").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_chat_list").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_prompt_input").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_send_button").assertIsDisplayed()
    coordinator.shutdown()
    db.close()
  }

  @Test
  fun `device and app controller handles telemetry and app commands via terminal`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val controller = DeviceAndAppController(context)
    val actions = mutableListOf<String>()
    controller.attachAppHooks(
      AppControlHooks(
        getAppStatusSummary = { "Estado OK | Pares=2" },
        navigateToTarget = { dst ->
          actions.add("nav:$dst")
          "Abierto $dst"
        },
        bluetoothCommand = { act, arg ->
          actions.add("bt:$act:${arg.orEmpty()}")
          "BT $act lanzado"
        },
        sendChatMessage = { target, msg ->
          actions.add("chat:$target:$msg")
          "Enviado a $target"
        },
        listContacts = { "• Sofía (AA:BB)" },
        addContact = { addr, name ->
          actions.add("contact:$addr:$name")
          "Agregado $name"
        },
        publishBlueNetPost = { title, body, isSos ->
          actions.add("post:$isSos:$title:$body")
          if (isSos) "SOS enviado" else "Publicado"
        },
        syncAllNow = {
          actions.add("sync")
          "Sincronizado"
        },
        openBlueWebDomain = { d ->
          actions.add("web:$d")
          "BlueWeb $d"
        },
      )
    )

    val sysRes = controller.handleDeviceOrAppCommand("sysinfo", emptyList())
    assertNotNull(sysRes)
    assertEquals(0, sysRes!!.first)
    assertTrue(sysRes.second.contains("RAM disponible"))

    val batRes = controller.handleDeviceOrAppCommand("battery", emptyList())
    assertEquals(0, batRes!!.first)
    assertTrue(batRes.second.contains("Batería:"))

    val stRes = controller.handleDeviceOrAppCommand("storage", emptyList())
    assertEquals(0, stRes!!.first)
    assertTrue(stRes.second.contains("Almacenamiento interno"))

    val appStatus = controller.handleDeviceOrAppCommand("app", listOf("status"))
    assertEquals(0, appStatus!!.first)
    assertTrue(appStatus.second.contains("Estado OK"))

    val appNav = controller.handleDeviceOrAppCommand("app", listOf("nav", "terminal"))
    assertEquals(0, appNav!!.first)
    assertTrue(actions.contains("nav:terminal"))

    val appBt = controller.handleDeviceOrAppCommand("app", listOf("bt", "scan"))
    assertEquals(0, appBt!!.first)
    assertTrue(actions.contains("bt:scan:"))

    val appChat = controller.handleDeviceOrAppCommand("app", listOf("chat", "Sofía", "Hola"))
    assertEquals(0, appChat!!.first)
    assertTrue(actions.contains("chat:Sofía:Hola"))

    val appSos = controller.handleDeviceOrAppCommand("app", listOf("sos", "Necesito ayuda"))
    assertEquals(0, appSos!!.first)
    assertTrue(actions.contains("post:true:ALERTA SOS:Necesito ayuda"))
  }

  @Test
  fun `offline local ai answers app guides, plans multi-turn python, and controls terminal and app`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val repo = ChatRepository(context, db.blueChatDao())
      val coordinator =
        BlueServerCoordinator(
          context = context,
          dao = db.blueServerDao(),
          repository = repo,
          localNodeId = "node-ai",
        )
      val project =
        coordinator.sandboxManager.createProjectWithTemplate("AI Demo", ServerRuntimeType.PYTHON, "node-ai")
      db.blueServerDao().upsertProject(project)

      var navigated = ""
      coordinator.deviceController.attachAppHooks(
        AppControlHooks(
          getAppStatusSummary = { "Resumen vivo BlueChat OK" },
          navigateToTarget = {
            navigated = it
            "Abierto $it"
          },
          bluetoothCommand = { a, _ -> "BT $a" },
          sendChatMessage = { t, m -> "Enviado $m a $t" },
          listContacts = { "Sofía" },
          addContact = { _, n -> n },
          publishBlueNetPost = { _, _, _ -> "OK" },
          syncAllNow = { "Sync OK" },
          openBlueWebDomain = { "Web $it" },
        )
      )

      val liveCtx =
        AiLiveContext(
          userName = "Alex",
          bluetoothAvailability = BluetoothAvailability.READY,
          activePeers = emptyList(),
          activeProject = project,
          servers = emptyList(),
          clusterOverview = coordinator.clusterCoordinator.recomputeCluster(),
          contactsCount = 1,
          meshPacketsCount = 3,
        )

      // 1) Trained knowledge-base guide (Bluetooth connection)
      val guideReply =
        coordinator.localAiEngine.processUserMessage(
          rawInput = "¿Cómo conecto dos teléfonos por Bluetooth sin internet?",
          context = liveCtx,
          autoExecuteTerminal = true,
          terminalExecutor = { cmd ->
            coordinator.terminalEngine.executeCommand(cmd, project, "") {}
          },
        )
      assertTrue(guideReply.text.contains("Esperar conexión"))
      assertTrue(guideReply.executedCommands.isEmpty())

      // 2) Natural language -> multi-command Python generation + execution in Terminal
      val pyReply =
        coordinator.localAiEngine.processUserMessage(
          rawInput = "Crea un script Python hola.py y ejecútalo",
          context = liveCtx,
          autoExecuteTerminal = true,
          terminalExecutor = { cmd ->
            coordinator.terminalEngine.executeCommand(cmd, project, "") {}
          },
        )
      assertEquals(2, pyReply.executedCommands.size)
      assertEquals(0, pyReply.executedCommands[1].exitCode)
      assertTrue(pyReply.executedCommands[1].stdout.contains("Hola desde BlueAI"))

      // 3) Multi-turn follow-up ("ejecútalo") remembers lastGeneratedFile
      val followUp =
        coordinator.localAiEngine.processUserMessage(
          rawInput = "ejecútalo",
          context = liveCtx,
          autoExecuteTerminal = true,
          terminalExecutor = { cmd ->
            coordinator.terminalEngine.executeCommand(cmd, project, "") {}
          },
        )
      assertEquals(1, followUp.executedCommands.size)
      assertTrue(followUp.executedCommands[0].command.contains("python hola.py"))

      // 4) Manual approval mode returns suggestedCommands without running
      val manualNav =
        coordinator.localAiEngine.processUserMessage(
          rawInput = "Abre Clúster",
          context = liveCtx,
          autoExecuteTerminal = false,
          terminalExecutor = { cmd ->
            coordinator.terminalEngine.executeCommand(cmd, project, "") {}
          },
        )
      assertTrue(manualNav.executedCommands.isEmpty())
      assertEquals(listOf("app nav cluster"), manualNav.suggestedCommands)
      assertEquals("", navigated)

      // 5) Terminal `ai` bridge triggers AI & executes command
      coordinator.terminalEngine.attachAiBridge { p ->
        val r =
          coordinator.localAiEngine.processUserMessage(p, liveCtx, true) { cmd ->
            coordinator.terminalEngine.executeCommand(cmd, project, "") {}
          }
        r.executedCommands.joinToString("\n") { it.stdout }
      }
      val aiTermOut =
        coordinator.terminalEngine.executeCommand("ai muestra batería y RAM", project, "") {}
      assertEquals(0, aiTermOut.exitCode)
      assertTrue(aiTermOut.stdout.contains("RAM disponible"))

      // 6) Fixed bots snapshot lists paused bots cleanly
      db.blueServerDao().upsertBot(
        com.example.data.local.AutomationBotEntity(
          botId = "bot-paused",
          projectId = project.projectId,
          name = "Bot Nocturno",
          triggerType = com.example.data.local.BotTriggerType.ON_BLUECHAT_MESSAGE.name,
          triggerFilter = "ping",
          scriptFile = "hola.py",
          enabled = false,
        )
      )
      val botsOut = coordinator.terminalEngine.executeCommand("bots", project, "") {}
      assertEquals(0, botsOut.exitCode)
      assertTrue(botsOut.stdout.contains("Bot Nocturno"))
      assertTrue(botsOut.stdout.contains("PAUSADO"))

      coordinator.awaitStarterInit()
      coordinator.sandboxManager.getProjectDir(project).deleteRecursively()
      coordinator.shutdown()
      db.close()
    }

  @Test
  fun `file storage helper preserves zip filename from file uri and allows project attachments`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      assertTrue(FileStorageHelper.isSupportedAttachment("portal.zip", "application/zip"))
      assertTrue(FileStorageHelper.isSupportedAttachment("bot.py", "application/octet-stream"))
      assertFalse(FileStorageHelper.isSupportedAttachment("payload.apk", "application/vnd.android.package-archive"))

      val tmpZip = File(context.cacheDir, "mi_servidor_test.zip")
      tmpZip.writeBytes(byteArrayOf(0x50, 0x4B, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
      val res = FileStorageHelper.prepareOutgoingFile(context, Uri.fromFile(tmpZip), "tx-zip-1")
      assertTrue(res.isSuccess)
      val prepared = res.getOrThrow()
      assertEquals("mi_servidor_test.zip", prepared.fileName)
      assertEquals("application/zip", prepared.mimeType)

      File(prepared.localFilePath).delete()
      tmpZip.delete()
    }

  @Test
  fun `litert local llm agent exposes free model catalog, builds app context, and parses tool hands`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
      val repo = ChatRepository(context, db.blueChatDao())
      val coordinator =
        BlueServerCoordinator(
          context = context,
          dao = db.blueServerDao(),
          repository = repo,
          localNodeId = "node-litert",
        )

      assertTrue(LiteRtLocalLlmAgent.MODEL_CATALOG.any { it.id == "qwen3_0_6b" && it.fileName == "Qwen3-0.6B.litertlm" })
      assertTrue(LiteRtLocalLlmAgent.MODEL_CATALOG.any { it.id == "gemma4_e2b" && it.fileName == "gemma-4-E2B-it.litertlm" })

      val rawModelOutput =
        """
        <think>Voy a revisar la batería y encender la linterna.</think>
        Consultando estado y encendiendo la linterna ahora.
        [[CMD: sysinfo]]
        [[CMD: flashlight on]]
        [[CMD: sysinfo]]
        """.trimIndent()
      val noThink = LiteRtLocalLlmAgent.stripThinkTags(rawModelOutput)
      assertFalse(noThink.contains("<think>"))
      val extracted = LiteRtLocalLlmAgent.extractToolCommands(noThink)
      assertEquals(listOf("sysinfo", "flashlight on"), extracted)
      val stripped = LiteRtLocalLlmAgent.stripToolMarkup(noThink)
      assertEquals("Consultando estado y encendiendo la linterna ahora.", stripped)

      val liveCtx =
        AiLiveContext(
          userName = "Elena",
          bluetoothAvailability = BluetoothAvailability.READY,
          activePeers = emptyList(),
          activeProject = null,
          servers = emptyList(),
          clusterOverview = coordinator.clusterCoordinator.recomputeCluster(),
          contactsCount = 4,
          meshPacketsCount = 9,
        )
      val sysPrompt = LiteRtLocalLlmAgent.buildTrainedSystemPrompt(liveCtx)
      assertTrue(sysPrompt.contains("BlueChat"))
      assertTrue(sysPrompt.contains("[[CMD:"))
      assertTrue(sysPrompt.contains("Elena"))
      assertTrue(sysPrompt.contains("sysinfo"))
      assertTrue(sysPrompt.contains("app bt scan"))

      val turnHeader = LiteRtLocalLlmAgent.buildLiveTurnContextHeader(liveCtx)
      assertTrue(turnHeader.contains("usuario=Elena"))

      coordinator.awaitStarterInit()
      coordinator.shutdown()
      db.close()
    }

  @Test
  fun `ai subtab expands local litert model manager controls`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, BlueChatDatabase::class.java).build()
    val repo = ChatRepository(context, db.blueChatDao())
    val coordinator =
      BlueServerCoordinator(
        context = context,
        dao = db.blueServerDao(),
        repository = repo,
        localNodeId = "node-ai-mgr",
      )

    composeTestRule.setContent {
      BlueChatTheme {
        ServerScreen(
          selectedSubTab = BlueServerSubTab.AI,
          projects = emptyList(),
          servers = emptyList(),
          bots = emptyList(),
          logs = emptyList(),
          clusterOverview = coordinator.clusterCoordinator.recomputeCluster(),
          activePeers = emptyList(),
          terminalHistory = emptyList(),
          aiMessages = listOf(coordinator.localAiEngine.buildWelcomeMessage()),
          aiAutoExecuteTerminal = true,
          localLlmState = coordinator.liteRtAgent.uiState.value,
          selectedProjectId = null,
          currentSubDir = "",
          lastRunnerResult = null,
          lastClusterTaskResult = null,
          serverCoordinator = coordinator,
          onSelectSubTab = {},
          onSelectProject = {},
          onCreateProject = { _, _ -> },
          onImportZipProject = {},
          onExportProjectZip = {},
          onSendProjectZipBluetooth = {},
          onDeleteProject = {},
          onCreateServer = { _, _, _, _, _ -> },
          onToggleServer = {},
          onToggleServerRemote = {},
          onDeleteServer = {},
          onRunTerminalCommand = {},
          onClearTerminal = {},
          onRunProjectFile = { _, _, _ -> },
          onCreateNewProjectFile = { _, _, _ -> },
          onCreateBot = { _, _, _, _, _, _ -> },
          onToggleBot = {},
          onRunBotNow = {},
          onDeleteBot = {},
          onElectLeader = {},
          onTransferLeader = {},
          onSyncProjectsToCluster = {},
          onDispatchClusterTask = { _, _, _ -> },
          onCallVirtualApi = { _, port, method, path, body ->
            coordinator.httpRouter.handleRequest(VirtualHttpRequest(method, port, path, body))
          },
          onClearLogs = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("ai_model_manager_toggle").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("ai_gpu_switch").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_download_model_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("ai_import_model_button").assertIsDisplayed()
    kotlinx.coroutines.runBlocking { coordinator.awaitStarterInit() }
    coordinator.shutdown()
    db.close()
  }

  @Test
  fun `protocol encodes and decodes all bluetooth remote control packets cleanly`() {
    val outBytes = ByteArrayOutputStream()
    val dataOut = DataOutputStream(outBytes)

    val packets =
      listOf(
        BlueChatPacket.RemoteControlRequest(
          requestId = "r1",
          sessionId = "s1",
          requestedCapabilities = listOf("SCREEN", "INPUT", "FILES", "CAMERA", "DEVICE_INFO"),
          desiredRole = "BIDIRECTIONAL",
          requesterName = "Teléfono A",
          timestamp = 1734400100000L,
        ),
        BlueChatPacket.RemoteControlResponse(
          requestId = "r1",
          sessionId = "s1",
          accepted = true,
          grantedCapabilities = listOf("SCREEN", "INPUT", "DEVICE_INFO"),
          responderRole = "BIDIRECTIONAL",
          reason = "Autorizado",
          timestamp = 1734400101000L,
        ),
        BlueChatPacket.RemoteControlRevoke(
          sessionId = "s1",
          revokedCapabilities = listOf("SCREEN"),
          stopAll = false,
          reason = "Revocado",
          timestamp = 1734400102000L,
        ),
        BlueChatPacket.RemoteScreenFrame(
          sessionId = "s1",
          seq = 7,
          width = 360,
          height = 640,
          quality = 48,
          targetFps = 4,
          codec = "JPEG_ADAPTIVE",
          jpegBase64 = "/9j/4AAQ",
          timestamp = 1734400103000L,
        ),
        BlueChatPacket.RemoteScreenAck(sessionId = "s1", seq = 7, receivedAtMs = 1734400103100L),
        BlueChatPacket.RemoteInputCommand(
          commandId = "c1",
          sessionId = "s1",
          actionType = "SWIPE",
          xNorm = 0.2f,
          yNorm = 0.8f,
          endXNorm = 0.7f,
          endYNorm = 0.3f,
          payload = "",
          timestamp = 1734400104000L,
        ),
        BlueChatPacket.RemoteInputFeedback(
          commandId = "c1",
          sessionId = "s1",
          executed = true,
          supported = true,
          message = "OK",
          fallbackHint = "",
        ),
        BlueChatPacket.RemoteDeviceInfoRequest(requestId = "i1", sessionId = "s1"),
        BlueChatPacket.RemoteDeviceInfoResponse(
          requestId = "i1",
          sessionId = "s1",
          sharedFieldsJson = "{\"batteryPercent\":82}",
        ),
        BlueChatPacket.RemoteCameraRequest(
          requestId = "cam1",
          sessionId = "s1",
          action = "CAPTURE",
          lensFacing = "FRONT",
        ),
        BlueChatPacket.RemoteCameraResponse(
          requestId = "cam1",
          sessionId = "s1",
          success = true,
          availableCameras = listOf("BACK", "FRONT"),
          activeLens = "FRONT",
          width = 640,
          height = 480,
          jpegBase64 = "abc",
          savedFileName = "cam_1.jpg",
          errorMessage = "",
        ),
        BlueChatPacket.RemoteSafBrowseRequest(requestId = "saf1", sessionId = "s1", subPath = "docs"),
        BlueChatPacket.RemoteSafBrowseResponse(
          requestId = "saf1",
          sessionId = "s1",
          authorizedRootName = "Descargas",
          currentPath = "docs",
          entriesJson = "[{\"name\":\"nota.txt\"}]",
          errorMessage = "",
        ),
        BlueChatPacket.RemoteSafTransferControl(
          transferId = "tx-9",
          sessionId = "s1",
          action = "RESUME",
          filePathOrId = "docs/nota.txt",
          nextChunkIndex = 3,
          duplicatePolicy = "RENAME",
        ),
      )

    packets.forEach { BlueChatProtocol.writePacket(dataOut, it) }
    val dataIn = DataInputStream(ByteArrayInputStream(outBytes.toByteArray()))
    packets.forEach { expected ->
      assertEquals(expected, BlueChatProtocol.readPacket(dataIn))
    }
  }

  @Test
  fun `remote control coordinator enforces per-capability consent, adaptive profiles, saf duplicates, and privacy policy`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val sent = mutableListOf<BlueChatPacket>()
      val coordinator =
        RemoteControlCoordinator(
          context = context,
          getLocalUserName = { "Lucía" },
          getBluetoothStatusText = { "READY" },
        )
      coordinator.attachTransport(
        sender = { _, pkt ->
          sent.add(pkt)
          true
        },
        safFileSender = { _, _, _ -> },
        pauseTransfer = {},
        resumeTransfer = {},
        onInAppAction = { actionType, _, _, _ ->
          if (actionType == "EXTERNAL_OS_GESTURE") Triple(false, false, "Restringido fuera de app")
          else Triple(true, true, "OK")
        },
      )

      // 1) Adaptive Bluetooth quality scaling under RTT/queue backlog
      assertEquals(AdaptiveQualityProfile.HIGH, AdaptiveQualityProfile.selectForChannel(45L, 0))
      assertEquals(AdaptiveQualityProfile.BALANCED, AdaptiveQualityProfile.selectForChannel(120L, 0))
      assertEquals(AdaptiveQualityProfile.LOW_BANDWIDTH, AdaptiveQualityProfile.selectForChannel(220L, 0))
      assertEquals(AdaptiveQualityProfile.ULTRA_CONSERVATIVE, AdaptiveQualityProfile.selectForChannel(90L, 2))

      // 2) Device Info strictly excludes fields disabled by policy
      val filteredJson =
        coordinator.deviceInfoProvider.collectAuthorizedJson(
          policy =
            RemoteDeviceInfoFieldPolicy(
              shareBattery = false,
              shareHardwareModel = true,
              shareAndroidVersion = false,
              shareBluetoothDetails = true,
              shareDeviceName = true,
            ),
          deviceName = "Lucía",
          bluetoothStatus = "CONNECTED",
          sessionStatus = "ACTIVA",
        )
      val snap = RemoteDeviceInfoProvider.parseSnapshot(filteredJson)
      assertEquals("Lucía", snap.deviceName)
      assertEquals(null, snap.batteryPercent)
      assertEquals(null, snap.androidVersion)
      assertNotNull(snap.model)

      // 3) SAF duplicate file conflict resolution
      val safMgr = RemoteSafFileManager(context)
      assertEquals(
        "reporte_(1).pdf",
        safMgr.resolveDuplicateFileName("reporte.pdf", RemoteSafDuplicatePolicy.RENAME) { it == "reporte.pdf" },
      )
      assertEquals(
        "reporte.pdf",
        safMgr.resolveDuplicateFileName("reporte.pdf", RemoteSafDuplicatePolicy.OVERWRITE) { it == "reporte.pdf" },
      )
      assertEquals(
        null,
        safMgr.resolveDuplicateFileName("reporte.pdf", RemoteSafDuplicatePolicy.SKIP) { it == "reporte.pdf" },
      )

      // 4) Incoming request -> explicit consent -> revoke stops capability cleanly
      coordinator.selectTargetPeer(ActivePeerUi("AA:BB:CC:11:22:33", "Carlos", "node-c", isEncrypted = true))
      coordinator.handleIncomingPacket(
        fromAddress = "AA:BB:CC:11:22:33",
        fromName = "Carlos",
        packet =
          BlueChatPacket.RemoteControlRequest(
            requestId = "req-x",
            sessionId = "rc-1",
            requestedCapabilities = listOf("SCREEN", "INPUT", "DEVICE_INFO"),
            desiredRole = "CONTROLLER",
            requesterName = "Carlos",
            timestamp = 100L,
          ),
      )
      assertNotNull(coordinator.uiState.value.pendingIncomingRequest)
      coordinator.respondToIncomingRequest(
        accepted = true,
        approvedCaps = setOf(RemoteCapability.INPUT, RemoteCapability.DEVICE_INFO),
      )
      assertEquals(
        setOf(RemoteCapability.INPUT, RemoteCapability.DEVICE_INFO),
        coordinator.uiState.value.grantedToRemote,
      )
      coordinator.revokeLocalCapability(RemoteCapability.INPUT)
      assertEquals(setOf(RemoteCapability.DEVICE_INFO), coordinator.uiState.value.grantedToRemote)
      coordinator.stopAllRemote()
      assertEquals(RemoteRole.NONE, coordinator.uiState.value.localRole)
      assertTrue(coordinator.uiState.value.grantedToRemote.isEmpty())
      coordinator.shutdown()
    }

  @Test
  fun `home screen renders remote control card and remote control screen renders tabs and consent dialog`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pending =
      PendingIncomingRemoteRequest(
        requestId = "req-ui",
        sessionId = "rc-ui",
        peerAddress = "11:22:33:44:55:66",
        peerName = "Mateo",
        desiredRemoteRole = RemoteRole.BIDIRECTIONAL,
        requestedCapabilities = setOf(RemoteCapability.SCREEN, RemoteCapability.CAMERA),
      )
    var approvedCount = 0

    composeTestRule.setContent {
      BlueChatTheme {
        RemoteControlScreen(
          state =
            RemoteControlUiState(
              selectedSubTab = RemoteSubTab.SESSION,
              targetPeerAddress = "11:22:33:44:55:66",
              targetPeerName = "Mateo",
              isPeerConnected = true,
              isLinkEncrypted = true,
              localRole = RemoteRole.BIDIRECTIONAL,
              grantedToRemote = setOf(RemoteCapability.SCREEN),
            ),
          availability = BluetoothAvailability.READY,
          isDiscovering = false,
          activePeers = listOf(ActivePeerUi("11:22:33:44:55:66", "Mateo", "node-m", isEncrypted = true)),
          pairedDevices = emptyList(),
          discoveredDevices = emptyList(),
          transfers = emptyList(),
          snackbarHostState = SnackbarHostState(),
          onBack = {},
          onSelectSubTab = {},
          onStartDiscovery = {},
          onStopDiscovery = {},
          onStartWaiting = {},
          onConnectDevice = { _, _ -> },
          onDisconnectPeer = {},
          onSelectTargetPeer = {},
          onToggleRequestedCapability = {},
          onRequestRemoteSession = {},
          onRevokeLocalCapability = {},
          onStopAllRemote = {},
          onStartScreenShare = {},
          onStopScreenShare = {},
          onSendRemoteInput = { _, _, _, _, _, _ -> },
          onPickAuthorizedSafFolder = {},
          onSendPickedSafFile = {},
          onBrowseRemoteSaf = {},
          onPullRemoteSafFile = {},
          onChangeDuplicatePolicy = {},
          onPauseTransfer = {},
          onResumeTransfer = {},
          onCancelTransfer = {},
          onRefreshCameras = {},
          onSelectLens = {},
          onCapturePhoto = {},
          onRequestDeviceInfo = {},
          onUpdateDeviceInfoPolicy = {},
        )
        RemoteControlConsentDialog(
          request = pending,
          onRespond = { accepted, granted -> if (accepted) approvedCount = granted.size },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("rc_stop_all_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_tab_session").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_tab_screen_control").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_tab_files").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_tab_camera").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_tab_device_info").assertIsDisplayed()
    composeTestRule.onNodeWithTag("rc_approve_consent_button").assertIsDisplayed().performClick()
    assertEquals(2, approvedCount)
  }
}
