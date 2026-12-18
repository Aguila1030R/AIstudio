package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HowToReg
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.BluetoothDeviceUi
import com.example.bluetooth.ConnectionState
import com.example.bluetooth.ReconnectStatus
import com.example.bluetooth.RssiProximity
import com.example.data.local.AvatarStorage
import com.example.data.local.ContactEntity
import com.example.data.local.ConversationEntity
import com.example.data.repository.LastBluetoothRole
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.ElectricBlueDeep
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.MidnightSurfaceHighest
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusConnectedContainer
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusDisconnectedContainer
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.StatusWaitingContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val AvatarColorPalette =
  listOf(
    ElectricBlue to ElectricBlueDeep,
    Color(0xFF0284C7) to Color(0xFF0369A1),
    Color(0xFF059669) to Color(0xFF047857),
    Color(0xFF4F46E5) to Color(0xFF3730A3),
    Color(0xFF0D9488) to Color(0xFF0F766E),
    Color(0xFFD97706) to Color(0xFFB45309),
  )

@Composable
fun BlueChatLogoMark(modifier: Modifier = Modifier, size: Dp = 44.dp) {
  val corner = if (size <= 40.dp) 12.dp else 14.dp
  Box(
    modifier =
      modifier
        .size(size)
        .clip(RoundedCornerShape(corner))
        .background(Brush.linearGradient(colors = listOf(ElectricBlue, ElectricBlueDeep)))
        .border(1.dp, CyanAccent.copy(alpha = 0.45f), RoundedCornerShape(corner)),
    contentAlignment = Alignment.Center,
  ) {
    Image(
      painter = painterResource(id = R.drawable.bluechat_icon_fg_1797469474246),
      contentDescription = "Logotipo BlueChat",
      modifier = Modifier.fillMaxSize(),
      contentScale = ContentScale.Crop,
    )
  }
}

@Composable
fun BlueChatAvatar(
  name: String,
  avatarPath: String?,
  colorIndex: Int = 0,
  size: Dp = 46.dp,
  showOnlineDot: Boolean = false,
  isOnline: Boolean = false,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember(avatarPath) { mutableStateOf<ImageBitmap?>(null) }
  LaunchedEffect(avatarPath) { bitmap = AvatarStorage.loadAvatarBitmap(avatarPath) }

  val paletteIndex = ((colorIndex % AvatarColorPalette.size) + AvatarColorPalette.size) % AvatarColorPalette.size
  val (startColor, endColor) = AvatarColorPalette[paletteIndex]
  val initial = name.trim().firstOrNull()?.uppercase() ?: "B"

  Box(modifier = modifier.size(size)) {
    Box(
      modifier =
        Modifier.fillMaxSize()
          .clip(CircleShape)
          .background(Brush.linearGradient(colors = listOf(startColor, endColor)))
          .border(
            width = if (isOnline) 1.5.dp else 1.dp,
            color = if (isOnline) StatusConnected else MidnightOutline,
            shape = CircleShape,
          ),
      contentAlignment = Alignment.Center,
    ) {
      val loaded = bitmap
      if (loaded != null) {
        Image(
          bitmap = loaded,
          contentDescription = "Avatar de $name",
          modifier = Modifier.fillMaxSize().clip(CircleShape),
          contentScale = ContentScale.Crop,
        )
      } else {
        Text(
          text = initial,
          style =
            if (size >= 64.dp) MaterialTheme.typography.headlineSmall
            else MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = Color.White,
        )
      }
    }

    if (showOnlineDot) {
      Box(
        modifier =
          Modifier.size((size * 0.28f).coerceIn(10.dp, 18.dp))
            .align(Alignment.BottomEnd)
            .clip(CircleShape)
            .background(MidnightBackground)
            .padding(2.dp)
            .clip(CircleShape)
            .background(if (isOnline) StatusConnected else TextMuted)
      )
    }
  }
}

