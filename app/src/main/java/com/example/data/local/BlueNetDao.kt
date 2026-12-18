package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BlueNetDao {

  // Nodes
  @Query("SELECT * FROM nodes ORDER BY lastSeenTimestamp DESC")
  fun observeNodes(): Flow<List<NodeEntity>>

  @Query("SELECT * FROM nodes WHERE nodeId = :nodeId LIMIT 1")
  suspend fun getNodeById(nodeId: String): NodeEntity?

  @Query("SELECT * FROM nodes WHERE bluetoothAddress = :address LIMIT 1")
  suspend fun getNodeByAddress(address: String): NodeEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertNode(node: NodeEntity)

  @Query(
    """
    SELECT * FROM nodes
    WHERE displayName LIKE '%' || :query || '%'
       OR nodeId LIKE '%' || :query || '%'
       OR bluetoothAddress LIKE '%' || :query || '%'
    ORDER BY lastSeenTimestamp DESC
    """
  )
  suspend fun searchNodes(query: String): List<NodeEntity>

  // Mesh Packets (Store-and-Forward)
  @Query("SELECT * FROM mesh_packets ORDER BY receivedAt DESC")
  fun observeMeshPackets(): Flow<List<MeshPacketEntity>>

  @Query("SELECT packetId FROM mesh_packets WHERE expiresAt > :now")
  suspend fun getActivePacketIds(now: Long): List<String>

  @Query(
    """
    SELECT * FROM mesh_packets
    WHERE expiresAt > :now AND hopCount < maxHops AND receivedAt >= :sinceTimestamp
    ORDER BY createdAt DESC
    LIMIT :limit
    """
  )
  suspend fun getRelayablePacketsSince(
    now: Long,
    sinceTimestamp: Long = 0L,
    limit: Int = 100,
  ): List<MeshPacketEntity>

  @Query("SELECT * FROM mesh_packets WHERE packetId = :packetId LIMIT 1")
  suspend fun getMeshPacketById(packetId: String): MeshPacketEntity?

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertMeshPacket(packet: MeshPacketEntity): Long

  @Query("DELETE FROM mesh_packets WHERE expiresAt <= :now")
  suspend fun deleteExpiredPackets(now: Long): Int

  @Query(
    """
    DELETE FROM mesh_packets
    WHERE packetId NOT IN (
      SELECT packetId FROM mesh_packets ORDER BY receivedAt DESC LIMIT :keepCount
    )
    """
  )
  suspend fun trimPacketsToLimit(keepCount: Int)

  @Query("DELETE FROM mesh_packets")
  suspend fun clearMeshPackets()

  @Query("SELECT COUNT(*) FROM mesh_packets")
  fun observeMeshPacketCount(): Flow<Int>

  // Publications
  @Query(
    "SELECT * FROM publications WHERE expiresAt > :now OR isLocal = 1 ORDER BY isPrioritySos DESC, createdAt DESC"
  )
  fun observeActivePublications(now: Long = System.currentTimeMillis()): Flow<List<PublicationEntity>>

  @Query("SELECT * FROM publications ORDER BY isPrioritySos DESC, createdAt DESC")
  fun observePublications(): Flow<List<PublicationEntity>>

  @Query("SELECT * FROM publications ORDER BY createdAt DESC")
  suspend fun getAllPublicationsSnapshot(): List<PublicationEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertPublication(publication: PublicationEntity)

  @Query("DELETE FROM publications WHERE id = :id")
  suspend fun deletePublicationById(id: String)

  @Query(
    """
    SELECT * FROM publications
    WHERE title LIKE '%' || :query || '%'
       OR body LIKE '%' || :query || '%'
       OR authorName LIKE '%' || :query || '%'
       OR category LIKE '%' || :query || '%'
       OR roomTag LIKE '%' || :query || '%'
    ORDER BY isPrioritySos DESC, createdAt DESC
    """
  )
  suspend fun searchPublications(query: String): List<PublicationEntity>

  // BlueWeb Pages
  @Query("SELECT * FROM web_pages ORDER BY updatedAt DESC")
  fun observeWebPages(): Flow<List<WebPageEntity>>

  @Query("SELECT * FROM web_pages ORDER BY updatedAt DESC")
  suspend fun getAllWebPagesSnapshot(): List<WebPageEntity>

  @Query("SELECT * FROM web_pages WHERE domain = :domain LIMIT 1")
  suspend fun getWebPageByDomain(domain: String): WebPageEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWebPage(page: WebPageEntity)

  @Query("DELETE FROM web_pages WHERE domain = :domain")
  suspend fun deleteWebPageByDomain(domain: String)

  @Query(
    """
    SELECT * FROM web_pages
    WHERE domain LIKE '%' || :query || '%'
       OR title LIKE '%' || :query || '%'
       OR description LIKE '%' || :query || '%'
       OR authorName LIKE '%' || :query || '%'
    ORDER BY updatedAt DESC
    """
  )
  suspend fun searchWebPages(query: String): List<WebPageEntity>

  // File Transfers
  @Query("SELECT * FROM file_transfers ORDER BY updatedAt DESC")
  fun observeAllFileTransfers(): Flow<List<FileTransferEntity>>

  @Query("SELECT * FROM file_transfers WHERE peerAddress = :peerAddress ORDER BY createdAt DESC")
  fun observeFileTransfersForPeer(peerAddress: String): Flow<List<FileTransferEntity>>

  @Query("SELECT * FROM file_transfers WHERE transferId = :transferId LIMIT 1")
  suspend fun getFileTransferById(transferId: String): FileTransferEntity?

  @Query(
    """
    SELECT * FROM file_transfers
    WHERE peerAddress = :peerAddress
      AND isOutgoing = 1
      AND status IN ('QUEUED', 'PAUSED', 'FAILED')
    ORDER BY createdAt ASC
    """
  )
  suspend fun getPendingOutgoingTransfersForPeer(peerAddress: String): List<FileTransferEntity>

  @Query("SELECT * FROM file_transfers WHERE sha256 = :sha256 AND status = 'COMPLETED' LIMIT 1")
  suspend fun getCompletedTransferBySha256(sha256: String): FileTransferEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertFileTransfer(transfer: FileTransferEntity)

  @Query(
    """
    SELECT * FROM file_transfers
    WHERE fileName LIKE '%' || :query || '%'
       OR peerName LIKE '%' || :query || '%'
    ORDER BY updatedAt DESC
    """
  )
  suspend fun searchFileTransfers(query: String): List<FileTransferEntity>
}
