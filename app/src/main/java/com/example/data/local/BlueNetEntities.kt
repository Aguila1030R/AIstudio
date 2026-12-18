package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MeshPacketType {
  const val PUBLICATION = "PUBLICATION"
  const val WEB_PAGE = "WEB_PAGE"
  const val FILE_ANNOUNCE = "FILE_ANNOUNCE"
}

object FileTransferStatus {
  const val QUEUED = "QUEUED"
  const val TRANSFERRING = "TRANSFERRING"
  const val PAUSED = "PAUSED"
  const val COMPLETED = "COMPLETED"
  const val FAILED = "FAILED"
  const val CANCELLED = "CANCELLED"
}

@Entity(tableName = "nodes")
data class NodeEntity(
  @PrimaryKey val nodeId: String,
  val bluetoothAddress: String,
  val displayName: String,
  val publicKeyBase64: String,
  val lastSeenTimestamp: Long,
  val isVerified: Boolean = true,
  val hopDistance: Int = 1,
  val capabilities: String = "CHAT,MESH,WEB,FILE",
  val lastRssi: Int? = null,
)

@Entity(
  tableName = "mesh_packets",
  indices = [Index(value = ["packetType", "expiresAt"]), Index(value = ["originNodeId"])],
)
data class MeshPacketEntity(
  @PrimaryKey val packetId: String,
  val packetType: String,
  val originNodeId: String,
  val originName: String,
  val targetNodeId: String? = null,
  val hopCount: Int,
  val maxHops: Int,
  val createdAt: Long,
  val expiresAt: Long,
  val payloadJson: String,
  val signatureBase64: String,
  val sha256: String,
  val receivedAt: Long,
)

@Entity(
  tableName = "publications",
  indices = [Index(value = ["createdAt"]), Index(value = ["authorNodeId"])],
)
data class PublicationEntity(
  @PrimaryKey val id: String,
  val authorNodeId: String,
  val authorName: String,
  val title: String,
  val body: String,
  val category: String,
  val createdAt: Long,
  val expiresAt: Long,
  val hopCount: Int = 0,
  val isLocal: Boolean = true,
  val signatureBase64: String = "",
  val roomTag: String = "#general",
  val isPrioritySos: Boolean = false,
)

@Entity(tableName = "web_pages")
data class WebPageEntity(
  @PrimaryKey val domain: String,
  val title: String,
  val description: String,
  val category: String,
  val htmlContent: String,
  val cssContent: String = "",
  val jsContent: String = "",
  val authorNodeId: String,
  val authorName: String,
  val updatedAt: Long,
  val version: Int = 1,
  val hopCount: Int = 0,
  val isLocal: Boolean = true,
  val signatureBase64: String = "",
)

@Entity(
  tableName = "file_transfers",
  indices = [Index(value = ["peerAddress", "createdAt"]), Index(value = ["sha256"])],
)
data class FileTransferEntity(
  @PrimaryKey val transferId: String,
  val peerAddress: String,
  val peerName: String,
  val fileName: String,
  val mimeType: String,
  val totalBytes: Long,
  val transferredBytes: Long,
  val totalChunks: Int,
  val completedChunks: Int,
  val sha256: String,
  val localFilePath: String?,
  val isOutgoing: Boolean,
  val status: String,
  val createdAt: Long,
  val updatedAt: Long,
  val chunkSizeBytes: Int = 16384,
)
