package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluenet.BlueNetMeshRepository
import com.example.bluenet.BlueSearchResult
import com.example.bluenet.SearchAvailability
import com.example.bluenet.SearchResultKind
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BluetoothChatManager
import com.example.bluetooth.RssiProximity
import com.example.data.local.NodeEntity
import com.example.data.local.PublicationEntity
import com.example.data.local.WebPageEntity
import com.example.security.NodeIdentityManager
import com.example.ui.BlueNetSubTab
import com.example.ui.components.formatLastSeen
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.StatusWaitingContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun BlueNetScreen(
  selectedSubTab: BlueNetSubTab,
  nodeShortFingerprint: String,
  activePeerSessions: List<ActivePeerUi>,
  nodes: List<NodeEntity>,
  publications: List<PublicationEntity>,
  webPages: List<WebPageEntity>,
  meshPacketCount: Int,
  currentBlueWebDomain: String,
  blueWebReloadNonce: Int,
  searchQuery: String,
  searchResults: List<BlueSearchResult>,
  meshRepository: BlueNetMeshRepository,
  onSelectSubTab: (BlueNetSubTab) -> Unit,
  onSyncMeshNow: () -> Unit,
  onPublishPost: (title: String, body: String, category: String) -> Unit,
  onDeletePost: (String) -> Unit,
  onNavigateBlueWeb: (String) -> Unit,
  onPublishWebPage:
    (
      domain: String,
      title: String,
      description: String,
      category: String,
      html: String,
      css: String,
      js: String,
    ) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onOpenSearchResult: (BlueSearchResult) -> Unit,
  onConnectNode: (address: String, name: String) -> Unit,
  onDisconnectPeer: (address: String) -> Unit,
  selectedRoomFilter: String = "Todas",
  availableRooms: List<String> = listOf("Todas", "#general", "#comunidad", "#soporte", "#sos"),
  onSelectRoomFilter: (String) -> Unit = {},
  onPublishPostInRoom:
    (title: String, body: String, category: String, roomTag: String, isSos: Boolean) -> Unit =
    { title, body, category, _, _ -> onPublishPost(title, body, category) },
  onSendQuickSos: (String) -> Unit = {},
  onDeleteWebPage: (String) -> Unit = {},
  onPickHtmlImageBase64: (onHtmlSnippetReady: (String) -> Unit) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showCreatePostDialog by remember { mutableStateOf(false) }
  var showSosDialog by remember { mutableStateOf(false) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .widthIn(max = 680.dp)
          .padding(horizontal = 20.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // BlueNet Header + Active Nodes Badge + Sync Button
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "BlueNet Mesh",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Nodo $nodeShortFingerprint • ${activePeerSessions.size}/${BluetoothChatManager.MAX_ACTIVE_PEERS} enlaces",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
          )
        }
        Button(
          onClick = onSyncMeshNow,
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlueContainer),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.testTag("bluenet_sync_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Sync,
            contentDescription = "Sincronizar red Mesh",
            tint = CyanAccent,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Sync", color = CyanAccent)
        }
      }

      // Sub-tab Pills
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        BlueNetSubTabChip(
          selected = selectedSubTab == BlueNetSubTab.POSTS,
          label = "Publicaciones",
          icon = Icons.Rounded.Campaign,
          onClick = { onSelectSubTab(BlueNetSubTab.POSTS) },
          testTag = "bluenet_tab_posts",
        )
        BlueNetSubTabChip(
          selected = selectedSubTab == BlueNetSubTab.BLUEWEB,
          label = "BlueWeb",
          icon = Icons.Rounded.Language,
          onClick = { onSelectSubTab(BlueNetSubTab.BLUEWEB) },
          testTag = "bluenet_tab_web",
        )
        BlueNetSubTabChip(
          selected = selectedSubTab == BlueNetSubTab.SEARCH,
          label = "BlueSearch",
          icon = Icons.Rounded.Search,
          onClick = { onSelectSubTab(BlueNetSubTab.SEARCH) },
          testTag = "bluenet_tab_search",
        )
        BlueNetSubTabChip(
          selected = selectedSubTab == BlueNetSubTab.NODES,
          label = "Nodos (${nodes.size})",
          icon = Icons.Rounded.Hub,
          onClick = { onSelectSubTab(BlueNetSubTab.NODES) },
          testTag = "bluenet_tab_nodes",
        )
      }

      when (selectedSubTab) {
        BlueNetSubTab.POSTS -> {
          PublicationsSubScreen(
            publications = publications,
            selectedRoomFilter = selectedRoomFilter,
            availableRooms = availableRooms,
            onSelectRoomFilter = onSelectRoomFilter,
            onOpenCreatePost = { showCreatePostDialog = true },
            onOpenSosDialog = { showSosDialog = true },
            onDeletePost = onDeletePost,
            modifier = Modifier.weight(1f),
          )
        }
        BlueNetSubTab.BLUEWEB -> {
          BlueWebSection(
            currentDomain = currentBlueWebDomain,
            reloadNonce = blueWebReloadNonce,
            webPages = webPages,
            meshRepository = meshRepository,
            onNavigateDomain = onNavigateBlueWeb,
            onPublishPage = onPublishWebPage,
            onDeletePage = onDeleteWebPage,
            onPickImageForHtml = onPickHtmlImageBase64,
            modifier = Modifier.weight(1f),
          )
        }
        BlueNetSubTab.SEARCH -> {
          BlueSearchSubScreen(
            query = searchQuery,
            results = searchResults,
            onQueryChange = onSearchQueryChange,
            onOpenResult = onOpenSearchResult,
            modifier = Modifier.weight(1f),
          )
        }
        BlueNetSubTab.NODES -> {
          NodesSubScreen(
            activePeerSessions = activePeerSessions,
            nodes = nodes,
            meshPacketCount = meshPacketCount,
            onConnectNode = onConnectNode,
            onDisconnectPeer = onDisconnectPeer,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }

  if (showCreatePostDialog) {
    CreatePostDialog(
      onDismiss = { showCreatePostDialog = false },
      onPublish = { title, body, category, roomTag, isSos ->
        onPublishPostInRoom(title, body, category, roomTag, isSos)
        showCreatePostDialog = false
      },
    )
  }

  if (showSosDialog) {
    SendSosDialog(
      onDismiss = { showSosDialog = false },
      onSendSos = { msg ->
        onSendQuickSos(msg)
        showSosDialog = false
      },
    )
  }
}

@Composable
private fun BlueNetSubTabChip(
  selected: Boolean,
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit,
  testTag: String,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    leadingIcon = {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
      )
    },
    label = { Text(label, style = MaterialTheme.typography.labelLarge) },
    colors =
      FilterChipDefaults.filterChipColors(
        selectedContainerColor = ElectricBlue,
        selectedLabelColor = Color.White,
        selectedLeadingIconColor = Color.White,
        containerColor = MidnightSurface,
        labelColor = TextSecondary,
        iconColor = ElectricBlueBright,
      ),
    modifier = Modifier.testTag(testTag),
  )
}

