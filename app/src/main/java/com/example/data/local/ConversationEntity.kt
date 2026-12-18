package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
  @PrimaryKey val peerAddress: String,
  val peerName: String,
  val lastMessage: String,
  val lastTimestamp: Long,
  val unreadCount: Int = 0,
)
