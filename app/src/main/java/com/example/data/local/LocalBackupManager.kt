package com.example.data.local

import android.content.Context
import android.net.Uri
import com.example.security.NodeIdentityManager
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupImportSummary(
  val contactsRestored: Int,
  val conversationsRestored: Int,
  val messagesRestored: Int,
  val publicationsRestored: Int,
  val webPagesRestored: Int,
)

object LocalBackupManager {
  private const val BACKUP_FORMAT_VERSION = 1

  suspend fun buildBackupJson(
    chatDao: BlueChatDao,
    blueNetDao: BlueNetDao,
    localNodeId: String,
    localUserName: String,
  ): String =
    withContext(Dispatchers.IO) {
      val contacts = chatDao.getAllContactsSnapshot()
      val conversations = chatDao.getAllConversationsSnapshot()
      val messages = chatDao.getAllMessagesSnapshot()
      val publications = blueNetDao.getAllPublicationsSnapshot()
      val webPages = blueNetDao.getAllWebPagesSnapshot()

      val payload =
        JSONObject().apply {
          put("formatVersion", BACKUP_FORMAT_VERSION)
          put("exportedAt", System.currentTimeMillis())
          put("nodeId", localNodeId)
          put("userName", localUserName)

          put(
            "contacts",
            JSONArray().apply {
              contacts.forEach { c ->
                put(
                  JSONObject().apply {
                    put("address", c.address)
                    put("displayName", c.displayName)
                    put("avatarColorIndex", c.avatarColorIndex)
                    put("lastSeenTimestamp", c.lastSeenTimestamp)
                    put("createdAt", c.createdAt)
                  }
                )
              }
            },
          )

          put(
            "conversations",
            JSONArray().apply {
              conversations.forEach { conv ->
                put(
                  JSONObject().apply {
                    put("peerAddress", conv.peerAddress)
                    put("peerName", conv.peerName)
                    put("lastMessage", conv.lastMessage)
                    put("lastTimestamp", conv.lastTimestamp)
                    put("unreadCount", conv.unreadCount)
                  }
                )
              }
            },
          )

          put(
            "messages",
            JSONArray().apply {
              messages.forEach { m ->
                put(
                  JSONObject().apply {
                    put("id", m.id)
                    put("peerAddress", m.peerAddress)
                    put("senderName", m.senderName)
                    put("text", m.text)
                    put("timestamp", m.timestamp)
                    put("isOutgoing", m.isOutgoing)
                    put("deliveryStatus", m.deliveryStatus)
                    if (!m.replyToMessageId.isNullOrBlank()) {
                      put("replyToMessageId", m.replyToMessageId)
                    }
                    if (!m.replyPreviewText.isNullOrBlank()) {
                      put("replyPreviewText", m.replyPreviewText)
                    }
                    put("isPinned", m.isPinned)
                    if (m.audioDurationMs > 0L) put("audioDurationMs", m.audioDurationMs)
                  }
                )
              }
            },
          )

          put(
            "publications",
            JSONArray().apply {
              publications.forEach { p ->
                put(
                  JSONObject().apply {
                    put("id", p.id)
                    put("authorNodeId", p.authorNodeId)
                    put("authorName", p.authorName)
                    put("title", p.title)
                    put("body", p.body)
                    put("category", p.category)
                    put("createdAt", p.createdAt)
                    put("expiresAt", p.expiresAt)
                    put("hopCount", p.hopCount)
                    put("isLocal", p.isLocal)
                    put("signatureBase64", p.signatureBase64)
                    put("roomTag", p.roomTag)
                    put("isPrioritySos", p.isPrioritySos)
                  }
                )
              }
            },
          )

          put(
            "webPages",
            JSONArray().apply {
              webPages.forEach { w ->
                put(
                  JSONObject().apply {
                    put("domain", w.domain)
                    put("title", w.title)
                    put("description", w.description)
                    put("category", w.category)
                    put("htmlContent", w.htmlContent)
                    put("cssContent", w.cssContent)
                    put("jsContent", w.jsContent)
                    put("authorNodeId", w.authorNodeId)
                    put("authorName", w.authorName)
                    put("updatedAt", w.updatedAt)
                    put("version", w.version)
                    put("hopCount", w.hopCount)
                    put("isLocal", w.isLocal)
                    put("signatureBase64", w.signatureBase64)
                  }
                )
              }
            },
          )
        }

      val payloadText = payload.toString()
      val sha256 = NodeIdentityManager.sha256Hex(payloadText.toByteArray(StandardCharsets.UTF_8))
      JSONObject()
        .apply {
          put("bluechatBackup", true)
          put("sha256", sha256)
          put("payload", payload)
        }
        .toString(2)
    }