@Composable
private fun PublicationsSubScreen(
  publications: List<PublicationEntity>,
  selectedRoomFilter: String,
  availableRooms: List<String>,
  onSelectRoomFilter: (String) -> Unit,
  onOpenCreatePost: () -> Unit,
  onOpenSosDialog: () -> Unit,
  onDeletePost: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = onOpenCreatePost,
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1f).testTag("create_post_button"),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Publicar aviso")
      }
      Button(
        onClick = onOpenSosDialog,
        colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.testTag("sos_broadcast_button"),
      ) {
        Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("SOS", color = Color.White, fontWeight = FontWeight.Bold)
      }
    }

    // Community Rooms / Channels Filter Row
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      availableRooms.forEach { room ->
        val selected = room.equals(selectedRoomFilter, ignoreCase = true)
        FilterChip(
          selected = selected,
          onClick = { onSelectRoomFilter(room) },
          label = { Text(room, style = MaterialTheme.typography.labelMedium) },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = ElectricBlueContainer,
              selectedLabelColor = CyanAccent,
              containerColor = MidnightSurface,
              labelColor = TextSecondary,
            ),
        )
      }
    }

    if (publications.isEmpty()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Column(
          modifier = Modifier.padding(22.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text("Sin publicaciones aún", style = MaterialTheme.typography.titleMedium)
          Text(
            text =
              "Crea un aviso público sin internet o conéctate a otro nodo BlueNet para recibir sus publicaciones por Store-and-Forward.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("publications_list"),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(publications, key = { it.id }) { post ->
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color =
              if (post.isPrioritySos) StatusDisconnected.copy(alpha = 0.14f)
              else MidnightSurfaceHigh,
            border =
              BorderStroke(
                1.dp,
                if (post.isPrioritySos) StatusDisconnected.copy(alpha = 0.7f) else MidnightOutline,
              ),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color =
                      if (post.isPrioritySos) StatusDisconnected else ElectricBlueContainer,
                  ) {
                    Text(
                      text = if (post.isPrioritySos) "URGENTE • SOS" else post.category.uppercase(),
                      style = MaterialTheme.typography.labelSmall,
                      color = if (post.isPrioritySos) Color.White else CyanAccent,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                  }
                  Surface(shape = RoundedCornerShape(8.dp), color = MidnightSurface) {
                    Text(
                      text = post.roomTag,
                      style = MaterialTheme.typography.labelSmall,
                      color = ElectricBlueBright,
                      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                  }
                }
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text =
                      if (post.hopCount == 0) "Local" else "${post.hopCount} salto(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                  )
                  if (post.isLocal) {
                    IconButton(onClick = { onDeletePost(post.id) }) {
                      Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Eliminar publicación",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              }

              Text(
                text = post.title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
              )
              Text(
                text = post.body,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text =
                    "${post.authorName} • ${NodeIdentityManager.formatShortNodeId(post.authorNodeId)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = ElectricBlueBright,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Text(
                  text = formatLastSeen(post.createdAt),
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BlueSearchSubScreen(
  query: String,
  results: List<BlueSearchResult>,
  onQueryChange: (String) -> Unit,
  onOpenResult: (BlueSearchResult) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    OutlinedTextField(
      value = query,
      onValueChange = onQueryChange,
      singleLine = true,
      leadingIcon = {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = ElectricBlueBright)
      },
      placeholder = { Text("Buscar páginas, avisos, archivos o nodos…") },
      shape = RoundedCornerShape(16.dp),
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedContainerColor = MidnightSurface,
          unfocusedContainerColor = MidnightSurface,
          focusedBorderColor = ElectricBlue,
          unfocusedBorderColor = MidnightOutline,
        ),
      modifier = Modifier.fillMaxWidth().testTag("bluesearch_input"),
    )

    if (query.isBlank()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Text(
          text =
            "Escribe una palabra clave para buscar en páginas *.bluenet, publicaciones sincronizadas, archivos compartidos y nodos cercanos conocidos.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          modifier = Modifier.padding(18.dp),
        )
      }
    } else if (results.isEmpty()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Text(
          text = "Sin resultados locales o sincronizados para \"$query\".",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          modifier = Modifier.padding(18.dp),
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("bluesearch_results_list"),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(results, key = { it.id }) { item ->
          val (badgeBg, badgeFg) =
            when (item.availability) {
              SearchAvailability.LOCAL -> StatusConnectedContainer to StatusConnected
              SearchAvailability.KNOWN_NODE -> StatusWaitingContainer to StatusWaiting
              SearchAvailability.UNREACHABLE -> MidnightSurface to TextMuted
            }
          val icon =
            when (item.kind) {
              SearchResultKind.WEB_PAGE -> Icons.Rounded.Language
              SearchResultKind.PUBLICATION -> Icons.Rounded.Campaign
              SearchResultKind.FILE -> Icons.Rounded.Description
              SearchResultKind.NODE -> Icons.Rounded.Hub
            }
          Surface(
            onClick = { onOpenResult(item) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MidnightSurfaceHigh,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(40.dp).clip(CircleShape).background(ElectricBlueContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(icon, contentDescription = null, tint = ElectricBlueBright)
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                  text = item.title,
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = item.subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
                Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                  Text(
                    text = item.availabilityLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun NodesSubScreen(
  activePeerSessions: List<ActivePeerUi>,
  nodes: List<NodeEntity>,
  meshPacketCount: Int,
  onConnectNode: (address: String, name: String) -> Unit,
  onDisconnectPeer: (address: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeAddresses = remember(activePeerSessions) { activePeerSessions.map { it.address }.toSet() }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("bluenet_nodes_list"),
    contentPadding = PaddingValues(bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Row(
          modifier = Modifier.padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text("Caché Mesh Store-and-Forward", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "$meshPacketCount paquete(s) almacenados para retransmisión",
              style = MaterialTheme.typography.bodySmall,
              color = TextSecondary,
            )
          }
          Icon(Icons.Rounded.Hub, contentDescription = null, tint = CyanAccent)
        }
      }
    }

    if (activePeerSessions.isNotEmpty()) {
      item {
        Text(
          text = "Enlaces activos (${activePeerSessions.size}/${BluetoothChatManager.MAX_ACTIVE_PEERS})",
          style = MaterialTheme.typography.titleMedium,
          color = StatusConnected,
        )
      }
      items(activePeerSessions, key = { "active_${it.address}" }) { peer ->
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = StatusConnectedContainer.copy(alpha = 0.65f),
          border = BorderStroke(1.dp, StatusConnected.copy(alpha = 0.5f)),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(peer.name, style = MaterialTheme.typography.titleSmall, color = Color.White)
              Text(
                text =
                  if (peer.nodeId.isNotBlank()) NodeIdentityManager.formatShortNodeId(peer.nodeId)
                  else peer.address,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (peer.isEncrypted) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Icon(
                      Icons.Rounded.Lock,
                      contentDescription = null,
                      tint = CyanAccent,
                      modifier = Modifier.size(13.dp),
                    )
                    Text("AES-256-GCM", style = MaterialTheme.typography.labelSmall, color = CyanAccent)
                  }
                }
                if (peer.isVerified) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                  ) {
                    Icon(
                      Icons.Rounded.VerifiedUser,
                      contentDescription = null,
                      tint = StatusConnected,
                      modifier = Modifier.size(13.dp),
                    )
                    Text("Verificado", style = MaterialTheme.typography.labelSmall, color = StatusConnected)
                  }
                }
              }
              val telemetryParts = buildList {
                RssiProximity.fromRssi(peer.rssi)?.let { prox ->
                  add("${prox.label} (${peer.rssi} dBm)")
                }
                peer.rttMs?.let { add("RTT ${it}ms") }
                add("Bloque ${peer.adaptiveChunkBytes / 1024}KB")
              }
              if (telemetryParts.isNotEmpty()) {
                Text(
                  text = telemetryParts.joinToString(" • "),
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                )
              }
            }
            IconButton(onClick = { onDisconnectPeer(peer.address) }) {
              Icon(
                imageVector = Icons.Rounded.LinkOff,
                contentDescription = "Desconectar nodo",
                tint = StatusDisconnected,
              )
            }
          }
        }
      }
    }

    item {
      Text(
        text = "Registro de nodos conocidos",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    if (nodes.isEmpty()) {
      item {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurface,
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Text(
            text = "Aún no se han registrado nodos BlueNet. Conéctate a otro teléfono desde Inicio para verificar su NodeID.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.padding(16.dp),
          )
        }
      }
    } else {
      items(nodes, key = { it.nodeId }) { node ->
        val online = node.bluetoothAddress in activeAddresses
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = MidnightSurfaceHigh,
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(node.displayName, style = MaterialTheme.typography.titleSmall)
              Text(
                text =
                  "${NodeIdentityManager.formatShortNodeId(node.nodeId)} • ${node.bluetoothAddress}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
              val rssiTier = RssiProximity.fromRssi(node.lastRssi)
              Text(
                text =
                  buildString {
                    append(
                      if (online) "Conectado ahora"
                      else "Visto: ${formatLastSeen(node.lastSeenTimestamp)}"
                    )
                    if (rssiTier != null && node.lastRssi != null) {
                      append(" • ${rssiTier.label} (${node.lastRssi} dBm)")
                    }
                  },
                style = MaterialTheme.typography.bodySmall,
                color = if (online) StatusConnected else TextMuted,
              )
            }
            if (!online) {
              OutlinedButton(
                onClick = { onConnectNode(node.bluetoothAddress, node.displayName) },
                border = BorderStroke(1.dp, ElectricBlueBright),
                shape = RoundedCornerShape(12.dp),
              ) {
                Text("Conectar", color = ElectricBlueBright)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CreatePostDialog(
  onDismiss: () -> Unit,
  onPublish: (title: String, body: String, category: String, roomTag: String, isSos: Boolean) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var body by remember { mutableStateOf("") }
  var category by remember { mutableStateOf("Aviso") }
  var roomTag by remember { mutableStateOf("#general") }
  val categories = listOf("Aviso", "Noticia", "Comunidad", "Ayuda")
  val quickRooms = listOf("#general", "#comunidad", "#soporte")

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = { Text("Nueva publicación BlueNet") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          categories.forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = { category = cat },
              label = { Text(cat) },
            )
          }
        }
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          quickRooms.forEach { r ->
            FilterChip(
              selected = roomTag == r,
              onClick = { roomTag = r },
              label = { Text(r) },
            )
          }
        }
        OutlinedTextField(
          value = roomTag,
          onValueChange = { if (it.length <= 24) roomTag = it },
          label = { Text("Canal / Sala (#nombre)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("post_room_input"),
        )
        OutlinedTextField(
          value = title,
          onValueChange = { if (it.length <= 60) title = it },
          label = { Text("Título") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("post_title_input"),
        )
        OutlinedTextField(
          value = body,
          onValueChange = { if (it.length <= 500) body = it },
          label = { Text("Mensaje público") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("post_body_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (title.isNotBlank() && body.isNotBlank()) {
            onPublish(title, body, category, roomTag, false)
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        modifier = Modifier.testTag("publish_post_confirm_button"),
      ) {
        Text("Publicar", color = Color.White)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}

@Composable
private fun SendSosDialog(
  onDismiss: () -> Unit,
  onSendSos: (String) -> Unit,
) {
  var message by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    icon = {
      Icon(
        imageVector = Icons.Rounded.WarningAmber,
        contentDescription = null,
        tint = StatusDisconnected,
        modifier = Modifier.size(30.dp),
      )
    },
    title = { Text("Difusión de emergencia SOS") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Se publicará en #sos con prioridad alta y hasta 6 saltos Mesh Bluetooth hacia dispositivos cercanos.",
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = message,
          onValueChange = { if (it.length <= 280) message = it },
          label = { Text("Describe la emergencia y ubicación") },
          minLines = 3,
          maxLines = 5,
          modifier = Modifier.fillMaxWidth().testTag("sos_message_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { if (message.isNotBlank()) onSendSos(message) },
        colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
        modifier = Modifier.testTag("sos_confirm_button"),
      ) {
        Text("Enviar SOS", color = Color.White, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}
