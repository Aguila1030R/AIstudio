package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.comms.NearbyShareUiState
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.designsystem.BlueTopBar
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * AirDrop-style ultra-calm file drop screen combining real Wi-Fi Direct P2P
 * discovery/socket transfer and native Android Quick Share handoff.
 */
@Composable
fun QuickShareScreen(
  state: NearbyShareUiState,
  onStartDiscovery: () -> Unit,
  onConnectPeer: (address: String, name: String) -> Unit,
  onDisconnectGroup: () -> Unit,
  onSendWifiDirectFile: () -> Unit,
  onLaunchQuickShare: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    BlueScreenShell(modifier = Modifier.padding(innerPadding)) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("quick_share_screen"),
        contentPadding =
          PaddingValues(
            horizontal = BlueDesignTokens.ScreenPaddingHorizontal,
            vertical = BlueDesignTokens.ScreenPaddingVertical,
          ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        item {
          BlueTopBar(
            title = "Envío rápido",
            subtitle = "Wi-Fi Direct, BlueShare y Quick Share",
            onBack = onBack,
            backTestTag = "quick_share_back_button",
          )
        }

        // Calm concentric radar centerpiece
        item {
          Box(
            modifier = Modifier.fillMaxWidth().height(190.dp),
            contentAlignment = Alignment.Center,
          ) {
            Canvas(modifier = Modifier.size(180.dp)) {
              val c = center
              listOf(0.38f, 0.65f, 0.94f).forEachIndexed { idx, factor ->
                drawCircle(
                  color =
                    (if (state.isConnected) StatusConnected else CyanAccent).copy(
                      alpha = 0.45f - idx * 0.12f
                    ),
                  radius = (size.minDimension / 2f) * factor,
                  center = c,
                  style = Stroke(width = 2f),
                )
              }
            }
            Surface(
              shape = CircleShape,
              color = if (state.isConnected) StatusConnected else ElectricBlue,
              modifier = Modifier.size(64.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.WifiTethering,
                  contentDescription = null,
                  tint = androidx.compose.ui.graphics.Color.White,
                  modifier = Modifier.size(30.dp),
                )
              }
            }
          }
        }

        // Quiet status & progress
        item {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = state.statusMessage,
              style = MaterialTheme.typography.bodyMedium,
              color = if (state.isConnected) StatusConnected else TextSecondary,
            )
            if (state.transferProgress > 0f && state.transferProgress < 1f) {
              LinearProgressIndicator(
                progress = { state.transferProgress },
                modifier = Modifier.fillMaxWidth(),
                color = CyanAccent,
              )
            }
          }
        }

        // Clean primary action buttons (only 2-3 calm pills)
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Button(
                onClick = if (state.isConnected) onSendWifiDirectFile else onStartDiscovery,
                shape = BlueDesignTokens.CompactShape,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                modifier = Modifier.weight(1f).height(50.dp).testTag("wifidirect_primary_button"),
              ) {
                Icon(
                  imageVector = if (state.isConnected) Icons.Rounded.Send else Icons.Rounded.WifiTethering,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                  text = if (state.isConnected) "Enviar archivo" else "Wi-Fi Direct",
                  color = androidx.compose.ui.graphics.Color.White,
                  maxLines = 1,
                )
              }

              OutlinedButton(
                onClick = onLaunchQuickShare,
                shape = BlueDesignTokens.CompactShape,
                border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.5f)),
                modifier = Modifier.weight(1f).height(50.dp).testTag("quick_share_system_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Share,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Quick Share", color = ElectricBlueBright, maxLines = 1)
              }
            }

            if (state.isConnected) {
              OutlinedButton(
                onClick = onDisconnectGroup,
                shape = BlueDesignTokens.CompactShape,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Desconectar grupo Wi-Fi Direct", color = TextSecondary)
              }
            }
          }
        }

        if (state.peers.isNotEmpty()) {
          item { BlueSectionHeader(title = "Dispositivos Wi-Fi Direct", count = state.peers.size) }
          items(state.peers, key = { it.deviceAddress }) { peer ->
            Surface(
              onClick = { onConnectPeer(peer.deviceAddress, peer.deviceName) },
              shape = BlueDesignTokens.TileShape,
              color = MidnightSurface,
              border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = peer.deviceName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(text = peer.statusLabel, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Text(
                  text = if (peer.isConnected) "Conectado" else "Conectar",
                  style = MaterialTheme.typography.labelLarge,
                  color = if (peer.isConnected) StatusConnected else ElectricBlueBright,
                )
              }
            }
          }
        }
      }
    }
  }
}
