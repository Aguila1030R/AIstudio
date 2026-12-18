package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.example.security.QrCodeHelper
import com.example.ui.components.AvatarColorPalette
import com.example.ui.components.BlueChatAvatar
import com.example.ui.components.EditUserNameDialog
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun ProfileScreen(
  userName: String,
  avatarPath: String?,
  colorIndex: Int,
  internalUserId: String,
  localAdapterName: String,
  contactsCount: Int,
  conversationsCount: Int,
  onUpdateUserName: (String) -> Unit,
  onPickProfilePhoto: () -> Unit,
  onClearProfilePhoto: () -> Unit,
  onSelectColorIndex: (Int) -> Unit,
  onOpenSettings: () -> Unit,
  nodeShortFingerprint: String = "",
  pairingQrUri: String = "",
  onScanQrPairing: () -> Unit = {},
  onQrCopied: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showEditNameDialog by remember { mutableStateOf(false) }
  val clipboardManager = LocalClipboardManager.current
  val qrBitmap =
    remember(pairingQrUri) {
      if (pairingQrUri.isNotBlank()) QrCodeHelper.generateQrImageBitmap(pairingQrUri, 420)
      else null
    }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        Text(
          text = "Perfil",
          style = MaterialTheme.typography.headlineLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }

      // Main Avatar & Name Card
      item {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("profile_card"),
          shape = RoundedCornerShape(24.dp),
          color = MidnightSurface,
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            BlueChatAvatar(
              name = userName,
              avatarPath = avatarPath,
              colorIndex = colorIndex,
              size = 92.dp,
            )

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = userName,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              IconButton(
                onClick = { showEditNameDialog = true },
                modifier = Modifier.testTag("profile_edit_name_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Edit,
                  contentDescription = "Editar nombre",
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(20.dp),
                )
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Button(
                onClick = onPickProfilePhoto,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("pick_profile_photo_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.PhotoLibrary,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (avatarPath.isNullOrBlank()) "Elegir foto" else "Cambiar foto")
              }
              if (!avatarPath.isNullOrBlank()) {
                OutlinedButton(
                  onClick = onClearProfilePhoto,
                  border = BorderStroke(1.dp, StatusDisconnected.copy(alpha = 0.6f)),
                  shape = RoundedCornerShape(14.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = StatusDisconnected,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Quitar", color = StatusDisconnected)
                }
              }
            }

            // Color selector for initials avatar
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Color del avatar con iniciales",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AvatarColorPalette.forEachIndexed { index, (start, end) ->
                  val selected = index == (colorIndex % AvatarColorPalette.size)
                  Box(
                    modifier =
                      Modifier.size(if (selected) 34.dp else 28.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(colors = listOf(start, end)))
                        .border(
                          width = if (selected) 2.5.dp else 1.dp,
                          color = if (selected) Color.White else MidnightOutline,
                          shape = CircleShape,
                        )
                        .clickable { onSelectColorIndex(index) }
                  )
                }
              }
            }
          }
        }
      }

      // Quick Summary Stats
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ProfileStatCard(
            label = "Contactos",
            value = contactsCount.toString(),
            modifier = Modifier.weight(1f),
          )
          ProfileStatCard(
            label = "Conversaciones",
            value = conversationsCount.toString(),
            modifier = Modifier.weight(1f),
          )
        }
      }

      // Local Device Identity (no accounts, no servers)
      item {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          color = MidnightSurface,
          border = BorderStroke(1.dp, MidnightOutline),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              text = "Identidad local del dispositivo",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(38.dp)
                    .background(ElectricBlueContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(20.dp),
                )
              }
              Column {
                Text("Nombre del adaptador Bluetooth", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Text(localAdapterName, style = MaterialTheme.typography.bodyMedium)
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(38.dp)
                    .background(ElectricBlueContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Fingerprint,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(20.dp),
                )
              }
              Column {
                Text("Identificador interno local", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Text(
                  text =
                    if (nodeShortFingerprint.isNotBlank()) nodeShortFingerprint
                    else internalUserId.take(18) + "…",
                  style = MaterialTheme.typography.labelMedium,
                  color = TextSecondary,
                )
              }
            }
          }
        }
      }

      // Scannable QR Pairing & Cryptographic Verification Card
      if (qrBitmap != null) {
        item {
          Surface(
            modifier = Modifier.fillMaxWidth().testTag("profile_qr_card"),
            shape = RoundedCornerShape(18.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(18.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = CyanAccent)
                Column(modifier = Modifier.weight(1f)) {
                  Text("Código QR de identidad BlueNet", style = MaterialTheme.typography.titleMedium)
                  Text(
                    text = "Otros usuarios pueden escanearlo para verificar tu clave pública sin internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                  )
                }
              }

              Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                modifier = Modifier.size(188.dp),
              ) {
                Image(
                  bitmap = qrBitmap,
                  contentDescription = "Código QR de identidad BlueNet",
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.fillMaxSize().padding(10.dp),
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = {
                    clipboardManager.setText(AnnotatedString(pairingQrUri))
                    onQrCopied()
                  },
                  border = BorderStroke(1.dp, MidnightOutline),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.weight(1f).testTag("profile_copy_qr_uri_button"),
                ) {
                  Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = ElectricBlueBright,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Copiar URI", color = ElectricBlueBright)
                }
                Button(
                  onClick = onScanQrPairing,
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.weight(1f).testTag("profile_scan_qr_button"),
                ) {
                  Icon(
                    Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Escanear QR", color = Color.White)
                }
              }
            }
          }
        }
      }

      item {
        OutlinedButton(
          onClick = onOpenSettings,
          border = BorderStroke(1.dp, MidnightOutline),
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier.fillMaxWidth().testTag("profile_open_settings_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = null,
            tint = ElectricBlueBright,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("Abrir Ajustes y Privacidad", color = ElectricBlueBright)
        }
      }
    }
  }

  if (showEditNameDialog) {
    EditUserNameDialog(
      currentName = userName,
      onDismiss = { showEditNameDialog = false },
      onConfirm = { newName ->
        onUpdateUserName(newName)
        showEditNameDialog = false
      },
    )
  }
}

@Composable
private fun ProfileStatCard(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = MidnightSurface,
    border = BorderStroke(1.dp, MidnightOutline),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(text = value, style = MaterialTheme.typography.headlineSmall, color = ElectricBlueBright)
      Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
  }
}