@Composable
fun BluetoothStatusPill(
  availability: BluetoothAvailability,
  connectionState: ConnectionState,
  isDiscovering: Boolean,
  modifier: Modifier = Modifier,
) {
  val (dotColor, containerColor, label) =
    when {
      availability == BluetoothAvailability.UNAVAILABLE ->
        Triple(
          StatusDisconnected,
          StatusDisconnectedContainer,
          stringResource(R.string.bt_status_unavailable),
        )
      availability == BluetoothAvailability.MISSING_PERMISSIONS ->
        Triple(
          StatusWaiting,
          StatusWaitingContainer,
          stringResource(R.string.bt_status_no_permission),
        )
      availability == BluetoothAvailability.DISABLED ->
        Triple(
          StatusDisconnected,
          StatusDisconnectedContainer,
          stringResource(R.string.bt_status_off),
        )
      connectionState is ConnectionState.Connected ->
        Triple(
          StatusConnected,
          StatusConnectedContainer,
          stringResource(R.string.bt_status_connected, connectionState.peerName),
        )
      connectionState is ConnectionState.Connecting ->
        Triple(StatusWaiting, StatusWaitingContainer, stringResource(R.string.bt_status_connecting))
      connectionState is ConnectionState.Listening ->
        Triple(StatusWaiting, StatusWaitingContainer, stringResource(R.string.bt_status_waiting))
      isDiscovering -> Triple(CyanAccent, ElectricBlueContainer, "Buscando cercanos…")
      else ->
        Triple(
          ElectricBlueBright,
          ElectricBlueContainer,
          stringResource(R.string.bt_status_active),
        )
    }

  val animatedContainer by animateColorAsState(targetValue = containerColor, label = "pillBg")
  val shouldPulse =
    connectionState is ConnectionState.Listening ||
      connectionState is ConnectionState.Connecting ||
      isDiscovering
  val pulseAlpha =
    if (shouldPulse) {
      val transition = rememberInfiniteTransition(label = "pulse")
      val alpha by
        transition.animateFloat(
          initialValue = 0.35f,
          targetValue = 1f,
          animationSpec =
            infiniteRepeatable(
              animation = tween(800, easing = FastOutSlowInEasing),
              repeatMode = RepeatMode.Reverse,
            ),
          label = "dotAlpha",
        )
      alpha
    } else {
      1f
    }

  Surface(
    modifier = modifier.testTag("bluetooth_status_pill"),
    shape = RoundedCornerShape(50),
    color = animatedContainer,
    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(modifier = Modifier.size(8.dp).alpha(pulseAlpha).clip(CircleShape).background(dotColor))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = dotColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun ReconnectStatusBanner(
  reconnectStatus: ReconnectStatus,
  onRetryNow: () -> Unit,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxWidth().testTag("reconnect_status_banner"),
    shape = RoundedCornerShape(18.dp),
    color = StatusWaitingContainer.copy(alpha = 0.85f),
    border = BorderStroke(1.dp, StatusWaiting.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        CircularProgressIndicator(
          modifier = Modifier.size(18.dp),
          color = StatusWaiting,
          strokeWidth = 2.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
          val targetLabel = reconnectStatus.peerName ?: reconnectStatus.peerAddress ?: "dispositivo"
          Text(
            text =
              if (reconnectStatus.waitingForBluetoothOn) {
                "Esperando encendido de Bluetooth"
              } else if (reconnectStatus.role == LastBluetoothRole.SERVER) {
                "Reanudando escucha de conexión…"
              } else {
                "Reconectando con $targetLabel"
              },
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
          )
          Text(
            text =
              if (reconnectStatus.waitingForBluetoothOn) {
                "Cuando vuelvas a activar Bluetooth se reanudará automáticamente."
              } else {
                "Intento ${reconnectStatus.attempt}/${reconnectStatus.maxAttempts} en ${reconnectStatus.secondsRemaining} s"
              },
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
        }
        IconButton(onClick = onCancel, modifier = Modifier.testTag("cancel_reconnect_button")) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Cancelar reconexión",
            tint = StatusWaiting,
          )
        }
      }
      if (!reconnectStatus.waitingForBluetoothOn && reconnectStatus.peerAddress != null) {
        OutlinedButton(
          onClick = onRetryNow,
          border = BorderStroke(1.dp, StatusWaiting),
          shape = RoundedCornerShape(12.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            tint = StatusWaiting,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Reintentar ahora", color = StatusWaiting)
        }
      }
    }
  }
}

