package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothDeviceUi
import com.example.bluetooth.ConnectionState
import com.example.bluetooth.ReconnectStatus
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.ui.components.BlueChatAvatar
import com.example.ui.components.BlueChatLogoMark
import com.example.ui.components.ConversationItemCard
import com.example.ui.components.DeviceListItemCard
import com.example.ui.components.ReconnectStatusBanner
import com.example.ui.designsystem.BlueCollapsibleSection
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueEmptyState
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.designsystem.BlueStatusChip
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.ElectricBlueDeep
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusDisconnectedContainer
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.StatusWaitingContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Radically simplified, serene Chats home screen.
 * Keeps only messaging, quick Bluetooth connect (Buscar / Esperar),
 * active Queue Mode notice, and collapsible paired devices — every other
 * capability lives calmly in Mapa, Llamar, or Todo.
 */
@Composable
fun HomeScreen(
  userName: String,
  profileAvatarPath: String?,
  profileColorIndex: Int,
  availability: BluetoothAvailability,
  connectionState: ConnectionState,
  reconnectStatus: ReconnectStatus?,
  isDiscovering: Boolean,
  pairedDevices: List<BluetoothDeviceUi>,
  discoveredDevices: List<BluetoothDeviceUi>,
  conversations: List<ConversationEntity>,
  contacts: List<ContactEntity>,
  queuedMessagesCount: Int = 0,
  onFlushAllQueued: () -> Unit = {},
  onOpenProfile: () -> Unit,
  onRequestPermissions: () -> Unit,
  onEnableBluetooth: () -> Unit,
  onStartDiscovery: () -> Unit,
  onStopDiscovery: () -> Unit,
  onStartWaiting: () -> Unit,
  onStopWaiting: () -> Unit,
  onConnectDevice: (BluetoothDeviceUi) -> Unit,
  onSaveDeviceAsContact: (BluetoothDeviceUi) -> Unit,
  onRetryReconnectNow: (address: String, name: String) -> Unit,
  onCancelAutoReconnect: () -> Unit,
  onOpenChat: (address: String, name: String) -> Unit,
  onDisconnect: () -> Unit,
  onDeleteConversation: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pairedDevicesExpanded by remember { mutableStateOf(false) }
  val contactsByAddress = remember(contacts) { contacts.associateBy { it.address } }

  val statusLabel =
    when {
      connectionState is ConnectionState.Connected -> "Conectado"
      connectionState is ConnectionState.Listening -> "Esperando"
      connectionState is ConnectionState.Connecting -> "Conectando"
      isDiscovering -> "Buscando"
      availability == BluetoothAvailability.READY -> "Listo"
      availability == BluetoothAvailability.DISABLED -> "BT apagado"
      availability == BluetoothAvailability.MISSING_PERMISSIONS -> "Permiso"
      else -> "Sin BT"
    }
  val statusColor =
    when {
      connectionState is ConnectionState.Connected -> StatusConnected
      connectionState is ConnectionState.Listening || isDiscovering -> StatusWaiting
      availability == BluetoothAvailability.READY -> CyanAccent
      else -> StatusDisconnected
    }

  BlueScreenShell(modifier = modifier) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("home_lazy_list"),
      contentPadding =
        PaddingValues(
          horizontal = BlueDesignTokens.ScreenPaddingHorizontal,
          vertical = 14.dp,
        ),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // 1. Whisper-quiet Single Header: Logo + Chats + Status dot + Avatar
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          BlueChatLogoMark(size = 36.dp)
          Spacer(modifier = Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Chats",
              style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
              color = TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = userName,
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BlueStatusChip(label = statusLabel, accentColor = statusColor)
          Spacer(modifier = Modifier.width(4.dp))
          Box(
            modifier =
              Modifier.size(BlueDesignTokens.MinTouchTarget)
                .clip(CircleShape)
                .clickable(onClick = onOpenProfile)
                .testTag("user_name_card"),
            contentAlignment = Alignment.Center,
          ) {
            BlueChatAvatar(
              name = userName,
              avatarPath = profileAvatarPath,
              colorIndex = profileColorIndex,
              size = 34.dp,
            )
          }
        }
      }

      // 2. Clean Side-by-Side Connect Controls (Buscar / Esperar)
      item {
        val isReady = availability == BluetoothAvailability.READY
        val isListening = connectionState is ConnectionState.Listening
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = { if (isDiscovering) onStopDiscovery() else onStartDiscovery() },
            enabled = isReady,
            shape = RoundedCornerShape(14.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = if (isDiscovering) ElectricBlueDeep else ElectricBlue,
                contentColor = Color.White,
                disabledContainerColor = MidnightSurfaceHigh,
                disabledContentColor = TextMuted,
              ),
            modifier = Modifier.weight(1f).height(48.dp).testTag("search_devices_button"),
          ) {
            if (isDiscovering) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = Color.White,
                strokeWidth = 2.dp,
              )
              Spacer(Modifier.width(8.dp))
              Text("Detener", maxLines = 1)
            } else {
              Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Buscar", maxLines = 1)
            }
          }

          OutlinedButton(
            onClick = { if (isListening) onStopWaiting() else onStartWaiting() },
            enabled = isReady,
            shape = RoundedCornerShape(14.dp),
            border =
              BorderStroke(
                1.dp,
                when {
                  !isReady -> MidnightOutline
                  isListening -> StatusWaiting
                  else -> ElectricBlueBright.copy(alpha = 0.45f)
                },
              ),
            colors =
              ButtonDefaults.outlinedButtonColors(
                containerColor = if (isListening) StatusWaitingContainer.copy(alpha = 0.65f) else MidnightSurface,
                contentColor = if (isListening) StatusWaiting else ElectricBlueBright,
                disabledContentColor = TextMuted,
              ),
            modifier = Modifier.weight(1f).height(48.dp).testTag("wait_connection_button"),
          ) {
            Icon(
              imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Sensors,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (isListening) "Cancelar" else "Esperar", maxLines = 1)
          }
        }
      }

      // 3. Bluetooth Alert (only when action needed)
      if (availability != BluetoothAvailability.READY) {
        item {
          MinimalBluetoothBanner(
            availability = availability,
            onRequestPermissions = onRequestPermissions,
            onEnableBluetooth = onEnableBluetooth,
          )
        }
      }

      // 4. Modo Cola Banner (only when messages are waiting to auto-send)
      if (queuedMessagesCount > 0) {
        item {
          Surface(
            onClick = onFlushAllQueued,
            shape = BlueDesignTokens.TileShape,
            color = StatusWaiting.copy(alpha = 0.12f),
            border = BorderStroke(BlueDesignTokens.HairlineBorder, StatusWaiting.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth().testTag("home_queue_chip"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                Icons.Rounded.ScheduleSend,
                contentDescription = null,
                tint = StatusWaiting,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "$queuedMessagesCount en cola • envío automático al conectar",
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }

      // 5. Transient Connection / Reconnect Banners
      if (reconnectStatus != null) {
        item {
          ReconnectStatusBanner(
            reconnectStatus = reconnectStatus,
            onRetryNow = {
              val addr = reconnectStatus.peerAddress ?: return@ReconnectStatusBanner
              onRetryReconnectNow(addr, reconnectStatus.peerName ?: addr)
            },
            onCancel = onCancelAutoReconnect,
          )
        }
      }

      item {
        AnimatedVisibility(
          visible = connectionState !is ConnectionState.Disconnected,
          enter = fadeIn() + expandVertically(),
          exit = fadeOut() + shrinkVertically(),
        ) {
          when (connectionState) {
            is ConnectionState.Connected -> {
              val contactName =
                contactsByAddress[connectionState.peerAddress]?.displayName
                  ?: connectionState.peerName
              ActiveSessionRow(
                peerName = contactName,
                onOpenChat = { onOpenChat(connectionState.peerAddress, contactName) },
                onDisconnect = onDisconnect,
              )
            }
            is ConnectionState.Listening -> {
              StatusBannerRow(
                text = "Esperando conexión entrante…",
                accent = StatusWaiting,
                onClose = onStopWaiting,
                closeDesc = stringResource(R.string.btn_stop_waiting),
              )
            }
            is ConnectionState.Connecting -> {
              StatusBannerRow(
                text = "Conectando con ${connectionState.peerName}…",
                accent = ElectricBlueBright,
                onClose = onDisconnect,
                closeDesc = "Cancelar conexión",
              )
            }
            is ConnectionState.Disconnected -> Unit
          }
        }
      }

      // 6. Nearby Discovered Devices (only while discovering or found)
      if (discoveredDevices.isNotEmpty() || isDiscovering) {
        item {
          BlueSectionHeader(
            title = stringResource(R.string.section_discovered_devices),
            count = discoveredDevices.size,
          )
        }
        if (discoveredDevices.isEmpty() && isDiscovering) {
          item {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = BlueDesignTokens.TileShape,
              color = MidnightSurface,
              border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  color = ElectricBlueBright,
                  strokeWidth = 2.dp,
                )
                Text(
                  text = "Buscando teléfonos cercanos…",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }
            }
          }
        } else {
          items(discoveredDevices, key = { "disc_${it.address}" }) { device ->
            val isConnectedToThis =
              connectionState is ConnectionState.Connected &&
                connectionState.peerAddress == device.address
            val isConnectingToThis =
              connectionState is ConnectionState.Connecting &&
                connectionState.peerAddress == device.address
            DeviceListItemCard(
              device = device,
              isConnectedToThis = isConnectedToThis,
              isConnectingToThis = isConnectingToThis,
              isSavedAsContact = device.address in contactsByAddress,
              onClick = {
                if (isConnectedToThis) {
                  val name =
                    contactsByAddress[device.address]?.displayName ?: connectionState.peerName
                  onOpenChat(device.address, name)
                } else {
                  onConnectDevice(device)
                }
              },
              onSaveContact = { onSaveDeviceAsContact(device) },
            )
          }
        }
      }

      // 7. Conversations (Front & Center, generous breathing room)
      item {
        BlueSectionHeader(
          title = "Conversaciones",
          count = conversations.size,
        )
      }
      if (conversations.isEmpty()) {
        item {
          BlueEmptyState(
            icon = Icons.AutoMirrored.Rounded.Chat,
            title = "Sin mensajes todavía",
            message = "Pulsa Buscar para conectar con otro celular y empezar a chatear sin internet.",
          )
        }
      } else {
        items(conversations, key = { "conv_${it.peerAddress}" }) { conversation ->
          val isConnected =
            connectionState is ConnectionState.Connected &&
              connectionState.peerAddress == conversation.peerAddress
          val contact = contactsByAddress[conversation.peerAddress]
          ConversationItemCard(
            conversation = conversation,
            contact = contact,
            isConnected = isConnected,
            onClick = {
              onOpenChat(
                conversation.peerAddress,
                contact?.displayName ?: conversation.peerName,
              )
            },
            onDelete = { onDeleteConversation(conversation.peerAddress) },
          )
        }
      }

      // 8. Paired devices collapsed softly below chats
      item {
        BlueCollapsibleSection(
          title = stringResource(R.string.section_paired_devices),
          count = pairedDevices.size,
          summary =
            if (pairedDevices.isEmpty()) "Sin dispositivos vinculados"
            else "${pairedDevices.size} vinculado(s)",
          expanded = pairedDevicesExpanded,
          onToggle = { pairedDevicesExpanded = !pairedDevicesExpanded },
          headerTestTag = "home_paired_devices_toggle",
        ) {
          if (pairedDevices.isEmpty()) {
            Text(
              text = stringResource(R.string.empty_devices_hint),
              style = MaterialTheme.typography.bodySmall,
              color = TextSecondary,
            )
          } else {
            pairedDevices.forEach { device ->
              val isConnectedToThis =
                connectionState is ConnectionState.Connected &&
                  connectionState.peerAddress == device.address
              val isConnectingToThis =
                connectionState is ConnectionState.Connecting &&
                  connectionState.peerAddress == device.address
              DeviceListItemCard(
                device = device,
                isConnectedToThis = isConnectedToThis,
                isConnectingToThis = isConnectingToThis,
                isSavedAsContact = device.address in contactsByAddress,
                onClick = {
                  if (isConnectedToThis) {
                    val name =
                      contactsByAddress[device.address]?.displayName ?: connectionState.peerName
                    onOpenChat(device.address, name)
                  } else {
                    onConnectDevice(device)
                  }
                },
                onSaveContact = { onSaveDeviceAsContact(device) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MinimalBluetoothBanner(
  availability: BluetoothAvailability,
  onRequestPermissions: () -> Unit,
  onEnableBluetooth: () -> Unit,
) {
  val (title, buttonLabel, action) =
    when (availability) {
      BluetoothAvailability.MISSING_PERMISSIONS ->
        Triple("Permiso de Bluetooth necesario", stringResource(R.string.grant_permissions), onRequestPermissions)
      BluetoothAvailability.DISABLED ->
        Triple("Bluetooth desactivado", stringResource(R.string.enable_bluetooth), onEnableBluetooth)
      BluetoothAvailability.UNAVAILABLE ->
        Triple("Bluetooth no disponible en este equipo", null, {})
      BluetoothAvailability.READY -> return
    }

  Surface(
    shape = BlueDesignTokens.TileShape,
    color = StatusDisconnectedContainer.copy(alpha = 0.55f),
    border = BorderStroke(BlueDesignTokens.HairlineBorder, StatusDisconnected.copy(alpha = 0.4f)),
    modifier = Modifier.fillMaxWidth().testTag("bluetooth_requirement_card"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = StatusDisconnected, modifier = Modifier.size(18.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.bodySmall,
        color = TextPrimary,
        modifier = Modifier.weight(1f),
      )
      if (buttonLabel != null) {
        TextButton(onClick = action, modifier = Modifier.testTag("fix_bluetooth_button")) {
          Text(buttonLabel, color = ElectricBlueBright)
        }
      }
    }
  }
}

@Composable
private fun ActiveSessionRow(
  peerName: String,
  onOpenChat: () -> Unit,
  onDisconnect: () -> Unit,
) {
  Surface(
    shape = BlueDesignTokens.TileShape,
    color = StatusConnectedContainer.copy(alpha = 0.65f),
    border = BorderStroke(BlueDesignTokens.HairlineBorder, StatusConnected.copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth().testTag("active_connection_card"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Conectado a $peerName", style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Listo para chatear, llamar o enviar archivos", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
      }
      Button(
        onClick = onOpenChat,
        colors = ButtonDefaults.buttonColors(containerColor = StatusConnected),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.testTag("open_active_chat_button"),
      ) {
        Text("Abrir", color = Color.Black, fontWeight = FontWeight.Bold)
      }
      IconButton(onClick = onDisconnect) {
        Icon(Icons.Rounded.Close, contentDescription = "Desconectar", tint = TextSecondary)
      }
    }
  }
}

@Composable
private fun StatusBannerRow(
  text: String,
  accent: Color,
  onClose: () -> Unit,
  closeDesc: String,
) {
  Surface(
    shape = BlueDesignTokens.TileShape,
    color = ElectricBlueContainer.copy(alpha = 0.5f),
    border = BorderStroke(BlueDesignTokens.HairlineBorder, accent.copy(alpha = 0.4f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(modifier = Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
      Spacer(Modifier.width(12.dp))
      Text(text = text, style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
      IconButton(onClick = onClose) {
        Icon(Icons.Rounded.Close, contentDescription = closeDesc, tint = accent)
      }
    }
  }
}
