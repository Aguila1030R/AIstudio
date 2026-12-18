package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ScheduleSend
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Minimal, quiet directory (iOS Settings / Linear style) grouping every secondary
 * capability into clean single-line rows so the app never feels cluttered.
 */
@Composable
fun ToolsDirectoryScreen(
  queuedMessagesCount: Int,
  bridgeModeLabel: String,
  activePeersCount: Int,
  onFlushQueue: () -> Unit,
  onOpenQuickShare: () -> Unit,
  onOpenBlueNet: () -> Unit,
  onOpenBridge: () -> Unit,
  onOpenRemoteControl: () -> Unit,
  onOpenServer: () -> Unit,
  onOpenLocalAi: () -> Unit,
  onOpenContacts: () -> Unit,
  onOpenProfile: () -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BlueScreenShell(modifier = modifier) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("tools_directory_list"),
      contentPadding =
        PaddingValues(
          horizontal = BlueDesignTokens.ScreenPaddingHorizontal,
          vertical = 14.dp,
        ),
      verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Todo",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
          Text(
            text = "Todas tus herramientas, ordenadas con calma",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
        }
      }

      if (queuedMessagesCount > 0) {
        item {
          Surface(
            onClick = onFlushQueue,
            shape = BlueDesignTokens.CardShape,
            color = StatusWaiting.copy(alpha = 0.12f),
            border = BorderStroke(BlueDesignTokens.HairlineBorder, StatusWaiting.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth().testTag("tools_queue_banner"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Rounded.ScheduleSend, contentDescription = null, tint = StatusWaiting)
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "$queuedMessagesCount mensaje(s) en cola",
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = TextPrimary,
                )
                Text(
                  text = "Se enviarán solos al reconectar. Toca para reintentar.",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }
            }
          }
        }
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          BlueSectionHeader(title = "Red y envío rápido")
          SettingsGroupCard {
            DirectoryRow(
              icon = Icons.Rounded.Share,
              tint = CyanAccent,
              title = "Envío rápido (AirDrop / Quick Share)",
              subtitle = "Wi-Fi Direct y compartir nativo",
              onClick = onOpenQuickShare,
              testTag = "tools_quick_share",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.Hub,
              tint = ElectricBlueBright,
              title = "Red Mesh BlueNet",
              subtitle = if (activePeersCount > 0) "$activePeersCount enlace(s) • muro y BlueWeb" else "Muro local, salas y SOS",
              onClick = onOpenBlueNet,
              testTag = "tools_bluenet",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.Hub,
              tint = if (bridgeModeLabel.equals("Apagado", true)) TextSecondary else StatusConnected,
              title = "Bluetooth Puente",
              subtitle = "Multisalto cifrado • $bridgeModeLabel",
              onClick = onOpenBridge,
              testTag = "tools_bridge",
            )
          }
        }
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          BlueSectionHeader(title = "Avanzado")
          SettingsGroupCard {
            DirectoryRow(
              icon = Icons.Rounded.ScreenShare,
              tint = CyanAccent,
              title = "Control Remoto Bluetooth",
              subtitle = "Pantalla, archivos SAF y cámara",
              onClick = onOpenRemoteControl,
              testTag = "tools_remote_control",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.Dns,
              tint = ElectricBlueBright,
              title = "BlueServer y Terminal",
              subtitle = "Proyectos, Python, JS y SQLite",
              onClick = onOpenServer,
              testTag = "tools_server",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.AutoAwesome,
              tint = StatusConnected,
              title = "IA Local",
              subtitle = "Asistente offline y guía de la app",
              onClick = onOpenLocalAi,
              testTag = "tools_local_ai",
            )
          }
        }
      }

      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          BlueSectionHeader(title = "Cuenta y sistema")
          SettingsGroupCard {
            DirectoryRow(
              icon = Icons.Rounded.Contacts,
              tint = TextSecondary,
              title = "Contactos y QR",
              subtitle = "Libreta local y emparejamiento",
              onClick = onOpenContacts,
              testTag = "tools_contacts",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.Person,
              tint = TextSecondary,
              title = "Perfil",
              subtitle = "Nombre, avatar y clave pública",
              onClick = onOpenProfile,
              testTag = "tools_profile",
            )
            GroupDivider()
            DirectoryRow(
              icon = Icons.Rounded.Settings,
              tint = TextSecondary,
              title = "Ajustes",
              subtitle = "Cola, reconexión y cobertura",
              onClick = onOpenSettings,
              testTag = "tools_settings",
            )
          }
        }
      }

      item { Spacer(modifier = Modifier.height(8.dp)) }
    }
  }
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
  Surface(
    shape = BlueDesignTokens.CardShape,
    color = MidnightSurface,
    border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column { content() }
  }
}

@Composable
private fun GroupDivider() {
  HorizontalDivider(
    thickness = 0.7.dp,
    color = MidnightOutlineSubtle,
    modifier = Modifier.padding(start = 54.dp),
  )
}

@Composable
private fun DirectoryRow(
  icon: ImageVector,
  tint: Color,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    onClick = onClick,
    color = Color.Transparent,
    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp).testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(22.dp),
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
          color = TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = TextMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = TextMuted,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}