@Composable
fun DeviceListItemCard(
  device: BluetoothDeviceUi,
  isConnectedToThis: Boolean,
  isConnectingToThis: Boolean,
  isSavedAsContact: Boolean,
  onClick: () -> Unit,
  onSaveContact: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().testTag("device_card_${device.address}"),
    shape = RoundedCornerShape(18.dp),
    color =
      if (isConnectedToThis) StatusConnectedContainer.copy(alpha = 0.55f)
      else MidnightSurfaceHigh,
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isConnectedToThis) StatusConnected.copy(alpha = 0.5f) else MidnightOutline,
      ),
  ) {
    Row(
      modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier =
          Modifier.size(44.dp)
            .clip(CircleShape)
            .background(
              if (isConnectedToThis) StatusConnected.copy(alpha = 0.2f) else ElectricBlueContainer
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector =
            when {
              isConnectedToThis -> Icons.Rounded.BluetoothConnected
              device.deviceTypeLabel == "Computadora" -> Icons.Rounded.Laptop
              device.deviceTypeLabel == "Teléfono" -> Icons.Rounded.Smartphone
              else -> Icons.Rounded.Bluetooth
            },
          contentDescription = null,
          tint = if (isConnectedToThis) StatusConnected else ElectricBlueBright,
          modifier = Modifier.size(22.dp),
        )
      }

      Spacer(modifier = Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = device.name,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = device.address,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
          if (device.isPaired) {
            Surface(shape = RoundedCornerShape(6.dp), color = MidnightSurfaceHighest) {
              Text(
                text = "Vinculado",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
          device.proximity?.let { tier ->
            val (bg, fg) =
              when (tier) {
                RssiProximity.VERY_CLOSE -> StatusConnectedContainer to StatusConnected
                RssiProximity.MEDIUM -> ElectricBlueContainer to CyanAccent
                RssiProximity.EDGE -> StatusWaitingContainer to StatusWaiting
              }
            Surface(shape = RoundedCornerShape(6.dp), color = bg) {
              Text(
                text = "${tier.label}${device.rssi?.let { " (${it} dBm)" }.orEmpty()}",
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
        }
      }

      IconButton(
        onClick = onSaveContact,
        modifier = Modifier.testTag("save_contact_${device.address}"),
      ) {
        Icon(
          imageVector =
            if (isSavedAsContact) Icons.Rounded.HowToReg else Icons.Rounded.PersonAdd,
          contentDescription =
            if (isSavedAsContact) "Contacto guardado" else "Agregar a contactos",
          tint = if (isSavedAsContact) StatusConnected else ElectricBlueBright,
          modifier = Modifier.size(20.dp),
        )
      }

      Spacer(modifier = Modifier.width(4.dp))

      Surface(
        shape = RoundedCornerShape(12.dp),
        color =
          when {
            isConnectedToThis -> StatusConnected
            isConnectingToThis -> StatusWaitingContainer
            else -> ElectricBlue
          },
      ) {
        Text(
          text =
            when {
              isConnectedToThis -> "Abrir"
              isConnectingToThis -> "…"
              else -> "Conectar"
            },
          style = MaterialTheme.typography.labelLarge,
          color = if (isConnectingToThis) StatusWaiting else Color.White,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
      }
    }
  }
}

@Composable
fun ConversationItemCard(
  conversation: ConversationEntity,
  contact: ContactEntity?,
  isConnected: Boolean,
  onClick: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val displayName = contact?.displayName?.takeIf { it.isNotBlank() } ?: conversation.peerName
  Surface(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().testTag("conversation_card_${conversation.peerAddress}"),
    shape = RoundedCornerShape(18.dp),
    color = MidnightSurfaceHigh,
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isConnected) StatusConnected.copy(alpha = 0.55f) else MidnightOutline,
      ),
  ) {
    Row(
      modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      BlueChatAvatar(
        name = displayName,
        avatarPath = contact?.avatarPath,
        colorIndex = contact?.avatarColorIndex ?: 0,
        size = 46.dp,
        showOnlineDot = true,
        isOnline = isConnected,
      )

      Spacer(modifier = Modifier.width(14.dp))

      Column(modifier = Modifier.weight(1f)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = displayName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = formatShortTimestamp(conversation.lastTimestamp),
            style = MaterialTheme.typography.labelSmall,
            color = if (conversation.unreadCount > 0) ElectricBlueBright else TextMuted,
          )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              conversation.lastMessage.ifBlank {
                if (isConnected) "Conectado — Toca para chatear" else "Sin mensajes aún"
              },
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          if (conversation.unreadCount > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
              modifier =
                Modifier.clip(CircleShape)
                  .background(ElectricBlue)
                  .padding(horizontal = 7.dp, vertical = 2.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = conversation.unreadCount.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }

      IconButton(
        onClick = onDelete,
        modifier = Modifier.testTag("delete_chat_${conversation.peerAddress}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = stringResource(R.string.delete_chat_cd),
          tint = TextMuted,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
fun ContactItemCard(
  contact: ContactEntity,
  isConnected: Boolean,
  onClick: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    modifier = modifier.fillMaxWidth().testTag("contact_card_${contact.address}"),
    shape = RoundedCornerShape(18.dp),
    color = MidnightSurfaceHigh,
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isConnected) StatusConnected.copy(alpha = 0.55f) else MidnightOutline,
      ),
  ) {
    Row(
      modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      BlueChatAvatar(
        name = contact.displayName,
        avatarPath = contact.avatarPath,
        colorIndex = contact.avatarColorIndex,
        size = 48.dp,
        showOnlineDot = true,
        isOnline = isConnected,
      )

      Spacer(modifier = Modifier.width(14.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = contact.displayName,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = contact.address,
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
          text =
            if (isConnected) "Conectado ahora"
            else if (contact.lastSeenTimestamp > 0L)
              "Últ. conexión: ${formatLastSeen(contact.lastSeenTimestamp)}"
            else "Desconectado",
          style = MaterialTheme.typography.bodySmall,
          color = if (isConnected) StatusConnected else TextSecondary,
        )
      }

      IconButton(
        onClick = onEdit,
        modifier = Modifier.testTag("edit_contact_${contact.address}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Edit,
          contentDescription = "Editar contacto",
          tint = ElectricBlueBright,
          modifier = Modifier.size(20.dp),
        )
      }
      IconButton(
        onClick = onDelete,
        modifier = Modifier.testTag("delete_contact_${contact.address}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = "Eliminar contacto",
          tint = TextMuted,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Composable
fun EditUserNameDialog(
  currentName: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var nameInput by remember { mutableStateOf(currentName) }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = {
      Text(
        text = "Tu nombre visible",
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Este nombre aparecerá en los mensajes que envíes a otros teléfonos por Bluetooth.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = nameInput,
          onValueChange = { if (it.length <= 32) nameInput = it },
          singleLine = true,
          label = { Text("Nombre") },
          modifier = Modifier.fillMaxWidth().testTag("username_input"),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = ElectricBlue,
              unfocusedBorderColor = MidnightOutline,
              focusedLabelColor = ElectricBlueBright,
            ),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(nameInput) },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        modifier = Modifier.testTag("save_username_button"),
      ) {
        Text("Guardar")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}

@Composable
fun EditContactDialog(
  contact: ContactEntity,
  onDismiss: () -> Unit,
  onSaveNameAndColor: (name: String, colorIndex: Int) -> Unit,
  onPickPhoto: () -> Unit,
  onRemovePhoto: () -> Unit,
) {
  var nameInput by remember(contact.address) { mutableStateOf(contact.displayName) }
  var selectedColor by remember(contact.address) { mutableIntStateOf(contact.avatarColorIndex) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = {
      Text(
        text = "Editar contacto",
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        BlueChatAvatar(
          name = nameInput.ifBlank { contact.displayName },
          avatarPath = contact.avatarPath,
          colorIndex = selectedColor,
          size = 72.dp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = onPickPhoto,
            border = BorderStroke(1.dp, ElectricBlueBright),
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.PhotoLibrary,
              contentDescription = null,
              tint = ElectricBlueBright,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Foto", color = ElectricBlueBright)
          }
          if (!contact.avatarPath.isNullOrBlank()) {
            TextButton(onClick = onRemovePhoto) {
              Text("Quitar foto", color = StatusDisconnected)
            }
          }
        }

        // Avatar Color Swatches
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          AvatarColorPalette.forEachIndexed { index, (start, end) ->
            val isSelected = selectedColor == index
            Box(
              modifier =
                Modifier.size(if (isSelected) 32.dp else 26.dp)
                  .clip(CircleShape)
                  .background(Brush.linearGradient(colors = listOf(start, end)))
                  .border(
                    width = if (isSelected) 2.5.dp else 1.dp,
                    color = if (isSelected) Color.White else MidnightOutline,
                    shape = CircleShape,
                  )
                  .clickable { selectedColor = index }
            )
          }
        }

        OutlinedTextField(
          value = nameInput,
          onValueChange = { if (it.length <= 36) nameInput = it },
          singleLine = true,
          label = { Text("Nombre del contacto") },
          supportingText = { Text(contact.address, style = MaterialTheme.typography.labelSmall) },
          modifier = Modifier.fillMaxWidth().testTag("edit_contact_name_input"),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = ElectricBlue,
              unfocusedBorderColor = MidnightOutline,
              focusedLabelColor = ElectricBlueBright,
            ),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSaveNameAndColor(nameInput, selectedColor) },
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        modifier = Modifier.testTag("save_contact_dialog_button"),
      ) {
        Text("Guardar")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancelar", color = TextSecondary) }
    },
  )
}

@Composable
fun ConnectionGuideDialog(onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    icon = {
      Icon(
        imageVector = Icons.Rounded.BluetoothSearching,
        contentDescription = null,
        tint = ElectricBlueBright,
        modifier = Modifier.size(32.dp),
      )
    },
    title = {
      Text(
        text = "Cómo conectar 2 celulares",
        style = MaterialTheme.typography.headlineSmall,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GuideStep(
          "1",
          "Instala BlueChat en ambos teléfonos Android y concede los permisos de Bluetooth.",
        )
        GuideStep(
          "2",
          "En el Celular A, pulsa \"Esperar conexión\" y acepta hacerlo visible si Android lo solicita.",
        )
        GuideStep(
          "3",
          "En el Celular B, pulsa \"Buscar dispositivos\" y selecciona el Celular A de la lista.",
        )
        GuideStep(
          "4",
          "Si es la primera vez, acepta el aviso de emparejamiento Bluetooth en ambos teléfonos.",
        )
        GuideStep(
          "5",
          "¡Listo! Guarda el contacto para chatear más rápido. Al enviar mensajes se arma la reconexión automática.",
        )
      }
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
      ) {
        Text("Entendido")
      }
    },
  )
}

@Composable
private fun GuideStep(number: String, text: String) {
  Row(
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Box(
      modifier = Modifier.size(22.dp).clip(CircleShape).background(ElectricBlueContainer),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = number,
        style = MaterialTheme.typography.labelSmall,
        color = ElectricBlueBright,
        fontWeight = FontWeight.Bold,
      )
    }
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = TextSecondary,
    )
  }
}

fun formatShortTimestamp(timestamp: Long): String {
  if (timestamp <= 0L) return ""
  return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
}

fun formatDateSeparator(timestamp: Long): String {
  val msgCal = Calendar.getInstance().apply { timeInMillis = timestamp }
  val todayCal = Calendar.getInstance()
  val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
  return when {
    msgCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
      msgCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR) -> "Hoy"
    msgCal.get(Calendar.YEAR) == yesterdayCal.get(Calendar.YEAR) &&
      msgCal.get(Calendar.DAY_OF_YEAR) == yesterdayCal.get(Calendar.DAY_OF_YEAR) -> "Ayer"
    else -> SimpleDateFormat("d MMM yyyy", Locale("es", "ES")).format(Date(timestamp))
  }
}

fun formatLastSeen(timestamp: Long): String {
  if (timestamp <= 0L) return "Desconectado"
  val dayLabel = formatDateSeparator(timestamp)
  val timeLabel = formatShortTimestamp(timestamp)
  return "$dayLabel $timeLabel"
}
