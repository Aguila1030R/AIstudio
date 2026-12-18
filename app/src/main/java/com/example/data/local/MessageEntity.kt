package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MessageStatus {
  const val PENDING = "PENDING"
  const val SENT = "SENT"
  const val DELIVERED = "DELIVERED"
  const val RECEIVED = "RECEIVED"
  const val FAILED = "FAILED"
}

@Entity(
  tableName = "messages",
  indices = [Index(value = ["peerAddress", "timestamp"])],
)
data class MessageEntity(
  @PrimaryKey val id: String,
  val peerAddress: String,
  val senderName: String,
  val text: String,
  val timestamp: Long,
  val isOutgoing: Boolean,
  val deliveryStatus: String = MessageStatus.PENDING,
  val fileTransferId: String? = null,
  val fileName: String? = null,
  val fileMimeType: String? = null,
  val fileSizeBytes: Long = 0L,
  val replyToMessageId: String? = null,
  val replyPreviewText: String? = null,
  val isPinned: Boolean = false,
  val audioDurationMs: Long = 0L,
)
