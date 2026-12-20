package com.example.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bluetooth.ActivePeerUi
import com.example.comms.CallPhase
import com.example.comms.CallUiState
import com.example.comms.WalkieTalkieUiState
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueEmptyState
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.designsystem.BlueStatusChip
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Calm, single-focus communication screen uniting Walkie-Talkie (Push-to-Talk)
 * and Voice / Video calls without crowding the interface.
 */
@Composable
fun CallsAndWalkieScreen(
  walkieState: WalkieTalkieUiState,
  callState: CallUiState,
  activePeers: List<ActivePeerUi>,
  onSelectWalkieChannel: (Int) -> Unit,
  onStartPushToTalk: () -> Unit,
  onStopPushToTalk: () -> Unit,
  onStartCall: (peerAddress: String, peerName: String, isVideo: Boolean) -> Unit,
  onAcceptCall: () -> Unit,
  onRejectCall: () -> Unit,
  onHangupCall: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleCamera: () -> Unit,
  onSwitchCamera: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var selectedMode by remember { mutableIntStateOf(if (callState.phase != CallPhase.IDLE) 1 else 0) }
  LaunchedEffect(callState.phase) {
    if (callState.phase != CallPhase.IDLE) {
      selectedMode = 1
    }
  }

  BlueScreenShell(modifier = modifier) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .padding(horizontal = BlueDesignTokens.ScreenPaddingHorizontal)
          .padding(top = 12.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Minimal header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = "Llamar",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
          Text(
            text = "Walkie-talkie, voz y video sin internet",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
        }
        BlueStatusChip(
          label = if (activePeers.isEmpty()) "Sin enlaces" else "${activePeers.size} activo(s)",
          accentColor = if (activePeers.isNotEmpty()) StatusConnected else TextMuted,
        )
      }

      // Clean 2-pill switcher
      Surface(
        shape = BlueDesignTokens.PillShape,
        color = MidnightSurface,
        border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(modifier = Modifier.padding(4.dp)) {
          CallSegmentPill(
            label = "Walkie-Talkie",
            icon = Icons.Rounded.Radio,
            selected = selectedMode == 0,
            onClick = { selectedMode = 0 },
            modifier = Modifier.weight(1f).testTag("calls_tab_walkie"),
          )
          CallSegmentPill(
            label = "Llamadas",
            icon = Icons.Rounded.Call,
            selected = selectedMode == 1,
            onClick = { selectedMode = 1 },
            modifier = Modifier.weight(1f).testTag("calls_tab_voice_video"),
          )
        }
      }

      if (selectedMode == 0) {
        // Serene Push-to-Talk Console
        Column(
          modifier = Modifier.fillMaxSize().weight(1f),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          // Quiet channel selector row
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            (1..8).forEach { ch ->
              FilterChip(
                selected = walkieState.channel == ch,
                onClick = { onSelectWalkieChannel(ch) },
                label = { Text("CH $ch") },
                shape = BlueDesignTokens.PillShape,
                colors =
                  FilterChipDefaults.filterChipColors(
                    containerColor = MidnightSurface,
                    selectedContainerColor = ElectricBlueContainer,
                    selectedLabelColor = ElectricBlueBright,
                    labelColor = TextSecondary,
                  ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("walkie_channel_$ch"),
              )
            }
          }

          // Huge tactile centered PTT button
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
          ) {
            val pulseSize by
              animateDpAsState(
                targetValue =
                  when {
                    walkieState.isTransmitting -> 196.dp + (walkieState.micLevel * 28f).dp
                    walkieState.isReceiving -> 190.dp
                    else -> 168.dp
                  },
                label = "ptt_pulse",
              )
            val buttonColor =
              when {
                walkieState.isTransmitting -> StatusDisconnected
                walkieState.isReceiving -> StatusConnected
                else -> ElectricBlue
              }

            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(230.dp)) {
              Box(
                modifier =
                  Modifier.size(pulseSize)
                    .clip(CircleShape)
                    .background(buttonColor.copy(alpha = 0.22f))
              )
              Box(
                modifier =
                  Modifier.size(152.dp)
                    .clip(CircleShape)
                    .background(buttonColor)
                    .pointerInput(Unit) {
                      detectTapGestures(
                        onPress = {
                          onStartPushToTalk()
                          tryAwaitRelease()
                          onStopPushToTalk()
                        }
                      )
                    }
                    .testTag("walkie_ptt_button"),
                contentAlignment = Alignment.Center,
              ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Mantén presionado para hablar",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp),
                  )
                  Spacer(Modifier.height(4.dp))
                  Text(
                    text = if (walkieState.isTransmitting) "HABLANDO" else "HABLAR",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                  )
                }
              }
            }

            Text(
              text = walkieState.statusText,
              style = MaterialTheme.typography.bodyMedium,
              color = if (walkieState.isReceiving) StatusConnected else TextSecondary,
            )
          }

          val relaySummary =
            when {
              walkieState.lastHopCount > 0 ->
                "Canal ${walkieState.channel} • Audio relevado (${walkieState.lastHopCount} salto${if (walkieState.lastHopCount == 1) "" else "s"}) • ${walkieState.relayedFramesReceived} tramas"
              else -> "Canal ${walkieState.channel} • Audio PCM directo y multisalto Bluetooth"
            }
          Text(
            text = relaySummary,
            style = MaterialTheme.typography.labelSmall,
            color = if (walkieState.lastHopCount > 0) StatusConnected else TextMuted,
            modifier = Modifier.padding(bottom = 16.dp),
          )
        }
      } else {
        // Voice & Video Calls Console
        if (callState.phase != CallPhase.IDLE) {
          ActiveCallCard(
            callState = callState,
            onAccept = onAcceptCall,
            onReject = onRejectCall,
            onHangup = onHangupCall,
            onToggleMute = onToggleMute,
            onToggleCamera = onToggleCamera,
            onSwitchCamera = onSwitchCamera,
          )
        }

        LazyColumn(
          modifier = Modifier.fillMaxSize().weight(1f),
          contentPadding = PaddingValues(bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          item { BlueSectionHeader(title = "Contactos conectados", count = activePeers.size) }
          if (activePeers.isEmpty()) {
            item {
              BlueEmptyState(
                icon = Icons.Rounded.Call,
                title = "Sin dispositivos conectados",
                message = "Conecta con otro teléfono en la pestaña Chats para iniciar llamadas de voz o video.",
              )
            }
          } else {
            items(activePeers, key = { it.address }) { peer ->
              Surface(
                shape = BlueDesignTokens.TileShape,
                color = MidnightSurface,
                border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = peer.name,
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                      color = TextPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = peer.address,
                      style = MaterialTheme.typography.labelSmall,
                      color = TextMuted,
                    )
                  }
                  IconButton(
                    onClick = { onStartCall(peer.address, peer.name, false) },
                    modifier = Modifier.testTag("call_voice_${peer.address}"),
                  ) {
                    Icon(Icons.Rounded.Call, contentDescription = "Llamada de voz", tint = StatusConnected)
                  }
                  IconButton(
                    onClick = { onStartCall(peer.address, peer.name, true) },
                    modifier = Modifier.testTag("call_video_${peer.address}"),
                  ) {
                    Icon(Icons.Rounded.Videocam, contentDescription = "Videollamada", tint = CyanAccent)
                  }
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
private fun ActiveCallCard(
  callState: CallUiState,
  onAccept: () -> Unit,
  onReject: () -> Unit,
  onHangup: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleCamera: () -> Unit,
  onSwitchCamera: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(24.dp),
    color = MidnightSurfaceHigh,
    border = BorderStroke(BlueDesignTokens.HairlineBorder, CyanAccent.copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth().testTag("active_call_card"),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (callState.isVideo && callState.phase == CallPhase.CONNECTED) {
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(190.dp)
              .clip(RoundedCornerShape(16.dp))
              .background(MidnightSurface),
          contentAlignment = Alignment.Center,
        ) {
          if (callState.remoteVideoFrame != null) {
            Image(
              bitmap = callState.remoteVideoFrame.asImageBitmap(),
              contentDescription = "Video remoto",
              contentScale = ContentScale.Crop,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            Text(
              text = "Esperando video remoto…",
              style = MaterialTheme.typography.bodySmall,
              color = TextMuted,
            )
          }
          if (callState.isCameraEnabled && callState.localVideoFrame != null) {
            Image(
              bitmap = callState.localVideoFrame.asImageBitmap(),
              contentDescription = "Tu cámara",
              contentScale = ContentScale.Crop,
              modifier =
                Modifier.align(Alignment.TopEnd)
                  .padding(8.dp)
                  .size(width = 68.dp, height = 92.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(MidnightSurfaceHigh)
                  .testTag("call_local_pip"),
            )
          }
        }
      }

      Text(
        text = callState.peerName.ifBlank { "Contacto" },
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = TextPrimary,
      )
      Text(
        text =
          if (callState.phase == CallPhase.CONNECTED) {
            val mins = callState.elapsedSeconds / 60
            val secs = callState.elapsedSeconds % 60
            "${callState.statusMessage} • %02d:%02d".format(mins, secs)
          } else callState.statusMessage,
        style = MaterialTheme.typography.bodySmall,
        color = CyanAccent,
      )

      if (callState.phase == CallPhase.INCOMING_RINGING) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Button(
            onClick = onReject,
            colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
            shape = BlueDesignTokens.PillShape,
            modifier = Modifier.testTag("call_reject_button"),
          ) {
            Text("Rechazar", color = Color.White)
          }
          Button(
            onClick = onAccept,
            colors = ButtonDefaults.buttonColors(containerColor = StatusConnected),
            shape = BlueDesignTokens.PillShape,
            modifier = Modifier.testTag("call_accept_button"),
          ) {
            Text("Contestar", color = Color.Black, fontWeight = FontWeight.Bold)
          }
        }
      } else {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onToggleMute) {
            Icon(
              imageVector = if (callState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
              contentDescription = "Silenciar micrófono",
              tint = if (callState.isMuted) StatusDisconnected else TextPrimary,
            )
          }
          if (callState.isVideo) {
            IconButton(
              onClick = onToggleCamera,
              modifier = Modifier.testTag("call_toggle_camera_button"),
            ) {
              Icon(
                imageVector = if (callState.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                contentDescription = "Cámara",
                tint = if (callState.isCameraEnabled) CyanAccent else TextMuted,
              )
            }
            IconButton(
              onClick = onSwitchCamera,
              enabled = callState.isCameraEnabled,
              modifier = Modifier.testTag("call_switch_camera_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Cameraswitch,
                contentDescription = "Cambiar cámara",
                tint = if (callState.isCameraEnabled) TextPrimary else TextMuted,
              )
            }
          }
          Surface(
            onClick = onHangup,
            shape = CircleShape,
            color = StatusDisconnected,
            modifier = Modifier.size(52.dp).testTag("call_hangup_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(Icons.Rounded.CallEnd, contentDescription = "Colgar", tint = Color.White)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CallSegmentPill(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    shape = BlueDesignTokens.PillShape,
    color = if (selected) ElectricBlueContainer else Color.Transparent,
    modifier = modifier.heightIn(min = 42.dp),
  ) {
    Row(
      horizontalArrangement = Arrangement.Center,
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (selected) ElectricBlueBright else TextMuted,
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) ElectricBlueBright else TextSecondary,
        maxLines = 1,
      )
    }
  }
}
