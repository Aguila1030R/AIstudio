package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.bluetooth.BluetoothAvailability
import com.example.bluetooth.ConnectionState
import com.example.ui.components.ConnectionGuideDialog
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
  autoReconnectEnabled: Boolean,
  autoFlushQueueOnReconnect: Boolean,
  availability: BluetoothAvailability,
  connectionState: ConnectionState,
  localAdapterName: String,
  contactsCount: Int,
  conversationsCount: Int,
  onBack: () -> Unit,
  onToggleAutoReconnect: (Boolean) -> Unit,
  onToggleAutoFlushQueue: (Boolean) -> Unit,
  onRequestPermissions: () -> Unit,
  onDisconnect: () -> Unit,
  onClearAllHistory: () -> Unit,
  meshSyncEnabled: Boolean = true,
  requireEncryptedLinks: Boolean = true,
  meshMaxHops: Int = 4,
  meshPacketCount: Int = 0,
  onToggleMeshSync: (Boolean) -> Unit = {},
  onToggleRequireEncryption: (Boolean) -> Unit = {},
  onChangeMeshMaxHops: (Int) -> Unit = {},
  onClearMeshCache: () -> Unit = {},
  foregroundServiceEnabled: Boolean = true,
  bleRadarEnabled: Boolean = true,
  onToggleForegroundService: (Boolean) -> Unit = {},
  onToggleBleRadar: (Boolean) -> Unit = {},
  onExportBackup: () -> Unit = {},
  onImportBackup: () -> Unit = {},
  allowRemoteClusterExecution: Boolean = true,
  onToggleAllowRemoteCluster: (Boolean) -> Unit = {},
) {
  BackHandler(onBack = onBack)

  var showClearHistoryDialog by remember { mutableStateOf(false) }
  var showGuideDialog by remember { mutableStateOf(false) }

  Scaffold(
    containerColor = MidnightBackground,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      Surface(color = MidnightSurface, border = BorderStroke(1.dp, MidnightOutline)) {
        Row(
          modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Volver",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Ajustes y Privacidad",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Reconnection & Message Queue
        item {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              Text(
                text = "Reconexión y mensajes",
                style = MaterialTheme.typography.titleMedium,
                color = ElectricBlueBright,
              )

              SettingsSwitchRow(
                title = "Reconexión automática",
                subtitle =
                  "Reintenta a los 1, 2, 4, 8, 15 y 30 s si se corta la señal o se reinicia el Bluetooth. Se activa automáticamente al enviar mensajes.",
                checked = autoReconnectEnabled,
                onCheckedChange = onToggleAutoReconnect,
                testTag = "switch_auto_reconnect",
              )

              SettingsSwitchRow(
                title = "Enviar cola automáticamente al reconectar",
                subtitle =
                  if (autoFlushQueueOnReconnect)
                    "Los mensajes pendientes en cola se envían automáticamente al restablecer el enlace."
                  else
                    "Solo reconecta automáticamente; los mensajes pendientes quedan en cola para envío manual.",
                checked = autoFlushQueueOnReconnect,
                onCheckedChange = onToggleAutoFlushQueue,
                testTag = "switch_auto_flush_queue",
              )

              SettingsSwitchRow(
                title = "Servicio Bluetooth en segundo plano",
                subtitle =
                  "Mantiene la notificación activa de enlace RFCOMM para no perder mensajes cuando cambies de app.",
                checked = foregroundServiceEnabled,
                onCheckedChange = onToggleForegroundService,
                testTag = "switch_foreground_service",
              )

              SettingsSwitchRow(
                title = "Radar BLE de proximidad",
                subtitle =
                  "Anuncia y detecta nodos BlueNet cercanos con bajo consumo y medidor de cercanía RSSI.",
                checked = bleRadarEnabled,
                onCheckedChange = onToggleBleRadar,
                testTag = "switch_ble_radar",
              )
            }
          }
        }

        // BlueNet Mesh & Security
        item {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              Text(
                text = "Red Mesh BlueNet y seguridad",
                style = MaterialTheme.typography.titleMedium,
                color = ElectricBlueBright,
              )

              SettingsSwitchRow(
                title = "Sincronización Store-and-Forward",
                subtitle =
                  "Comparte y retransmite publicaciones y páginas *.bluenet al conectar con otros nodos cercanos.",
                checked = meshSyncEnabled,
                onCheckedChange = onToggleMeshSync,
                testTag = "switch_mesh_sync",
              )

              SettingsSwitchRow(
                title = "Cifrado obligatorio AES-256-GCM",
                subtitle =
                  "Exige intercambio de claves ECDH P-256 y firma NodeID antes de enviar mensajes o archivos.",
                checked = requireEncryptedLinks,
                onCheckedChange = onToggleRequireEncryption,
                testTag = "switch_require_encryption",
              )

              SettingsSwitchRow(
                title = "Acceso remoto a Servidor y Terminal",
                subtitle =
                  "Permite que pares Bluetooth verificados consulten servidores activos y ejecuten tareas distribuidas.",
                checked = allowRemoteClusterExecution,
                onCheckedChange = onToggleAllowRemoteCluster,
                testTag = "switch_allow_remote_cluster",
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Máximo de saltos Mesh", style = MaterialTheme.typography.titleSmall)
                  Text(
                    text = "Limita la retransmisión a $meshMaxHops saltos entre teléfonos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                  )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  TextButton(
                    onClick = { onChangeMeshMaxHops((meshMaxHops - 1).coerceAtLeast(2)) },
                    enabled = meshMaxHops > 2,
                  ) {
                    Text("-", style = MaterialTheme.typography.titleMedium, color = ElectricBlueBright)
                  }
                  Text(
                    text = meshMaxHops.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 6.dp),
                  )
                  TextButton(
                    onClick = { onChangeMeshMaxHops((meshMaxHops + 1).coerceAtMost(6)) },
                    enabled = meshMaxHops < 6,
                  ) {
                    Text("+", style = MaterialTheme.typography.titleMedium, color = ElectricBlueBright)
                  }
                }
              }

              OutlinedButton(
                onClick = onClearMeshCache,
                border = BorderStroke(1.dp, MidnightOutline),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("clear_mesh_cache_button"),
              ) {
                Text(
                  text = "Vaciar caché Mesh ($meshPacketCount paquetes)",
                  color = TextSecondary,
                )
              }
            }
          }
        }

        // Bluetooth & Permissions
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
                text = "Bluetooth y permisos",
                style = MaterialTheme.typography.titleMedium,
                color = ElectricBlueBright,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                )
                Column {
                  Text("Adaptador: $localAdapterName", style = MaterialTheme.typography.bodyMedium)
                  Text(
                    text =
                      when (availability) {
                        BluetoothAvailability.READY -> "Permisos y Bluetooth activos"
                        BluetoothAvailability.DISABLED -> "Bluetooth apagado"
                        BluetoothAvailability.MISSING_PERMISSIONS -> "Faltan permisos Bluetooth"
                        BluetoothAvailability.UNAVAILABLE -> "Hardware no disponible"
                      },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                  )
                }
              }

              if (availability == BluetoothAvailability.MISSING_PERMISSIONS) {
                Button(
                  onClick = onRequestPermissions,
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                  shape = RoundedCornerShape(12.dp),
                ) {
                  Text("Conceder permisos Bluetooth")
                }
              }

              if (connectionState is ConnectionState.Connected) {
                OutlinedButton(
                  onClick = onDisconnect,
                  border = BorderStroke(1.dp, StatusDisconnected.copy(alpha = 0.6f)),
                  shape = RoundedCornerShape(12.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.LinkOff,
                    contentDescription = null,
                    tint = StatusDisconnected,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Desconectar de ${connectionState.peerName}", color = StatusDisconnected)
                }
              }
            }
          }
        }

        // Storage & Privacy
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
                text = "Almacenamiento y privacidad",
                style = MaterialTheme.typography.titleMedium,
                color = ElectricBlueBright,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Lock,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                )
                Text(
                  text =
                    "Sin internet, sin servidores y sin recopilación de datos. Guardado en este teléfono: $conversationsCount conversaciones y $contactsCount contactos.",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = onExportBackup,
                  border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.7f)),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.weight(1f).testTag("export_backup_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = ElectricBlueBright,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Exportar .json", color = ElectricBlueBright)
                }
                OutlinedButton(
                  onClick = onImportBackup,
                  border = BorderStroke(1.dp, ElectricBlueBright.copy(alpha = 0.7f)),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.weight(1f).testTag("import_backup_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    tint = ElectricBlueBright,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Importar .json", color = ElectricBlueBright)
                }
              }

              OutlinedButton(
                onClick = { showClearHistoryDialog = true },
                border = BorderStroke(1.dp, StatusDisconnected.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("clear_history_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.DeleteSweep,
                  contentDescription = null,
                  tint = StatusDisconnected,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Eliminar historial de chats", color = StatusDisconnected)
              }
            }
          }
        }

        // About BlueChat
        item {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Info,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                )
                Text("Acerca de BlueChat", style = MaterialTheme.typography.titleMedium)
              }
              Text(
                text = "BlueChat v1.0 • Mensajería Bluetooth Classic RFCOMM con confirmación ACK y almacenamiento local.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
              TextButton(onClick = { showGuideDialog = true }) {
                Icon(
                  imageVector = Icons.Rounded.HelpOutline,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Ver guía de conexión", color = ElectricBlueBright)
              }
            }
          }
        }
      }
    }
  }

  if (showClearHistoryDialog) {
    AlertDialog(
      onDismissRequest = { showClearHistoryDialog = false },
      containerColor = MidnightSurfaceHigh,
      title = { Text("Eliminar todo el historial") },
      text = {
        Text(
          "Se borrarán todas las conversaciones y mensajes guardados en este teléfono. Tus contactos guardados permanecerán intactos.",
          color = TextSecondary,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onClearAllHistory()
            showClearHistoryDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
        ) {
          Text("Eliminar todo", color = Color.White)
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearHistoryDialog = false }) {
          Text("Cancelar", color = TextSecondary)
        }
      },
    )
  }

  if (showGuideDialog) {
    ConnectionGuideDialog(onDismiss = { showGuideDialog = false })
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(text = title, style = MaterialTheme.typography.titleSmall)
      Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = Color.White,
          checkedTrackColor = ElectricBlue,
          uncheckedTrackColor = MidnightSurfaceHigh,
        ),
    )
  }
}
