package com.example.bluenet

import com.example.data.local.BlueNetDao
import com.example.data.local.FileTransferStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SearchResultKind {
  WEB_PAGE,
  PUBLICATION,
  FILE,
  NODE,
}

enum class SearchAvailability {
  LOCAL,
  KNOWN_NODE,
  UNREACHABLE,
}

data class BlueSearchResult(
  val id: String,
  val kind: SearchResultKind,
  val title: String,
  val subtitle: String,
  val availability: SearchAvailability,
  val availabilityLabel: String,
  val targetRef: String,
  val timestamp: Long,
)

class BlueSearchEngine(private val dao: BlueNetDao) {

  suspend fun search(
    rawQuery: String,
    connectedAddresses: Set<String>,
  ): List<BlueSearchResult> =
    withContext(Dispatchers.IO) {
      val query = rawQuery.trim()
      if (query.isEmpty()) return@withContext emptyList()

      val results = mutableListOf<BlueSearchResult>()

      dao.searchWebPages(query).forEach { page ->
        results.add(
          BlueSearchResult(
            id = "web_${page.domain}",
            kind = SearchResultKind.WEB_PAGE,
            title = "${page.title} (${page.domain})",
            subtitle =
              page.description.ifBlank { "Página BlueWeb de ${page.authorName}" },
            availability = SearchAvailability.LOCAL,
            availabilityLabel =
              if (page.isLocal) "Disponible localmente"
              else "En caché local (${page.hopCount} salto(s))",
            targetRef = page.domain,
            timestamp = page.updatedAt,
          )
        )
      }

      dao.searchPublications(query).forEach { post ->
        results.add(
          BlueSearchResult(
            id = "post_${post.id}",
            kind = SearchResultKind.PUBLICATION,
            title = post.title,
            subtitle = "${post.category} • ${post.authorName}: ${post.body.take(80)}",
            availability = SearchAvailability.LOCAL,
            availabilityLabel =
              if (post.isLocal) "Publicación local"
              else "Sincronizada (${post.hopCount} salto(s))",
            targetRef = post.id,
            timestamp = post.createdAt,
          )
        )
      }

      dao.searchFileTransfers(query).forEach { transfer ->
        val isCompleted = transfer.status == FileTransferStatus.COMPLETED
        val peerOnline = transfer.peerAddress in connectedAddresses
        val availability =
          when {
            isCompleted -> SearchAvailability.LOCAL
            peerOnline -> SearchAvailability.KNOWN_NODE
            else -> SearchAvailability.UNREACHABLE
          }
        val label =
          when {
            isCompleted -> "Archivo en este teléfono"
            peerOnline -> "Transferible desde ${transfer.peerName}"
            else -> "Nodo temporalmente inaccesible"
          }
        results.add(
          BlueSearchResult(
            id = "file_${transfer.transferId}",
            kind = SearchResultKind.FILE,
            title = transfer.fileName,
            subtitle = "Compartido con ${transfer.peerName} (${transfer.status})",
            availability = availability,
            availabilityLabel = label,
            targetRef = transfer.peerAddress,
            timestamp = transfer.updatedAt,
          )
        )
      }

      dao.searchNodes(query).forEach { node ->
        val online = node.bluetoothAddress in connectedAddresses
        results.add(
          BlueSearchResult(
            id = "node_${node.nodeId}",
            kind = SearchResultKind.NODE,
            title = node.displayName,
            subtitle = "${node.bluetoothAddress} • ${if (node.isVerified) "NodeID verificado" else "Sin firma"}",
            availability =
              if (online) SearchAvailability.LOCAL else SearchAvailability.KNOWN_NODE,
            availabilityLabel =
              if (online) "Conectado ahora" else "Nodo conocido (desconectado)",
            targetRef = node.bluetoothAddress,
            timestamp = node.lastSeenTimestamp,
          )
        )
      }

      results.sortedWith(
        compareBy<BlueSearchResult> { it.availability.ordinal }.thenByDescending { it.timestamp }
      )
    }
}
