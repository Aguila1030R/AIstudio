package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contacts")
data class ContactEntity(
  @PrimaryKey val address: String,
  val displayName: String,
  val avatarPath: String? = null,
  val avatarColorIndex: Int = 0,
  val lastSeenTimestamp: Long = 0L,
  val createdAt: Long = System.currentTimeMillis(),
)