  suspend fun exportToUri(
    context: Context,
    uri: Uri,
    chatDao: BlueChatDao,
    blueNetDao: BlueNetDao,
    localNodeId: String,
    localUserName: String,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val json = buildBackupJson(chatDao, blueNetDao, localNodeId, localUserName)
        context.contentResolver.openOutputStream(uri)?.use { out ->
          out.write(json.toByteArray(StandardCharsets.UTF_8))
          out.flush()
        } ?: throw IllegalStateException("No se pudo abrir el archivo de respaldo para escribir.")
      }
    }

  suspend fun importFromJson(
    rawJson: String,
    chatDao: BlueChatDao,
    blueNetDao: BlueNetDao,
  ): Result<BackupImportSummary> =
    withContext(Dispatchers.IO) {
      runCatching {
        val root = JSONObject(rawJson)
        if (!root.optBoolean("bluechatBackup", false)) {
          throw IllegalArgumentException("El archivo no es una copia válida de BlueChat/BlueNet.")
        }
        val expectedSha = root.optString("sha256", "")
        val payload =
          root.optJSONObject("payload")
            ?: throw IllegalArgumentException("Contenido de respaldo incompleto.")
        val computedSha =
          NodeIdentityManager.sha256Hex(payload.toString().toByteArray(StandardCharsets.UTF_8))
        if (expectedSha.isNotBlank() && !computedSha.equals(expectedSha, ignoreCase = true)) {
          throw IllegalArgumentException("La verificación SHA-256 del respaldo falló.")
        }

        var contactsCount = 0
        val contactsArr = payload.optJSONArray("contacts") ?: JSONArray()
        for (i in 0 until contactsArr.length()) {
          val c = contactsArr.optJSONObject(i) ?: continue
          val addr = c.optString("address")
          if (addr.isBlank()) continue
          chatDao.upsertContact(
            ContactEntity(
              address = addr,
              displayName = c.optString("displayName", addr),
              avatarPath = null,
              avatarColorIndex = c.optInt("avatarColorIndex", 0),
              lastSeenTimestamp = c.optLong("lastSeenTimestamp", 0L),
              createdAt = c.optLong("createdAt", System.currentTimeMillis()),
            )
          )
          contactsCount++
        }

        var convsCount = 0
        val convsArr = payload.optJSONArray("conversations") ?: JSONArray()
        for (i in 0 until convsArr.length()) {
          val c = convsArr.optJSONObject(i) ?: continue
          val addr = c.optString("peerAddress")
          if (addr.isBlank()) continue
          if (chatDao.getConversationByAddress(addr) == null) {
            chatDao.upsertConversation(
              ConversationEntity(
                peerAddress = addr,
                peerName = c.optString("peerName", addr),
                lastMessage = c.optString("lastMessage", ""),
                lastTimestamp = c.optLong("lastTimestamp", System.currentTimeMillis()),
                unreadCount = c.optInt("unreadCount", 0),
              )
            )
            convsCount++
          }
        }

        val messagesArr = payload.optJSONArray("messages") ?: JSONArray()
        val parsedMsgs = buildList(messagesArr.length()) {
          for (i in 0 until messagesArr.length()) {
            val m = messagesArr.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val addr = m.optString("peerAddress")
            if (id.isBlank() || addr.isBlank()) continue
            add(
              MessageEntity(
                id = id,
                peerAddress = addr,
                senderName = m.optString("senderName", ""),
                text = m.optString("text", ""),
                timestamp = m.optLong("timestamp", System.currentTimeMillis()),
                isOutgoing = m.optBoolean("isOutgoing", false),
                deliveryStatus = m.optString("deliveryStatus", MessageStatus.RECEIVED),
                replyToMessageId = m.optString("replyToMessageId", "").ifBlank { null },
                replyPreviewText = m.optString("replyPreviewText", "").ifBlank { null },
                isPinned = m.optBoolean("isPinned", false),
                audioDurationMs = m.optLong("audioDurationMs", 0L),
              )
            )
          }
        }
        chatDao.insertMessagesIgnore(parsedMsgs)

        var pubsCount = 0
        val pubsArr = payload.optJSONArray("publications") ?: JSONArray()
        for (i in 0 until pubsArr.length()) {
          val p = pubsArr.optJSONObject(i) ?: continue
          val id = p.optString("id")
          if (id.isBlank()) continue
          blueNetDao.upsertPublication(
            PublicationEntity(
              id = id,
              authorNodeId = p.optString("authorNodeId", ""),
              authorName = p.optString("authorName", ""),
              title = p.optString("title", ""),
              body = p.optString("body", ""),
              category = p.optString("category", "Aviso"),
              createdAt = p.optLong("createdAt", System.currentTimeMillis()),
              expiresAt = p.optLong("expiresAt", System.currentTimeMillis() + 86_400_000L),
              hopCount = p.optInt("hopCount", 0),
              isLocal = p.optBoolean("isLocal", false),
              signatureBase64 = p.optString("signatureBase64", ""),
              roomTag = p.optString("roomTag", "#general"),
              isPrioritySos = p.optBoolean("isPrioritySos", false),
            )
          )
          pubsCount++
        }

        var pagesCount = 0
        val pagesArr = payload.optJSONArray("webPages") ?: JSONArray()
        for (i in 0 until pagesArr.length()) {
          val w = pagesArr.optJSONObject(i) ?: continue
          val domain = w.optString("domain")
          if (domain.isBlank()) continue
          val existing = blueNetDao.getWebPageByDomain(domain)
          val incomingVersion = w.optInt("version", 1)
          if (existing == null || incomingVersion > existing.version) {
            blueNetDao.upsertWebPage(
              WebPageEntity(
                domain = domain,
                title = w.optString("title", domain),
                description = w.optString("description", ""),
                category = w.optString("category", "Personal"),
                htmlContent = w.optString("htmlContent", ""),
                cssContent = w.optString("cssContent", ""),
                jsContent = w.optString("jsContent", ""),
                authorNodeId = w.optString("authorNodeId", ""),
                authorName = w.optString("authorName", ""),
                updatedAt = w.optLong("updatedAt", System.currentTimeMillis()),
                version = incomingVersion,
                hopCount = w.optInt("hopCount", 0),
                isLocal = w.optBoolean("isLocal", false),
                signatureBase64 = w.optString("signatureBase64", ""),
              )
            )
            pagesCount++
          }
        }

        BackupImportSummary(
          contactsRestored = contactsCount,
          conversationsRestored = convsCount,
          messagesRestored = parsedMsgs.size,
          publicationsRestored = pubsCount,
          webPagesRestored = pagesCount,
        )
      }
    }

  suspend fun importFromUri(
    context: Context,
    uri: Uri,
    chatDao: BlueChatDao,
    blueNetDao: BlueNetDao,
  ): Result<BackupImportSummary> =
    withContext(Dispatchers.IO) {
      val raw =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use {
              it.readBytes().toString(StandardCharsets.UTF_8)
            } ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")
          }
          .getOrElse { return@withContext Result.failure(it) }
      importFromJson(raw, chatDao, blueNetDao)
    }
}
