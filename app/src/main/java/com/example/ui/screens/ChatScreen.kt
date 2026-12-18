package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.bluetooth.ConnectionState
import com.example.bluetooth.ReconnectStatus
import com.example.data.local.FileStorageHelper
import com.example.data.local.FileTransferEntity
import com.example.data.local.FileTransferStatus
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.ui.components.BlueChatAvatar
import com.example.ui.components.ReconnectStatusBanner
import com.example.ui.components.formatDateSeparator
import com.example.ui.components.formatShortTimestamp
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.ElectricBlueDeep
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.StatusDisconnectedContainer
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(
  peerAddress: String,
  peerName: String,
  peerAvatarPath: String?,
  peerColorIndex: Int,
  isSavedContact: Boolean,
  messages: List<MessageEntity>,
  connectionState: ConnectionState,
  reconnectStatus: ReconnectStatus?,
  autoFlushEnabled: Boolean,
  snackbarHostState: SnackbarHostState,
  onBack: () -> Unit,
  onSendMessage: (String) -> Unit,
  onRetryMessage: (MessageEntity) -> Unit,
  onFlushQueued: () -> Unit,
  onDeleteMessage: (MessageEntity) -> Unit,
  onSaveAsContact: () -> Unit,
  onDisconnect: () -> Unit,
  onReconnect: () -> Unit,
  onCancelAutoReconnect: () -> Unit,
  onWaitConnection: () -> Unit,
  peerTransfers: List<FileTransferEntity> = emptyList(),
  isEncryptedSession: Boolean = false,
  onPickPhotoToSend: () -> Unit = {},
  onPickDocumentToSend: () -> Unit = {},
  onOpenMultiRecipientPicker: () -> Unit = {},
  onCancelFileTransfer: (String) -> Unit = {},
  onRetryFileTransfer: (String) -> Unit = {},
  onSendReplyMessage: (text: String, replyToMessageId: String?, replyPreviewText: String?) -> Unit =
    { text, _, _ -> onSendMessage(text) },
  onTogglePinMessage: (MessageEntity) -> Unit = {},
  isRecordingVoice: Boolean = false,
  playingVoiceMessageId: String? = null,
  onStartVoiceRecording: () -> Unit = {},
  onStopAndSendVoiceRecording: () -> Unit = {},
  onCancelVoiceRecording: () -> Unit = {},
  onTogglePlayVoiceNote: (messageId: String, localFilePath: String) -> Unit = { _, _ -> },
) {
  BackHandler(onBack = onBack)

  var draft by rememberSaveable { mutableStateOf("") }
  var selectedMessageForMenu by remember { mutableStateOf<MessageEntity?>(null) }
  var showAttachmentOptions by remember { mutableStateOf(false) }
  var isSearchingMessages by rememberSaveable { mutableStateOf(false) }
  var messageSearchQuery by rememberSaveable { mutableStateOf("") }
  var replyingToMessage by remember { mutableStateOf<MessageEntity?>(null) }

  val visibleMessages =
    remember(messages, isSearchingMessages, messageSearchQuery) {
      val q = messageSearchQuery.trim()
      if (!isSearchingMessages || q.isEmpty()) messages
      else
        messages.filter {
          it.text.contains(q, ignoreCase = true) || it.senderName.contains(q, ignoreCase = true)
        }
    }
  val pinnedMessage = remember(messages) { messages.lastOrNull { it.isPinned } }

  val listState = rememberLazyListState()
  val clipboardManager = LocalClipboardManager.current
  val context = LocalContext.current
  val uiScope = rememberCoroutineScope()
  val transfersById = remember(peerTransfers) { peerTransfers.associateBy { it.transferId } }

  val isConnectedToPeer =
    connectionState is ConnectionState.Connected && connectionState.peerAddress == peerAddress
  val isConnectingToPeer =
    connectionState is ConnectionState.Connecting && connectionState.peerAddress == peerAddress
  val isListening = connectionState is ConnectionState.Listening

  val queuedCount =
    remember(messages) {
      messages.count {
        it.isOutgoing &&
          (it.deliveryStatus == MessageStatus.PENDING || it.deliveryStatus == MessageStatus.FAILED)
      }
    }

  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  Scaffold(
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    topBar = {
      Surface(
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .statusBarsPadding()
              .padding(horizontal = 8.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("chat_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.back_cd),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }

          BlueChatAvatar(
            name = peerName,
            avatarPath = peerAvatarPath,
            colorIndex = peerColorIndex,
            size = 40.dp,
            showOnlineDot = true,
            isOnline = isConnectedToPeer,
          )

          Spacer(modifier = Modifier.width(12.dp))

          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = peerName,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text =
                when {
                  isConnectedToPeer && isEncryptedSession -> "Bluetooth cifrado AES-256-GCM"
                  isConnectedToPeer -> "Conectado por Bluetooth"
                  isConnectingToPeer -> "Conectando…"
                  isListening -> "Esperando conexión…"
                  reconnectStatus != null -> "Reconectando…"
                  else -> "Desconectado • $peerAddress"
                },
              style = MaterialTheme.typography.bodySmall,
              color =
                when {
                  isConnectedToPeer -> StatusConnected
                  isConnectingToPeer || isListening || reconnectStatus != null -> StatusWaiting
                  else -> StatusDisconnected
                },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          IconButton(
            onClick = {
              isSearchingMessages = !isSearchingMessages
              if (!isSearchingMessages) messageSearchQuery = ""
            },
            modifier = Modifier.testTag("chat_search_toggle_button"),
          ) {
            Icon(
              imageVector = if (isSearchingMessages) Icons.Rounded.Close else Icons.Rounded.Search,
              contentDescription = "Buscar mensajes",
              tint = ElectricBlueBright,
            )
          }

          if (!isSavedContact) {
            IconButton(
              onClick = onSaveAsContact,
              modifier = Modifier.testTag("chat_save_contact_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.PersonAdd,
                contentDescription = "Guardar contacto",
                tint = ElectricBlueBright,
              )
            }
          }

          if (isConnectedToPeer) {
            IconButton(
              onClick = onDisconnect,
              modifier = Modifier.testTag("chat_disconnect_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.LinkOff,
                contentDescription = stringResource(R.string.disconnect),
                tint = StatusDisconnected,
              )
            }
          } else if (!isConnectingToPeer) {
            IconButton(
              onClick = onReconnect,
              modifier = Modifier.testTag("chat_reconnect_icon_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.reconnect),
                tint = ElectricBlueBright,
              )
            }
          }
        }
      }
    },
    bottomBar = {
      Surface(
        color = MidnightSurface,
        border = BorderStroke(1.dp, MidnightOutline),
      ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
          val replyTarget = replyingToMessage
          if (replyTarget != null) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .background(MidnightSurfaceHigh)
                  .padding(horizontal = 14.dp, vertical = 8.dp)
                  .testTag("reply_preview_bar"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Reply,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(16.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Respondiendo a ${replyTarget.senderName}",
                  style = MaterialTheme.typography.labelSmall,
                  color = CyanAccent,
                )
                Text(
                  text = replyTarget.text,
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(onClick = { replyingToMessage = null }) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Cancelar respuesta",
                  tint = TextMuted,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }

          if (isRecordingVoice) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 12.dp)
                  .testTag("voice_recording_bar"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = StatusDisconnected,
                modifier = Modifier.size(22.dp),
              )
              Text(
                text = "Grabando nota de voz…",
                style = MaterialTheme.typography.titleSmall,
                color = StatusDisconnected,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = onCancelVoiceRecording,
                modifier = Modifier.testTag("cancel_voice_button"),
              ) {
                Text("Cancelar", color = TextSecondary)
              }
              Button(
                onClick = onStopAndSendVoiceRecording,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("send_voice_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.Send,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Enviar", color = Color.White)
              }
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.Bottom,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              IconButton(
                onClick = { showAttachmentOptions = true },
                modifier = Modifier.testTag("chat_attach_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.AttachFile,
                  contentDescription = "Enviar archivo o foto",
                  tint = ElectricBlueBright,
                )
              }

              OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = {
                  Text(
                    text =
                      if (isConnectedToPeer) stringResource(R.string.message_input_hint)
                      else "Escribe para guardar en cola…",
                    color = TextMuted,
                  )
                },
                maxLines = 4,
                keyboardOptions =
                  KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                  ),
                keyboardActions =
                  KeyboardActions(
                    onSend = {
                      if (draft.isNotBlank()) {
                        val rt = replyingToMessage
                        onSendReplyMessage(
                          draft,
                          rt?.id,
                          rt?.let { "${it.senderName}: ${it.text}" },
                        )
                        draft = ""
                        replyingToMessage = null
                      }
                    }
                  ),
                shape = RoundedCornerShape(24.dp),
                colors =
                  OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MidnightSurfaceHigh,
                    unfocusedContainerColor = MidnightSurfaceHigh,
                    focusedBorderColor = ElectricBlue,
                    unfocusedBorderColor = MidnightOutline,
                  ),
                modifier = Modifier.weight(1f).testTag("message_input"),
              )

              val canSend = draft.isNotBlank()
              if (canSend) {
                Surface(
                  onClick = {
                    val rt = replyingToMessage
                    onSendReplyMessage(
                      draft,
                      rt?.id,
                      rt?.let { "${it.senderName}: ${it.text}" },
                    )
                    draft = ""
                    replyingToMessage = null
                  },
                  shape = CircleShape,
                  color = if (isConnectedToPeer) ElectricBlue else StatusWaiting,
                  modifier = Modifier.size(52.dp).testTag("send_message_button"),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.AutoMirrored.Rounded.Send,
                      contentDescription = stringResource(R.string.send_message_cd),
                      tint = Color.White,
                      modifier = Modifier.size(22.dp),
                    )
                  }
                }
              } else {
                Surface(
                  onClick = onStartVoiceRecording,
                  shape = CircleShape,
                  color = ElectricBlueContainer,
                  border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.5f)),
                  modifier = Modifier.size(52.dp).testTag("voice_record_button"),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.Mic,
                      contentDescription = "Grabar nota de voz",
                      tint = ElectricBlueBright,
                      modifier = Modifier.size(22.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
        if (isSearchingMessages) {
          OutlinedTextField(
            value = messageSearchQuery,
            onValueChange = { messageSearchQuery = it },
            singleLine = true,
            placeholder = { Text("Buscar en este chat…", color = TextMuted) },
            leadingIcon = {
              Icon(Icons.Rounded.Search, contentDescription = null, tint = ElectricBlueBright)
            },
            trailingIcon = {
              if (messageSearchQuery.isNotEmpty()) {
                IconButton(onClick = { messageSearchQuery = "" }) {
                  Icon(Icons.Rounded.Close, contentDescription = "Limpiar", tint = TextMuted)
                }
              }
            },
            shape = RoundedCornerShape(14.dp),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MidnightSurface,
                unfocusedContainerColor = MidnightSurface,
                focusedBorderColor = ElectricBlue,
                unfocusedBorderColor = MidnightOutline,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("chat_search_input"),
          )
        }

        if (pinnedMessage != null) {
          Surface(
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("pinned_message_banner"),
            shape = RoundedCornerShape(12.dp),
            color = ElectricBlueContainer,
            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(16.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Fijado • ${pinnedMessage.senderName}",
                  style = MaterialTheme.typography.labelSmall,
                  color = CyanAccent,
                )
                Text(
                  text = pinnedMessage.text,
                  style = MaterialTheme.typography.bodySmall,
                  color = Color.White,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(onClick = { onTogglePinMessage(pinnedMessage) }) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Desfijar mensaje",
                  tint = TextSecondary,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }
        }

        // Auto-reconnect or Offline Banner
        if (reconnectStatus != null && !isConnectedToPeer) {
          ReconnectStatusBanner(
            reconnectStatus = reconnectStatus,
            onRetryNow = onReconnect,
            onCancel = onCancelAutoReconnect,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
          )
        } else {
          AnimatedVisibility(
            visible = !isConnectedToPeer,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
          ) {
            Surface(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
              shape = RoundedCornerShape(16.dp),
              color =
                if (isConnectingToPeer || isListening) ElectricBlueContainer
                else StatusDisconnectedContainer.copy(alpha = 0.75f),
              border =
                BorderStroke(
                  1.dp,
                  if (isConnectingToPeer || isListening) ElectricBlueBright.copy(alpha = 0.45f)
                  else StatusDisconnected.copy(alpha = 0.45f),
                ),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  if (isConnectingToPeer || isListening) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(18.dp),
                      color = ElectricBlueBright,
                      strokeWidth = 2.dp,
                    )
                  } else {
                    Icon(
                      imageVector = Icons.Rounded.BluetoothDisabled,
                      contentDescription = null,
                      tint = StatusDisconnected,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                  Text(
                    text =
                      when {
                        isConnectingToPeer -> "Reconectando con $peerName…"
                        isListening -> "Esperando que $peerName se conecte…"
                        connectionState is ConnectionState.Disconnected &&
                          !connectionState.reason.isNullOrBlank() -> connectionState.reason
                        else -> "Sin conexión Bluetooth. Los mensajes que escribas quedarán en cola."
                      },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }

                if (!isConnectingToPeer && !isListening) {
                  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                      onClick = onReconnect,
                      colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                      shape = RoundedCornerShape(12.dp),
                      modifier = Modifier.testTag("chat_reconnect_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(stringResource(R.string.reconnect))
                    }
                    OutlinedButton(
                      onClick = onWaitConnection,
                      border = BorderStroke(1.dp, ElectricBlueBright),
                      shape = RoundedCornerShape(12.dp),
                      modifier = Modifier.testTag("chat_wait_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = ElectricBlueBright,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(6.dp))
                      Text("Esperar", color = ElectricBlueBright)
                    }
                  }
                }
              }
            }
          }
        }

        // Manual Queue Flush Banner when connected and user disabled auto-flush
        if (isConnectedToPeer && queuedCount > 0 && !autoFlushEnabled) {
          Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(14.dp),
            color = ElectricBlueContainer,
            border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Tienes $queuedCount mensaje(s) pendiente(s) en cola",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onFlushQueued) {
                Text("Enviar ahora", color = CyanAccent)
              }
            }
          }
        }

        // Messages List
        if (visibleMessages.isEmpty()) {
          Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
            contentAlignment = Alignment.Center,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(64.dp).clip(CircleShape).background(ElectricBlueContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(32.dp),
                )
              }
              Text(
                text =
                  if (isSearchingMessages && messageSearchQuery.isNotBlank()) "Sin coincidencias"
                  else "Conversación con $peerName",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text =
                  when {
                    isSearchingMessages && messageSearchQuery.isNotBlank() ->
                      "No se encontraron mensajes con \"$messageSearchQuery\"."
                    isConnectedToPeer ->
                      "Envía el primer mensaje. Llegará directamente por Bluetooth con confirmación ACK."
                    else ->
                      "Reconecta por Bluetooth o escribe un mensaje para dejarlo en cola automática."
                  },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
          }
        } else {
          LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("messages_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            itemsIndexed(visibleMessages, key = { _, item -> item.id }) { index, msg ->
              val currentDay = formatDateSeparator(msg.timestamp)
              val previousDay =
                if (index > 0) formatDateSeparator(visibleMessages[index - 1].timestamp) else null

              if (currentDay != previousDay) {
                DateSeparatorChip(label = currentDay)
              }

              MessageBubble(
                message = msg,
                transfer = msg.fileTransferId?.let { transfersById[it] },
                isPlayingVoice = playingVoiceMessageId == msg.id,
                onLongClick = { selectedMessageForMenu = msg },
                onCancelTransfer = onCancelFileTransfer,
                onRetryTransfer = onRetryFileTransfer,
                onTogglePlayVoice = onTogglePlayVoiceNote,
                onOpenFile = { transfer ->
                  val path = transfer.localFilePath
                  if (path != null) {
                    val intent =
                      FileStorageHelper.createViewIntent(context, path, transfer.mimeType)
                    if (intent != null) {
                      runCatching { context.startActivity(intent) }.onFailure {
                        uiScope.launch {
                          snackbarHostState.showSnackbar(
                            "No hay visor instalado para ${transfer.fileName}"
                          )
                        }
                      }
                    }
                  }
                },
                modifier = Modifier.animateItem(),
              )
            }
          }
        }
      }
    }
  }

  if (showAttachmentOptions) {
    AlertDialog(
      onDismissRequest = { showAttachmentOptions = false },
      containerColor = MidnightSurfaceHigh,
      title = { Text("Enviar por Bluetooth") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Surface(
            onClick = {
              showAttachmentOptions = false
              onPickPhotoToSend()
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("attach_photo_option"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = ElectricBlueBright)
              Text("Fotografía de galería", style = MaterialTheme.typography.titleSmall)
            }
          }
          Surface(
            onClick = {
              showAttachmentOptions = false
              onPickDocumentToSend()
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("attach_document_option"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.Description, contentDescription = null, tint = CyanAccent)
              Text("Documento PDF, texto o archivo", style = MaterialTheme.typography.titleSmall)
            }
          }
          Surface(
            onClick = {
              showAttachmentOptions = false
              onOpenMultiRecipientPicker()
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("attach_multi_option"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.Group, contentDescription = null, tint = StatusConnected)
              Text("Enviar archivo a varios contactos", style = MaterialTheme.typography.titleSmall)
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = {
        TextButton(onClick = { showAttachmentOptions = false }) {
          Text("Cancelar", color = TextSecondary)
        }
      },
    )
  }

  selectedMessageForMenu?.let { msg ->
    AlertDialog(
      onDismissRequest = { selectedMessageForMenu = null },
      containerColor = MidnightSurfaceHigh,
      title = { Text("Opciones del mensaje") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = msg.text,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
          )
          Surface(
            onClick = {
              replyingToMessage = msg
              selectedMessageForMenu = null
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("reply_message_action"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.Reply, contentDescription = null, tint = CyanAccent)
              Text("Responder citando", style = MaterialTheme.typography.titleSmall)
            }
          }

          Surface(
            onClick = {
              onTogglePinMessage(msg)
              selectedMessageForMenu = null
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("pin_message_action"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.PushPin, contentDescription = null, tint = ElectricBlueBright)
              Text(
                if (msg.isPinned) "Desfijar mensaje" else "Fijar mensaje",
                style = MaterialTheme.typography.titleSmall,
              )
            }
          }

          Surface(
            onClick = {
              clipboardManager.setText(AnnotatedString(msg.text))
              selectedMessageForMenu = null
              uiScope.launch { snackbarHostState.showSnackbar("Mensaje copiado") }
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("copy_message_action"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = ElectricBlueBright)
              Text("Copiar texto", style = MaterialTheme.typography.titleSmall)
            }
          }

          if (
            msg.isOutgoing &&
              (msg.deliveryStatus == MessageStatus.PENDING ||
                msg.deliveryStatus == MessageStatus.FAILED)
          ) {
            Surface(
              onClick = {
                onRetryMessage(msg)
                selectedMessageForMenu = null
              },
              shape = RoundedCornerShape(12.dp),
              color = MidnightSurface,
              modifier = Modifier.fillMaxWidth().testTag("retry_message_action"),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = StatusWaiting)
                Text("Reintentar envío", style = MaterialTheme.typography.titleSmall)
              }
            }
          }

          Surface(
            onClick = {
              onDeleteMessage(msg)
              selectedMessageForMenu = null
            },
            shape = RoundedCornerShape(12.dp),
            color = MidnightSurface,
            modifier = Modifier.fillMaxWidth().testTag("delete_message_action"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = StatusDisconnected,
              )
              Text(
                "Eliminar mensaje localmente",
                style = MaterialTheme.typography.titleSmall,
                color = StatusDisconnected,
              )
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = {
        TextButton(onClick = { selectedMessageForMenu = null }) {
          Text("Cerrar", color = TextSecondary)
        }
      },
    )
  }
}

@Composable
private fun DateSeparatorChip(label: String) {
  Box(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(50),
      color = MidnightSurface,
      border = BorderStroke(1.dp, MidnightOutline),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = TextSecondary,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
      )
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
  message: MessageEntity,
  transfer: FileTransferEntity?,
  isPlayingVoice: Boolean,
  onLongClick: () -> Unit,
  onCancelTransfer: (String) -> Unit,
  onRetryTransfer: (String) -> Unit,
  onTogglePlayVoice: (messageId: String, localFilePath: String) -> Unit,
  onOpenFile: (FileTransferEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isOutgoing = message.isOutgoing
  val bubbleShape =
    if (isOutgoing) {
      RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 5.dp)
    } else {
      RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 5.dp, bottomEnd = 20.dp)
    }

  Column(
    modifier = modifier.fillMaxWidth(),
    horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
  ) {
    Surface(
      shape = bubbleShape,
      color = Color.Transparent,
      border = if (isOutgoing) null else BorderStroke(1.dp, MidnightOutline),
      modifier =
        Modifier.widthIn(min = 92.dp, max = 304.dp)
          .clip(bubbleShape)
          .combinedClickable(onClick = {}, onLongClick = onLongClick),
    ) {
      Box(
        modifier =
          Modifier.background(
              brush =
                if (isOutgoing) {
                  Brush.linearGradient(colors = listOf(ElectricBlue, ElectricBlueDeep))
                } else {
                  Brush.linearGradient(colors = listOf(MidnightSurfaceHigh, MidnightSurfaceHigh))
                },
              shape = bubbleShape,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          if (!isOutgoing) {
            Text(
              text = message.senderName,
              style = MaterialTheme.typography.labelSmall,
              color = ElectricBlueBright,
              fontWeight = FontWeight.SemiBold,
            )
          }

          if (!message.replyPreviewText.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = Color.Black.copy(alpha = 0.24f),
              border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = message.replyPreviewText,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
              )
            }
          }

          if (message.fileTransferId != null) {
            val fileName = transfer?.fileName ?: message.fileName ?: "Archivo"
            val mimeType = transfer?.mimeType ?: message.fileMimeType ?: ""
            val isVoiceAudio = mimeType.startsWith("audio/") || message.audioDurationMs > 0L
            val totalBytes = transfer?.totalBytes ?: message.fileSizeBytes
            val status = transfer?.status ?: FileTransferStatus.QUEUED
            val progress =
              if (transfer != null && transfer.totalBytes > 0L) {
                (transfer.transferredBytes.toFloat() / transfer.totalBytes.toFloat()).coerceIn(0f, 1f)
              } else 0f

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = if (isVoiceAudio) Icons.Rounded.Mic else Icons.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                val secondsLabel =
                  if (message.audioDurationMs > 0L) " (${(message.audioDurationMs / 1000L).coerceAtLeast(1L)} s)"
                  else ""
                Text(
                  text = if (isVoiceAudio) "Nota de voz$secondsLabel" else fileName,
                  style = MaterialTheme.typography.titleSmall,
                  color = Color.White,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text =
                    "${FileStorageHelper.formatFileSize(totalBytes)} • $status",
                  style = MaterialTheme.typography.labelSmall,
                  color = Color.White.copy(alpha = 0.8f),
                )
              }
            }

            if (status == FileTransferStatus.TRANSFERRING) {
              LinearProgressIndicator(
                progress = { progress },
                color = CyanAccent,
                trackColor = Color.Black.copy(alpha = 0.25f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
              )
            }

            if (status == FileTransferStatus.COMPLETED) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.VerifiedUser,
                  contentDescription = null,
                  tint = CyanAccent,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = "SHA-256 verificado",
                  style = MaterialTheme.typography.labelSmall,
                  color = CyanAccent,
                )
              }
            }

            if (transfer != null) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (
                  status == FileTransferStatus.TRANSFERRING ||
                    status == FileTransferStatus.QUEUED
                ) {
                  TextButton(onClick = { onCancelTransfer(transfer.transferId) }) {
                    Icon(
                      Icons.Rounded.Close,
                      contentDescription = null,
                      tint = Color.White,
                      modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Cancelar", color = Color.White)
                  }
                }
                if (
                  status == FileTransferStatus.PAUSED ||
                    status == FileTransferStatus.FAILED ||
                    status == FileTransferStatus.QUEUED
                ) {
                  TextButton(onClick = { onRetryTransfer(transfer.transferId) }) {
                    Icon(
                      Icons.Rounded.Refresh,
                      contentDescription = null,
                      tint = CyanAccent,
                      modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                      if (status == FileTransferStatus.PAUSED) "Reanudar" else "Reintentar",
                      color = CyanAccent,
                    )
                  }
                }
                if (status == FileTransferStatus.COMPLETED && !transfer.localFilePath.isNullOrBlank()) {
                  val localPath = transfer.localFilePath
                  if (transfer.mimeType.startsWith("audio/") || message.audioDurationMs > 0L) {
                    TextButton(
                      onClick = { onTogglePlayVoice(message.id, localPath) },
                      modifier = Modifier.testTag("play_voice_${message.id}"),
                    ) {
                      Icon(
                        imageVector =
                          if (isPlayingVoice) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = CyanAccent,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        if (isPlayingVoice) "Detener" else "Reproducir",
                        color = CyanAccent,
                      )
                    }
                  } else {
                    TextButton(onClick = { onOpenFile(transfer) }) {
                      Icon(
                        Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = CyanAccent,
                        modifier = Modifier.size(15.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text("Abrir", color = CyanAccent)
                    }
                  }
                }
              }
            }
          } else {
            Text(
              text = message.text,
              style = MaterialTheme.typography.bodyLarge,
              color = Color.White,
            )
          }
          Row(
            modifier = Modifier.align(Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Text(
              text = formatShortTimestamp(message.timestamp),
              style = MaterialTheme.typography.labelSmall,
              color = if (isOutgoing) Color.White.copy(alpha = 0.78f) else TextMuted,
            )
            if (isOutgoing) {
              when (message.deliveryStatus) {
                MessageStatus.DELIVERED -> {
                  Icon(
                    imageVector = Icons.Rounded.DoneAll,
                    contentDescription = "Entregado (ACK)",
                    tint = CyanAccent,
                    modifier = Modifier.size(15.dp),
                  )
                }
                MessageStatus.SENT -> {
                  Icon(
                    imageVector = Icons.Rounded.Done,
                    contentDescription = "Enviado",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp),
                  )
                }
                MessageStatus.PENDING -> {
                  Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "En cola",
                    tint = StatusWaiting,
                    modifier = Modifier.size(13.dp),
                  )
                }
                MessageStatus.FAILED -> {
                  Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Error al enviar",
                    tint = Color(0xFFFCA5A5),
                    modifier = Modifier.size(14.dp),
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
