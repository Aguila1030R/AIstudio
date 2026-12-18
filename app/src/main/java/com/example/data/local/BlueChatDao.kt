package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BlueChatDao {

  @Query("SELECT * FROM conversations ORDER BY lastTimestamp DESC")
  fun getConversations(): Flow<List<ConversationEntity>>

  @Query("SELECT COALESCE(SUM(unreadCount), 0) FROM conversations")
  fun observeTotalUnreadCount(): Flow<Int>

  @Query(
    """
    SELECT COUNT(*) FROM messages
    WHERE isOutgoing = 1 AND deliveryStatus IN ('PENDING', 'FAILED')
    """
  )
  fun observeTotalQueuedMessagesCount(): Flow<Int>

  @Query("SELECT DISTINCT peerAddress FROM messages WHERE isOutgoing = 1 AND deliveryStatus IN ('PENDING', 'FAILED')")
  suspend fun getPeersWithQueuedMessages(): List<String>

  @Query("SELECT * FROM conversations WHERE peerAddress = :peerAddress LIMIT 1")
  fun observeConversation(peerAddress: String): Flow<ConversationEntity?>

  @Query("SELECT * FROM conversations WHERE peerAddress = :peerAddress LIMIT 1")
  suspend fun getConversationByAddress(peerAddress: String): ConversationEntity?

  @Query("SELECT * FROM messages WHERE peerAddress = :peerAddress ORDER BY timestamp ASC")
  fun getMessagesForPeer(peerAddress: String): Flow<List<MessageEntity>>

  @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
  suspend fun getMessageById(id: String): MessageEntity?

  @Query(
    """
    SELECT * FROM messages
    WHERE peerAddress = :peerAddress
      AND isOutgoing = 1
      AND deliveryStatus IN ('PENDING', 'FAILED', 'SENT')
    ORDER BY timestamp ASC
    """
  )
  suspend fun getPendingOutgoingMessages(peerAddress: String): List<MessageEntity>

  @Query("SELECT * FROM messages WHERE peerAddress = :peerAddress ORDER BY timestamp DESC LIMIT 1")
  suspend fun getLatestMessageForPeer(peerAddress: String): MessageEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertConversation(conversation: ConversationEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertMessage(message: MessageEntity)

  @Query("UPDATE messages SET deliveryStatus = :status WHERE id = :id")
  suspend fun updateMessageStatus(id: String, status: String)

  @Query("UPDATE messages SET isPinned = :pinned WHERE id = :id")
  suspend fun setMessagePinned(id: String, pinned: Boolean)

  @Query("DELETE FROM messages WHERE id = :id")
  suspend fun deleteMessageById(id: String)

  @Query("UPDATE conversations SET unreadCount = 0 WHERE peerAddress = :peerAddress")
  suspend fun markConversationRead(peerAddress: String)

  @Query("UPDATE conversations SET peerName = :peerName WHERE peerAddress = :peerAddress")
  suspend fun updateConversationPeerName(peerAddress: String, peerName: String)

  @Query("DELETE FROM messages WHERE peerAddress = :peerAddress")
  suspend fun deleteMessagesForPeer(peerAddress: String)

  @Query("DELETE FROM conversations WHERE peerAddress = :peerAddress")
  suspend fun deleteConversation(peerAddress: String)

  @Transaction
  suspend fun deleteConversationAndMessages(peerAddress: String) {
    deleteMessagesForPeer(peerAddress)
    deleteConversation(peerAddress)
  }

  // Contacts
  @Query("SELECT * FROM contacts ORDER BY displayName COLLATE NOCASE ASC")
  fun getContacts(): Flow<List<ContactEntity>>

  @Query("SELECT * FROM contacts WHERE address = :address LIMIT 1")
  fun observeContact(address: String): Flow<ContactEntity?>

  @Query("SELECT * FROM contacts WHERE address = :address LIMIT 1")
  suspend fun getContactByAddress(address: String): ContactEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertContact(contact: ContactEntity)

  @Query("UPDATE contacts SET lastSeenTimestamp = :timestamp WHERE address = :address")
  suspend fun updateContactLastSeen(address: String, timestamp: Long)

  @Query("DELETE FROM contacts WHERE address = :address")
  suspend fun deleteContactByAddress(address: String)

  @Query("SELECT * FROM contacts")
  suspend fun getAllContactsSnapshot(): List<ContactEntity>

  @Query("SELECT * FROM conversations")
  suspend fun getAllConversationsSnapshot(): List<ConversationEntity>

  @Query("SELECT * FROM messages")
  suspend fun getAllMessagesSnapshot(): List<MessageEntity>

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertMessagesIgnore(messages: List<MessageEntity>)

  @Query("DELETE FROM messages")
  suspend fun deleteAllMessages()

  @Query("DELETE FROM conversations")
  suspend fun deleteAllConversations()

  @Transaction
  suspend fun clearAllHistory() {
    deleteAllMessages()
    deleteAllConversations()
  }
}
