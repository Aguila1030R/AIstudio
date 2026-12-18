package com.example.bluenet

import com.example.bluetooth.MeshWirePacket
import com.example.data.local.BlueNetDao
import com.example.data.local.FileTransferEntity
import com.example.data.local.MeshPacketEntity
import com.example.data.local.MeshPacketType
import com.example.data.local.NodeEntity
import com.example.data.local.PublicationEntity
import com.example.data.local.WebPageEntity
import com.example.security.NodeIdentityManager
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

data class MeshIngestResult(
  val acceptedCount: Int,
  val sosAlerts: List<PublicationEntity>,
)

class BlueNetMeshRepository(
  private val dao: BlueNetDao,
  private val identity: NodeIdentityManager,
) {
  val nodes: Flow<List<NodeEntity>> = dao.observeNodes()
  val publications: Flow<List<PublicationEntity>> = dao.observePublications()
  val webPages: Flow<List<WebPageEntity>> = dao.observeWebPages()
  val meshPacketCount: Flow<Int> = dao.observeMeshPacketCount()
  val fileTransfers: Flow<List<FileTransferEntity>> = dao.observeAllFileTransfers()

  fun observeFileTransfersForPeer(peerAddress: String): Flow<List<FileTransferEntity>> =
    dao.observeFileTransfersForPeer(peerAddress)

  suspend fun ensureStarterPages() {
    val now = System.currentTimeMillis()
    if (dao.getWebPageByDomain(DOMAIN_INICIO) == null) {
      dao.upsertWebPage(
        WebPageEntity(
          domain = DOMAIN_INICIO,
          title = "Inicio BlueNet",
          description = "Portal offline de la red descentralizada BlueNet sobre Bluetooth RFCOMM.",
          category = "Portal",
          htmlContent =
            """
            <div class="hero">
              <span class="badge">RED LOCAL P2P • SIN INTERNET</span>
              <h1>Bienvenido a BlueNet</h1>
              <p>Estás navegando por <strong>inicio.bluenet</strong> directamente desde tu teléfono. Cada dispositivo es un nodo independiente que comparte publicaciones, páginas y archivos por Bluetooth Classic.</p>
              <div class="actions">
                <a class="btn" href="https://guia.bluenet">Ver Guía Mesh</a>
                <a class="btn secondary" href="https://comunidad.bluenet">Tablón Comunidad</a>
              </div>
            </div>
            <div class="grid">
              <div class="card">
                <h3>Store-and-Forward</h3>
                <p>Tus publicaciones y páginas viajan entre teléfonos cercanos con límite de saltos y sin servidor central.</p>
              </div>
              <div class="card">
                <h3>Seguridad Verificable</h3>
                <p>Cada nodo firma su identidad ECDSA P-256 y cifra las sesiones con AES-256-GCM.</p>
              </div>
            </div>
            """.trimIndent(),
          cssContent = "",
          jsContent = "",
          authorNodeId = identity.nodeId,
          authorName = "Sistema BlueNet",
          updatedAt = now,
          version = 1,
          hopCount = 0,
          isLocal = true,
        )
      )
    }
    if (dao.getWebPageByDomain(DOMAIN_GUIA) == null) {
      dao.upsertWebPage(
        WebPageEntity(
          domain = DOMAIN_GUIA,
          title = "Guía de Red Mesh",
          description = "Cómo funcionan los saltos, la sincronización oportunista y las páginas *.bluenet.",
          category = "Documentación",
          htmlContent =
            """
            <div class="card">
              <span class="badge">GUÍA TÉCNICA</span>
              <h2>Cómo funciona BlueNet</h2>
              <ol>
                <li><strong>Identidad única:</strong> Tu teléfono posee un <code>NodeID</code> criptográfico sin cuentas ni registro.</li>
                <li><strong>Conexión P2P:</strong> Hasta 3 nodos cercanos pueden sincronizarse a la vez vía RFCOMM.</li>
                <li><strong>Saltos acotados:</strong> Los paquetes se retransmiten hasta su límite de saltos y expiran automáticamente.</li>
              </ol>
              <p><a class="btn" href="https://inicio.bluenet">Volver a inicio.bluenet</a></p>
            </div>
            """.trimIndent(),
          cssContent = "",
          jsContent = "",
          authorNodeId = identity.nodeId,
          authorName = "Sistema BlueNet",
          updatedAt = now - 1_000L,
          version = 1,
          hopCount = 0,
          isLocal = true,
        )
      )
    }
    if (dao.getWebPageByDomain(DOMAIN_COMUNIDAD) == null) {
      dao.upsertWebPage(
        WebPageEntity(
          domain = DOMAIN_COMUNIDAD,
          title = "Comunidad Local",
          description = "Espacio comunitario offline para avisos vecinales, campus o emergencias.",
          category = "Comunidad",
          htmlContent =
            """
            <div class="card">
              <span class="badge">COMUNIDAD</span>
              <h2>Nodo Comunitario</h2>
              <p>Crea tu propia página <code>tunombre.bluenet</code> desde el botón <strong>+ Publicar</strong> y compártela automáticamente con los teléfonos que se conecten a tu red.</p>
              <p><a class="btn" href="https://inicio.bluenet">Ir a inicio.bluenet</a></p>
            </div>
            """.trimIndent(),
          cssContent = "",
          jsContent = "",
          authorNodeId = identity.nodeId,
          authorName = "Sistema BlueNet",
          updatedAt = now - 2_000L,
          version = 1,
          hopCount = 0,
          isLocal = true,
        )
      )
    }
  }

  suspend fun recordConnectedNode(
    nodeId: String,
    bluetoothAddress: String,
    displayName: String,
    publicKeyBase64: String,
    isVerified: Boolean,
    lastRssi: Int? = null,
  ) {
    val resolvedId = nodeId.ifBlank { "addr_${bluetoothAddress.replace(":", "")}" }
    val existing = dao.getNodeById(resolvedId)
    dao.upsertNode(
      NodeEntity(
        nodeId = resolvedId,
        bluetoothAddress = bluetoothAddress,
        displayName = displayName.ifBlank { bluetoothAddress },
        publicKeyBase64 = publicKeyBase64.ifBlank { existing?.publicKeyBase64.orEmpty() },
        lastSeenTimestamp = System.currentTimeMillis(),
        isVerified = isVerified || (existing?.isVerified == true),
        hopDistance = 1,
        lastRssi = lastRssi ?: existing?.lastRssi,
      )
    )
  }

  suspend fun publishPost(
    title: String,
    body: String,
    category: String,
    authorName: String,
    roomTag: String = "#general",
    isPrioritySos: Boolean = false,
    maxHops: Int = DEFAULT_MAX_HOPS,
    ttlMillis: Long = DEFAULT_TTL_MILLIS,
  ): PublicationEntity {
    val now = System.currentTimeMillis()
    val expiresAt = now + ttlMillis
    val id = UUID.randomUUID().toString()
    val normalizedRoom = normalizeRoomTag(if (isPrioritySos && roomTag == "#general") "#sos" else roomTag)
    val resolvedCategory = if (isPrioritySos) "SOS" else category.trim().ifBlank { "Aviso" }
    val effectiveHops = if (isPrioritySos) 6 else maxHops.coerceIn(2, 6)

    val payloadJson =
      JSONObject()
        .apply {
          put("id", id)
          put("title", title.trim())
          put("body", body.trim())
          put("category", resolvedCategory)
          put("roomTag", normalizedRoom)
          put("isPrioritySos", isPrioritySos)
          put("authorNodeId", identity.nodeId)
          put("authorName", authorName.trim())
          put("authorPublicKey", identity.publicKeyBase64)
          put("createdAt", now)
          put("expiresAt", expiresAt)
        }
        .toString()

    val sha256 = NodeIdentityManager.sha256Hex(payloadJson.toByteArray(StandardCharsets.UTF_8))
    val signature = identity.signText("$id|$sha256")

    val post =
      PublicationEntity(
        id = id,
        authorNodeId = identity.nodeId,
        authorName = authorName.trim(),
        title = title.trim(),
        body = body.trim(),
        category = resolvedCategory,
        createdAt = now,
        expiresAt = expiresAt,
        hopCount = 0,
        isLocal = true,
        signatureBase64 = signature,
        roomTag = normalizedRoom,
        isPrioritySos = isPrioritySos,
      )
    dao.upsertPublication(post)

    val meshPacket =
      MeshPacketEntity(
        packetId = "pub_$id",
        packetType = MeshPacketType.PUBLICATION,
        originNodeId = identity.nodeId,
        originName = authorName.trim(),
        hopCount = 0,
        maxHops = effectiveHops,
        createdAt = now,
        expiresAt = expiresAt,
        payloadJson = payloadJson,
        signatureBase64 = signature,
        sha256 = sha256,
        receivedAt = now,
      )
    dao.insertMeshPacket(meshPacket)
    pruneCache()
    return post
  }

  suspend fun deletePublication(id: String) {
    dao.deletePublicationById(id)
  }

  suspend fun deleteWebPage(domain: String): Boolean {
    val normalized = normalizeBlueNetDomain(domain)
    if (normalized in BUILTIN_DOMAINS) return false
    dao.deleteWebPageByDomain(normalized)
    return true
  }

  suspend fun publishWebPage(
    rawDomain: String,
    title: String,
    description: String,
    category: String,
    htmlContent: String,
    cssContent: String,
    jsContent: String,
    authorName: String,
    maxHops: Int = DEFAULT_MAX_HOPS,
  ): WebPageEntity {
    val domain = normalizeBlueNetDomain(rawDomain)
    val now = System.currentTimeMillis()
    val existing = dao.getWebPageByDomain(domain)
    val nextVersion = (existing?.version ?: 0) + 1
    val expiresAt = now + WEB_PAGE_TTL_MILLIS

    val payloadJson =
      JSONObject()
        .apply {
          put("domain", domain)
          put("title", title.trim())
          put("description", description.trim())
          put("category", category.trim().ifBlank { "Personal" })
          put("htmlContent", htmlContent)
          put("cssContent", cssContent)
          put("jsContent", jsContent)
          put("authorNodeId", identity.nodeId)
          put("authorName", authorName.trim())
          put("authorPublicKey", identity.publicKeyBase64)
          put("updatedAt", now)
          put("version", nextVersion)
        }
        .toString()

    val sha256 = NodeIdentityManager.sha256Hex(payloadJson.toByteArray(StandardCharsets.UTF_8))
    val packetId = "web_${domain}_v${nextVersion}_$now"
    val signature = identity.signText("$packetId|$sha256")

    val page =
      WebPageEntity(
        domain = domain,
        title = title.trim(),
        description = description.trim(),
        category = category.trim().ifBlank { "Personal" },
        htmlContent = htmlContent,
        cssContent = cssContent,
        jsContent = jsContent,
        authorNodeId = identity.nodeId,
        authorName = authorName.trim(),
        updatedAt = now,
        version = nextVersion,
        hopCount = 0,
        isLocal = true,
        signatureBase64 = signature,
      )
    dao.upsertWebPage(page)

    dao.insertMeshPacket(
      MeshPacketEntity(
        packetId = packetId,
        packetType = MeshPacketType.WEB_PAGE,
        originNodeId = identity.nodeId,
        originName = authorName.trim(),
        hopCount = 0,
        maxHops = maxHops.coerceIn(2, 6),
        createdAt = now,
        expiresAt = expiresAt,
        payloadJson = payloadJson,
        signatureBase64 = signature,
        sha256 = sha256,
        receivedAt = now,
      )
    )
    pruneCache()
    return page
  }

  suspend fun getWebPage(domain: String): WebPageEntity? =
    dao.getWebPageByDomain(normalizeBlueNetDomain(domain))

  suspend fun buildLocalInventoryPacketIds(): List<String> {
    val now = System.currentTimeMillis()
    dao.deleteExpiredPackets(now)
    return dao.getActivePacketIds(now)
  }

  suspend fun computeMissingPacketsForRemote(
    remotePacketIds: Set<String>,
    sinceTimestamp: Long = 0L,
  ): List<MeshWirePacket> {
    val now = System.currentTimeMillis()
    dao.deleteExpiredPackets(now)
    // Always fetch sinceTimestamp delta, or full fallback if sinceTimestamp == 0
    val candidates = dao.getRelayablePacketsSince(now, sinceTimestamp = sinceTimestamp, limit = 120)
    return candidates
      .filter { it.packetId !in remotePacketIds && it.hopCount < it.maxHops }
      .take(40)
      .map { entity ->
        MeshWirePacket(
          packetId = entity.packetId,
          packetType = entity.packetType,
          originNodeId = entity.originNodeId,
          originName = entity.originName,
          targetNodeId = entity.targetNodeId,
          hopCount = entity.hopCount,
          maxHops = entity.maxHops,
          createdAt = entity.createdAt,
          expiresAt = entity.expiresAt,
          payloadJson = entity.payloadJson,
          signatureBase64 = entity.signatureBase64,
          sha256 = entity.sha256,
        )
      }
  }

  suspend fun ingestIncomingMeshPackets(packets: List<MeshWirePacket>): MeshIngestResult {
    val now = System.currentTimeMillis()
    var acceptedCount = 0
    val sosAlerts = mutableListOf<PublicationEntity>()
    for (wp in packets) {
      if (wp.packetId.isBlank() || wp.expiresAt <= now) continue
      if (wp.hopCount < 0 || wp.hopCount >= wp.maxHops) continue
      if (wp.payloadJson.length > MAX_MESH_PAYLOAD_CHARS) continue

      val computedSha =
        NodeIdentityManager.sha256Hex(wp.payloadJson.toByteArray(StandardCharsets.UTF_8))
      if (!computedSha.equals(wp.sha256, ignoreCase = true)) continue

      val payload = runCatching { JSONObject(wp.payloadJson) }.getOrNull() ?: continue
      val authorPubKey = payload.optString("authorPublicKey", "")
      if (authorPubKey.isNotBlank() && wp.signatureBase64.isNotBlank()) {
        val derivedId = NodeIdentityManager.deriveNodeIdFromPublicKeyBase64(authorPubKey)
        if (derivedId != wp.originNodeId) continue
        val signedId =
          when (wp.packetType) {
            MeshPacketType.PUBLICATION -> payload.optString("id", "")
            else -> wp.packetId
          }
        val sigOk =
          NodeIdentityManager.verifySignature(
            publicKeyBase64 = authorPubKey,
            payload = "$signedId|${wp.sha256}".toByteArray(StandardCharsets.UTF_8),
            signatureBase64 = wp.signatureBase64,
          )
        if (!sigOk) continue
      }

      val nextHopCount = wp.hopCount + 1
      val entity =
        MeshPacketEntity(
          packetId = wp.packetId,
          packetType = wp.packetType,
          originNodeId = wp.originNodeId,
          originName = wp.originName,
          targetNodeId = wp.targetNodeId,
          hopCount = nextHopCount,
          maxHops = wp.maxHops,
          createdAt = wp.createdAt,
          expiresAt = wp.expiresAt,
          payloadJson = wp.payloadJson,
          signatureBase64 = wp.signatureBase64,
          sha256 = wp.sha256,
          receivedAt = now,
        )
      val insertedRowId = dao.insertMeshPacket(entity)
      if (insertedRowId == -1L) continue // Duplicate packet ignored

      acceptedCount++
      when (wp.packetType) {
        MeshPacketType.PUBLICATION -> {
          val id = payload.optString("id")
          if (id.isNotBlank()) {
            val isSos = payload.optBoolean("isPrioritySos", false)
            val pub =
              PublicationEntity(
                id = id,
                authorNodeId = payload.optString("authorNodeId", wp.originNodeId),
                authorName = payload.optString("authorName", wp.originName),
                title = payload.optString("title", "Aviso BlueNet"),
                body = payload.optString("body", ""),
                category = payload.optString("category", "Aviso"),
                createdAt = payload.optLong("createdAt", wp.createdAt),
                expiresAt = payload.optLong("expiresAt", wp.expiresAt),
                hopCount = nextHopCount,
                isLocal = false,
                signatureBase64 = wp.signatureBase64,
                roomTag = normalizeRoomTag(payload.optString("roomTag", "#general")),
                isPrioritySos = isSos,
              )
            dao.upsertPublication(pub)
            if (isSos) sosAlerts.add(pub)
          }
        }
        MeshPacketType.WEB_PAGE -> {
          val domain = normalizeBlueNetDomain(payload.optString("domain", ""))
          val incomingVersion = payload.optInt("version", 1)
          val incomingUpdated = payload.optLong("updatedAt", wp.createdAt)
          val existing = dao.getWebPageByDomain(domain)
          if (
            existing == null ||
              incomingVersion > existing.version ||
              (incomingVersion == existing.version && incomingUpdated > existing.updatedAt)
          ) {
            dao.upsertWebPage(
              WebPageEntity(
                domain = domain,
                title = payload.optString("title", domain),
                description = payload.optString("description", ""),
                category = payload.optString("category", "Comunidad"),
                htmlContent = payload.optString("htmlContent", ""),
                cssContent = payload.optString("cssContent", ""),
                jsContent = payload.optString("jsContent", ""),
                authorNodeId = payload.optString("authorNodeId", wp.originNodeId),
                authorName = payload.optString("authorName", wp.originName),
                updatedAt = incomingUpdated,
                version = incomingVersion,
                hopCount = nextHopCount,
                isLocal = false,
                signatureBase64 = wp.signatureBase64,
              )
            )
          }
        }
      }
    }
    if (acceptedCount > 0) pruneCache()
    return MeshIngestResult(acceptedCount = acceptedCount, sosAlerts = sosAlerts)
  }

  suspend fun saveOrUpdateFileTransfer(transfer: FileTransferEntity) {
    dao.upsertFileTransfer(transfer)
  }

  suspend fun getFileTransfer(transferId: String): FileTransferEntity? =
    dao.getFileTransferById(transferId)

  suspend fun getPendingOutgoingTransfersForPeer(peerAddress: String): List<FileTransferEntity> =
    dao.getPendingOutgoingTransfersForPeer(peerAddress)

  suspend fun getCompletedTransferBySha256(sha256: String): FileTransferEntity? =
    dao.getCompletedTransferBySha256(sha256)

  suspend fun pruneCache() {
    dao.deleteExpiredPackets(System.currentTimeMillis())
    dao.trimPacketsToLimit(MAX_MESH_PACKETS)
  }

  suspend fun clearMeshCache() {
    dao.clearMeshPackets()
  }

  companion object {
    const val DOMAIN_INICIO = "inicio.bluenet"
    const val DOMAIN_GUIA = "guia.bluenet"
    const val DOMAIN_COMUNIDAD = "comunidad.bluenet"
    val BUILTIN_DOMAINS = setOf(DOMAIN_INICIO, DOMAIN_GUIA, DOMAIN_COMUNIDAD)
    const val DEFAULT_MAX_HOPS = 4
    const val DEFAULT_TTL_MILLIS = 72L * 60L * 60L * 1000L
    const val WEB_PAGE_TTL_MILLIS = 7L * 24L * 60L * 60L * 1000L
    const val MAX_MESH_PACKETS = 250
    private const val MAX_MESH_PAYLOAD_CHARS = 180 * 1024

    fun normalizeRoomTag(raw: String): String {
      val cleaned = raw.trim().lowercase().replace(Regex("[^a-z0-9_#-]"), "")
      val withoutHash = cleaned.trimStart('#').take(24)
      return if (withoutHash.isBlank()) "#general" else "#$withoutHash"
    }

    fun normalizeBlueNetDomain(raw: String): String {
      val cleaned =
        raw.trim()
          .lowercase()
          .removePrefix("https://")
          .removePrefix("http://")
          .substringBefore("/")
          .replace(Regex("[^a-z0-9.-]"), "")
      val base = cleaned.removeSuffix(".bluenet").trim('.')
      val safeBase = base.ifBlank { "mi-sitio" }.take(32)
      return "$safeBase.bluenet"
    }
  }
}
