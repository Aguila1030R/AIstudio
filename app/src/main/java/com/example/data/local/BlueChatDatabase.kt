package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities =
    [
      ConversationEntity::class,
      MessageEntity::class,
      ContactEntity::class,
      NodeEntity::class,
      MeshPacketEntity::class,
      PublicationEntity::class,
      WebPageEntity::class,
      FileTransferEntity::class,
      ServerProjectEntity::class,
      VirtualServerEntity::class,
      AutomationBotEntity::class,
      ServerLogEntity::class,
    ],
  version = 5,
  exportSchema = false,
)
abstract class BlueChatDatabase : RoomDatabase() {
  abstract fun blueChatDao(): BlueChatDao

  abstract fun blueNetDao(): BlueNetDao

  abstract fun blueServerDao(): BlueServerDao

  companion object {
    val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `contacts` (
              `address` TEXT NOT NULL,
              `displayName` TEXT NOT NULL,
              `avatarPath` TEXT,
              `avatarColorIndex` INTEGER NOT NULL,
              `lastSeenTimestamp` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              PRIMARY KEY(`address`)
            )
            """.trimIndent()
          )
        }
      }

    val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `fileTransferId` TEXT")
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `fileName` TEXT")
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `fileMimeType` TEXT")
          db.execSQL(
            "ALTER TABLE `messages` ADD COLUMN `fileSizeBytes` INTEGER NOT NULL DEFAULT 0"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `nodes` (
              `nodeId` TEXT NOT NULL,
              `bluetoothAddress` TEXT NOT NULL,
              `displayName` TEXT NOT NULL,
              `publicKeyBase64` TEXT NOT NULL,
              `lastSeenTimestamp` INTEGER NOT NULL,
              `isVerified` INTEGER NOT NULL,
              `hopDistance` INTEGER NOT NULL,
              `capabilities` TEXT NOT NULL,
              PRIMARY KEY(`nodeId`)
            )
            """.trimIndent()
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `mesh_packets` (
              `packetId` TEXT NOT NULL,
              `packetType` TEXT NOT NULL,
              `originNodeId` TEXT NOT NULL,
              `originName` TEXT NOT NULL,
              `targetNodeId` TEXT,
              `hopCount` INTEGER NOT NULL,
              `maxHops` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `expiresAt` INTEGER NOT NULL,
              `payloadJson` TEXT NOT NULL,
              `signatureBase64` TEXT NOT NULL,
              `sha256` TEXT NOT NULL,
              `receivedAt` INTEGER NOT NULL,
              PRIMARY KEY(`packetId`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_mesh_packets_packetType_expiresAt` ON `mesh_packets` (`packetType`, `expiresAt`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_mesh_packets_originNodeId` ON `mesh_packets` (`originNodeId`)"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `publications` (
              `id` TEXT NOT NULL,
              `authorNodeId` TEXT NOT NULL,
              `authorName` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `body` TEXT NOT NULL,
              `category` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `expiresAt` INTEGER NOT NULL,
              `hopCount` INTEGER NOT NULL,
              `isLocal` INTEGER NOT NULL,
              `signatureBase64` TEXT NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_publications_createdAt` ON `publications` (`createdAt`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_publications_authorNodeId` ON `publications` (`authorNodeId`)"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `web_pages` (
              `domain` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `description` TEXT NOT NULL,
              `category` TEXT NOT NULL,
              `htmlContent` TEXT NOT NULL,
              `cssContent` TEXT NOT NULL,
              `jsContent` TEXT NOT NULL,
              `authorNodeId` TEXT NOT NULL,
              `authorName` TEXT NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              `version` INTEGER NOT NULL,
              `hopCount` INTEGER NOT NULL,
              `isLocal` INTEGER NOT NULL,
              `signatureBase64` TEXT NOT NULL,
              PRIMARY KEY(`domain`)
            )
            """.trimIndent()
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `file_transfers` (
              `transferId` TEXT NOT NULL,
              `peerAddress` TEXT NOT NULL,
              `peerName` TEXT NOT NULL,
              `fileName` TEXT NOT NULL,
              `mimeType` TEXT NOT NULL,
              `totalBytes` INTEGER NOT NULL,
              `transferredBytes` INTEGER NOT NULL,
              `totalChunks` INTEGER NOT NULL,
              `completedChunks` INTEGER NOT NULL,
              `sha256` TEXT NOT NULL,
              `localFilePath` TEXT,
              `isOutgoing` INTEGER NOT NULL,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`transferId`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_file_transfers_peerAddress_createdAt` ON `file_transfers` (`peerAddress`, `createdAt`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_file_transfers_sha256` ON `file_transfers` (`sha256`)"
          )
        }
      }

    val MIGRATION_3_4 =
      object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `replyToMessageId` TEXT")
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `replyPreviewText` TEXT")
          db.execSQL("ALTER TABLE `messages` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0")
          db.execSQL(
            "ALTER TABLE `messages` ADD COLUMN `audioDurationMs` INTEGER NOT NULL DEFAULT 0"
          )

          db.execSQL(
            "ALTER TABLE `publications` ADD COLUMN `roomTag` TEXT NOT NULL DEFAULT '#general'"
          )
          db.execSQL(
            "ALTER TABLE `publications` ADD COLUMN `isPrioritySos` INTEGER NOT NULL DEFAULT 0"
          )

          db.execSQL(
            "ALTER TABLE `file_transfers` ADD COLUMN `chunkSizeBytes` INTEGER NOT NULL DEFAULT 16384"
          )
          db.execSQL("ALTER TABLE `nodes` ADD COLUMN `lastRssi` INTEGER")
        }
      }

    val MIGRATION_4_5 =
      object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `server_projects` (
              `projectId` TEXT NOT NULL,
              `name` TEXT NOT NULL,
              `slug` TEXT NOT NULL,
              `runtimeType` TEXT NOT NULL,
              `entryFile` TEXT NOT NULL,
              `sandboxDir` TEXT NOT NULL,
              `sizeBytes` INTEGER NOT NULL,
              `version` INTEGER NOT NULL,
              `authorNodeId` TEXT NOT NULL,
              `isReplicated` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`projectId`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_server_projects_slug` ON `server_projects` (`slug`)"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `virtual_servers` (
              `serverId` TEXT NOT NULL,
              `projectId` TEXT NOT NULL,
              `name` TEXT NOT NULL,
              `virtualPort` INTEGER NOT NULL,
              `domainAlias` TEXT NOT NULL,
              `status` TEXT NOT NULL,
              `allowRemoteBluetooth` INTEGER NOT NULL,
              `autoStart` INTEGER NOT NULL,
              `requestCount` INTEGER NOT NULL,
              `lastError` TEXT,
              `startedAt` INTEGER NOT NULL,
              PRIMARY KEY(`serverId`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_virtual_servers_virtualPort` ON `virtual_servers` (`virtualPort`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_virtual_servers_projectId` ON `virtual_servers` (`projectId`)"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `automation_bots` (
              `botId` TEXT NOT NULL,
              `projectId` TEXT NOT NULL,
              `name` TEXT NOT NULL,
              `triggerType` TEXT NOT NULL,
              `triggerFilter` TEXT NOT NULL,
              `intervalSec` INTEGER NOT NULL,
              `scriptFile` TEXT NOT NULL,
              `enabled` INTEGER NOT NULL,
              `runCount` INTEGER NOT NULL,
              `lastRunAt` INTEGER NOT NULL,
              `lastOutput` TEXT NOT NULL,
              PRIMARY KEY(`botId`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_automation_bots_projectId` ON `automation_bots` (`projectId`)"
          )

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `server_logs` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `timestamp` INTEGER NOT NULL,
              `source` TEXT NOT NULL,
              `level` TEXT NOT NULL,
              `message` TEXT NOT NULL
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_server_logs_timestamp` ON `server_logs` (`timestamp`)"
          )
        }
      }

    @Volatile private var instance: BlueChatDatabase? = null

    fun getInstance(context: Context): BlueChatDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                BlueChatDatabase::class.java,
                "bluechat_local.db",
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
              .build()
              .also { instance = it }
        }
    }
  }
}
