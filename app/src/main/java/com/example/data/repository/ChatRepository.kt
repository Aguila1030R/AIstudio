package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.data.local.AvatarStorage
import com.example.data.local.BackupImportSummary
import com.example.data.local.BlueChatDao
import com.example.data.local.BlueNetDao
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.LocalBackupManager
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LastBluetoothRole {
  CLIENT,
  SERVER,
}

class ChatRepository(
  context: Context,
  private val dao: BlueChatDao,
) {
  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _userName = MutableStateFlow(loadInitialUserName())
  val userName: StateFlow<String> = _userName.asStateFlow()

  private val _profileAvatarPath = MutableStateFlow(prefs.getString(KEY_PROFILE_AVATAR_PATH, null))
  val profileAvatarPath: StateFlow<String?> = _profileAvatarPath.asStateFlow()

  private val _profileColorIndex = MutableStateFlow(prefs.getInt(KEY_PROFILE_COLOR_INDEX, 0))
  val profileColorIndex: StateFlow<Int> = _profileColorIndex.asStateFlow()

  private val _autoReconnectEnabled =
    MutableStateFlow(prefs.getBoolean(KEY_AUTO_RECONNECT, true))
  val autoReconnectEnabled: StateFlow<Boolean> = _autoReconnectEnabled.asStateFlow()

  private val _autoFlushQueueOnReconnect =
    MutableStateFlow(prefs.getBoolean(KEY_AUTO_FLUSH_QUEUE, true))
  val autoFlushQueueOnReconnect: StateFlow<Boolean> = _autoFlushQueueOnReconnect.asStateFlow()

  private val _meshSyncEnabled = MutableStateFlow(prefs.getBoolean(KEY_MESH_SYNC_ENABLED, true))
  val meshSyncEnabled: StateFlow<Boolean> = _meshSyncEnabled.asStateFlow()

  private val _requireEncryptedLinks =
    MutableStateFlow(prefs.getBoolean(KEY_REQUIRE_ENCRYPTION, true))
  val requireEncryptedLinks: StateFlow<Boolean> = _requireEncryptedLinks.asStateFlow()

  private val _meshMaxHops = MutableStateFlow(prefs.getInt(KEY_MESH_MAX_HOPS, 4).coerceIn(2, 6))
  val meshMaxHops: StateFlow<Int> = _meshMaxHops.asStateFlow()

  private val _foregroundServiceEnabled =
    MutableStateFlow(prefs.getBoolean(KEY_FOREGROUND_SERVICE_ENABLED, true))
  val foregroundServiceEnabled: StateFlow<Boolean> = _foregroundServiceEnabled.asStateFlow()

  private val _bleRadarEnabled = MutableStateFlow(prefs.getBoolean(KEY_BLE_RADAR_ENABLED, true))
  val bleRadarEnabled: StateFlow<Boolean> = _bleRadarEnabled.asStateFlow()

  private val _allowRemoteClusterExecution =
    MutableStateFlow(prefs.getBoolean(KEY_ALLOW_REMOTE_CLUSTER, true))
  val allowRemoteClusterExecution: StateFlow<Boolean> = _allowRemoteClusterExecution.asStateFlow()

  private val _termsAccepted = MutableStateFlow(prefs.getBoolean(KEY_TERMS_ACCEPTED, false))
  val termsAccepted: StateFlow<Boolean> = _termsAccepted.asStateFlow()

  private val _coverageShareEnabled =
    MutableStateFlow(prefs.getBoolean(KEY_COVERAGE_SHARE_ENABLED, false))
  val coverageShareEnabled: StateFlow<Boolean> = _coverageShareEnabled.asStateFlow()

  private val _coverageEndpointUrl =
    MutableStateFlow(prefs.getString(KEY_COVERAGE_ENDPOINT_URL, "") ?: "")
  val coverageEndpointUrl: StateFlow<String> = _coverageEndpointUrl.asStateFlow()

  val internalUserId: String by lazy {
    val existing = prefs.getString(KEY_INTERNAL_USER_ID, null)
    if (!existing.isNullOrBlank()) {
      existing
    } else {
      UUID.randomUUID().toString().also {
        prefs.edit().putString(KEY_INTERNAL_USER_ID, it).apply()
      }
    }
  }

  val conversations: Flow<List<ConversationEntity>> = dao.getConversations()
  val contacts: Flow<List<ContactEntity>> = dao.getContacts()
  val totalUnreadCount: Flow<Int> = dao.observeTotalUnreadCount()
  val totalQueuedMessagesCount: Flow<Int> = dao.observeTotalQueuedMessagesCount()

  suspend fun getPeersWithQueuedMessages(): List<String> = dao.getPeersWithQueuedMessages()

  fun observeConversation(peerAddress: String): Flow<ConversationEntity?> =
    dao.observeConversation(peerAddress)

  fun observeMessages(peerAddress: String): Flow<List<MessageEntity>> =
    dao.getMessagesForPeer(peerAddress)

  fun observeContact(address: String): Flow<ContactEntity?> = dao.observeContact(address)

  fun updateUserName(newName: String) {
    val sanitized = newName.trim().take(32).ifEmpty { defaultDeviceName() }
    prefs.edit().putString(KEY_USER_NAME, sanitized).apply()
    _userName.value = sanitized
  }

  suspend fun setProfileAvatarFromUri(uri: Uri): Boolean {
    val savedPath = AvatarStorage.saveAvatarFromUri(appContext, uri, "user_profile") ?: return false
    prefs.edit().putString(KEY_PROFILE_AVATAR_PATH, savedPath).apply()
    _profileAvatarPath.value = savedPath
    return true
  }

  fun clearProfileAvatar() {
    AvatarStorage.deleteAvatarFile(_profileAvatarPath.value)
    prefs.edit().remove(KEY_PROFILE_AVATAR_PATH).apply()
    _profileAvatarPath.value = null
  }

  fun setProfileColorIndex(index: Int) {
    val normalized = index.coerceAtLeast(0)
    prefs.edit().putInt(KEY_PROFILE_COLOR_INDEX, normalized).apply()
    _profileColorIndex.value = normalized
  }

  fun setAutoReconnectEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
    _autoReconnectEnabled.value = enabled
  }

  fun setAutoFlushQueueOnReconnect(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_FLUSH_QUEUE, enabled).apply()
    _autoFlushQueueOnReconnect.value = enabled
  }

  fun setMeshSyncEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_MESH_SYNC_ENABLED, enabled).apply()
    _meshSyncEnabled.value = enabled
  }

  fun setRequireEncryptedLinks(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_REQUIRE_ENCRYPTION, enabled).apply()
    _requireEncryptedLinks.value = enabled
  }

  fun setMeshMaxHops(hops: Int) {
    val clamped = hops.coerceIn(2, 6)
    prefs.edit().putInt(KEY_MESH_MAX_HOPS, clamped).apply()
    _meshMaxHops.value = clamped
  }

  fun setForegroundServiceEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_FOREGROUND_SERVICE_ENABLED, enabled).apply()
    _foregroundServiceEnabled.value = enabled
  }

  fun setBleRadarEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_BLE_RADAR_ENABLED, enabled).apply()
    _bleRadarEnabled.value = enabled
  }

  fun setAllowRemoteClusterExecution(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_ALLOW_REMOTE_CLUSTER, enabled).apply()
    _allowRemoteClusterExecution.value = enabled
  }

  fun acceptTerms() {
    prefs.edit().putBoolean(KEY_TERMS_ACCEPTED, true).apply()
    _termsAccepted.value = true
  }

  fun setCoverageShareEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_COVERAGE_SHARE_ENABLED, enabled).apply()
    _coverageShareEnabled.value = enabled
  }

  fun setCoverageEndpointUrl(url: String) {
    val trimmed = url.trim()
    prefs.edit().putString(KEY_COVERAGE_ENDPOINT_URL, trimmed).apply()
    _coverageEndpointUrl.value = trimmed
  }

  fun getPeerSyncCheckpoint(nodeId: String): Long {
    if (nodeId.isBlank()) return 0L
    return prefs.getLong("mesh_ckpt_$nodeId", 0L)
  }

  fun savePeerSyncCheckpoint(nodeId: String, timestamp: Long) {
    if (nodeId.isBlank()) return
    prefs.edit().putLong("mesh_ckpt_$nodeId", timestamp).apply()
  }

  fun armAutoReconnectOnMessage() {
    if (!_autoReconnectEnabled.value) {
      setAutoReconnectEnabled(true)
    }
    setManualDisconnect(false)
  }

  fun saveLastSession(
    role: LastBluetoothRole,
    peerAddress: String?,
    peerName: String?,
    manualDisconnect: Boolean,
  ) {
    prefs.edit().apply {
      putString(KEY_LAST_ROLE, role.name)
      if (peerAddress != null) putString(KEY_LAST_PEER_ADDRESS, peerAddress)
      if (peerName != null) putString(KEY_LAST_PEER_NAME, peerName)
      putBoolean(KEY_MANUAL_DISCONNECT, manualDisconnect)
      apply()
    }
  }

  fun setManualDisconnect(manual: Boolean) {
    prefs.edit().putBoolean(KEY_MANUAL_DISCONNECT, manual).apply()
  }

  fun isManualDisconnect(): Boolean = prefs.getBoolean(KEY_MANUAL_DISCONNECT, false)

  fun getLastRole(): LastBluetoothRole? {
    val raw = prefs.getString(KEY_LAST_ROLE, null) ?: return null
    return runCatching { LastBluetoothRole.valueOf(raw) }.getOrNull()
  }

  fun getLastPeerAddress(): String? = prefs.getString(KEY_LAST_PEER_ADDRESS, null)

  fun getLastPeerName(): String? = prefs.getString(KEY_LAST_PEER_NAME, null)

  suspend fun saveOrUpdateContact(
    address: String,
    displayName: String,
    avatarColorIndex: Int? = null,
    lastSeenTimestamp: Long? = null,
  ) {
    val existing = dao.getContactByAddress(address)
    val sanitizedName = displayName.trim().take(36).ifBlank { existing?.displayName ?: address }
    val updated =
      ContactEntity(
        address = address,
        displayName = sanitizedName,
        avatarPath = existing?.avatarPath,
        avatarColorIndex = avatarColorIndex ?: existing?.avatarColorIndex ?: colorIndexForAddress(address),
        lastSeenTimestamp = lastSeenTimestamp ?: existing?.lastSeenTimestamp ?: 0L,
        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
      )
    dao.upsertContact(updated)
    // Keep conversation display name synced with saved contact name
    val conv = dao.getConversationByAddress(address)
    if (conv != null && conv.peerName != sanitizedName) {
      dao.updateConversationPeerName(address, sanitizedName)
    }
  }

  suspend fun updateContactAvatarFromUri(address: String, uri: Uri): Boolean {
    val existing = dao.getContactByAddress(address) ?: return false
    val path = AvatarStorage.saveAvatarFromUri(appContext, uri, "contact_$address") ?: return false
    dao.upsertContact(existing.copy(avatarPath = path))
    return true
  }

  suspend fun clearContactAvatar(address: String) {
    val existing = dao.getContactByAddress(address) ?: return
    AvatarStorage.deleteAvatarFile(existing.avatarPath)
    dao.upsertContact(existing.copy(avatarPath = null))
  }

  suspend fun updateContactLastSeen(address: String, timestamp: Long = System.currentTimeMillis()) {
    if (dao.getContactByAddress(address) != null) {
      dao.updateContactLastSeen(address, timestamp)
    }
  }

  suspend fun deleteContact(address: String) {
    val existing = dao.getContactByAddress(address)
    AvatarStorage.deleteAvatarFile(existing?.avatarPath)
    dao.deleteContactByAddress(address)
  }

  suspend fun getContact(address: String): ContactEntity? = dao.getContactByAddress(address)

  suspend fun ensureConversationExists(peerAddress: String, peerName: String) {
    val contact = dao.getContactByAddress(peerAddress)
    val resolvedName = contact?.displayName?.takeIf { it.isNotBlank() } ?: peerName
    val existing = dao.getConversationByAddress(peerAddress)
    if (existing == null) {
      dao.upsertConversation(
        ConversationEntity(
          peerAddress = peerAddress,
          peerName = resolvedName,
          lastMessage = "",
          lastTimestamp = System.currentTimeMillis(),
          unreadCount = 0,
        )
      )
    } else if (resolvedName.isNotBlank() && existing.peerName != resolvedName) {
      dao.updateConversationPeerName(peerAddress, resolvedName)
    }
    if (contact != null) {
      dao.updateContactLastSeen(peerAddress, System.currentTimeMillis())
    }
  }

  suspend fun hasMessage(id: String): Boolean = dao.getMessageById(id) != null

  suspend fun saveMessage(
    message: MessageEntity,
    peerName: String,
    incrementUnread: Boolean,
  ) {
    dao.insertMessage(message)
    val contact = dao.getContactByAddress(message.peerAddress)
    val existing = dao.getConversationByAddress(message.peerAddress)
    val resolvedName =
      contact?.displayName?.takeIf { it.isNotBlank() }
        ?: peerName.ifBlank { existing?.peerName ?: message.peerAddress }
    val nextUnread = if (incrementUnread) (existing?.unreadCount ?: 0) + 1 else 0
    dao.upsertConversation(
      ConversationEntity(
        peerAddress = message.peerAddress,
        peerName = resolvedName,
        lastMessage = message.text,
        lastTimestamp = message.timestamp,
        unreadCount = nextUnread,
      )
    )
    if (contact != null) {
      dao.updateContactLastSeen(message.peerAddress, message.timestamp)
    }
  }

  suspend fun updateMessageStatus(id: String, status: String) {
    dao.updateMessageStatus(id, status)
  }

  suspend fun markMessageDelivered(id: String) {
    dao.updateMessageStatus(id, MessageStatus.DELIVERED)
  }

  suspend fun setMessagePinned(id: String, pinned: Boolean) {
    dao.setMessagePinned(id, pinned)
  }

  suspend fun exportBackup(
    uri: Uri,
    blueNetDao: BlueNetDao,
    localNodeId: String,
  ): Result<Unit> =
    LocalBackupManager.exportToUri(
      context = appContext,
      uri = uri,
      chatDao = dao,
      blueNetDao = blueNetDao,
      localNodeId = localNodeId,
      localUserName = _userName.value,
    )

  suspend fun importBackup(uri: Uri, blueNetDao: BlueNetDao): Result<BackupImportSummary> =
    LocalBackupManager.importFromUri(appContext, uri, dao, blueNetDao)

  suspend fun getPendingOutgoingMessages(peerAddress: String): List<MessageEntity> =
    dao.getPendingOutgoingMessages(peerAddress)

  suspend fun deleteMessage(message: MessageEntity) {
    dao.deleteMessageById(message.id)
    val latest = dao.getLatestMessageForPeer(message.peerAddress)
    val existing = dao.getConversationByAddress(message.peerAddress)
    if (existing != null) {
      dao.upsertConversation(
        existing.copy(
          lastMessage = latest?.text ?: "",
          lastTimestamp = latest?.timestamp ?: existing.lastTimestamp,
        )
      )
    }
  }

  suspend fun markRead(peerAddress: String) {
    dao.markConversationRead(peerAddress)
  }

  suspend fun deleteConversation(peerAddress: String) {
    dao.deleteConversationAndMessages(peerAddress)
  }

  suspend fun clearAllHistory() {
    dao.clearAllHistory()
  }

  private fun loadInitialUserName(): String {
    val saved = prefs.getString(KEY_USER_NAME, null)
    return if (saved.isNullOrBlank()) defaultDeviceName() else saved
  }

  private fun defaultDeviceName(): String {
    val model = Build.MODEL?.trim().orEmpty()
    return if (model.isNotBlank()) model.take(24) else "Usuario BlueChat"
  }

  private fun colorIndexForAddress(address: String): Int = abs(address.hashCode()) % 6

  companion object {
    private const val PREFS_NAME = "bluechat_prefs"
    private const val KEY_USER_NAME = "user_display_name"
    private const val KEY_PROFILE_AVATAR_PATH = "profile_avatar_path"
    private const val KEY_PROFILE_COLOR_INDEX = "profile_color_index"
    private const val KEY_INTERNAL_USER_ID = "internal_user_id"
    private const val KEY_AUTO_RECONNECT = "auto_reconnect_enabled"
    private const val KEY_AUTO_FLUSH_QUEUE = "auto_flush_queue_enabled"
    private const val KEY_LAST_ROLE = "last_bt_role"
    private const val KEY_LAST_PEER_ADDRESS = "last_peer_address"
    private const val KEY_LAST_PEER_NAME = "last_peer_name"
    private const val KEY_MANUAL_DISCONNECT = "manual_disconnect"
    private const val KEY_MESH_SYNC_ENABLED = "mesh_sync_enabled"
    private const val KEY_REQUIRE_ENCRYPTION = "require_encryption"
    private const val KEY_MESH_MAX_HOPS = "mesh_max_hops"
    private const val KEY_FOREGROUND_SERVICE_ENABLED = "foreground_service_enabled"
    private const val KEY_BLE_RADAR_ENABLED = "ble_radar_enabled"
    private const val KEY_ALLOW_REMOTE_CLUSTER = "allow_remote_cluster_execution"
    private const val KEY_TERMS_ACCEPTED = "terms_accepted_v1"
    private const val KEY_COVERAGE_SHARE_ENABLED = "coverage_share_enabled"
    private const val KEY_COVERAGE_ENDPOINT_URL = "coverage_endpoint_url"
  }
}
