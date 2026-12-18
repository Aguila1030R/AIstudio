package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.example.bluetooth.BluetoothDeviceUi
import com.example.bluetooth.ConnectionState
import com.example.data.local.ContactEntity
import com.example.ui.components.ContactItemCard
import com.example.ui.components.EditContactDialog
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun ContactsScreen(
  contacts: List<ContactEntity>,
  searchQuery: String,
  connectionState: ConnectionState,
  pairedDevices: List<BluetoothDeviceUi>,
  discoveredDevices: List<BluetoothDeviceUi>,
  onSearchQueryChange: (String) -> Unit,
  onOpenChat: (ContactEntity) -> Unit,
  onSaveContact: (address: String, name: String, colorIndex: Int?) -> Unit,
  onPickContactPhoto: (address: String) -> Unit,
  onRemoveContactPhoto: (address: String) -> Unit,
  onDeleteContact: (address: String) -> Unit,
  onStartBluetoothDiscovery: () -> Unit,
  onScanQrContact: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var editingContact by remember { mutableStateOf<ContactEntity?>(null) }
  var deletingContact by remember { mutableStateOf<ContactEntity?>(null) }
  var showAddFromBluetoothDialog by remember { mutableStateOf(false) }

  val connectedAddress = (connectionState as? ConnectionState.Connected)?.peerAddress

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Contactos",
              style = MaterialTheme.typography.headlineLarge,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "${contacts.size} guardados en este dispositivo",
              style = MaterialTheme.typography.bodySmall,
              color = TextSecondary,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(
              onClick = onScanQrContact,
              modifier = Modifier.testTag("contacts_scan_qr_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.QrCodeScanner,
                contentDescription = "Escanear QR de contacto",
                tint = ElectricBlueBright,
              )
            }
            Button(
              onClick = { showAddFromBluetoothDialog = true },
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.testTag("add_contact_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.PersonAdd,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Agregar")
            }
          }
        }
      }

      item {
        OutlinedTextField(
          value = searchQuery,
          onValueChange = onSearchQueryChange,
          singleLine = true,
          placeholder = { Text("Buscar contacto por nombre o dirección…", color = TextMuted) },
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Search,
              contentDescription = null,
              tint = ElectricBlueBright,
            )
          },
          trailingIcon = {
            if (searchQuery.isNotEmpty()) {
              IconButton(onClick = { onSearchQueryChange("") }) {
                Icon(
                  imageVector = Icons.Rounded.Close,
                  contentDescription = "Limpiar búsqueda",
                  tint = TextSecondary,
                )
              }
            }
          },
          shape = RoundedCornerShape(16.dp),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = MidnightSurface,
              unfocusedContainerColor = MidnightSurface,
              focusedBorderColor = ElectricBlue,
              unfocusedBorderColor = MidnightOutline,
            ),
          modifier = Modifier.fillMaxWidth().testTag("contacts_search_input"),
        )
      }

      if (contacts.isEmpty()) {
        item {
          Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, MidnightOutline),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(56.dp).clip(CircleShape).background(ElectricBlueContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Contacts,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(28.dp),
                )
              }
              Text(
                text =
                  if (searchQuery.isNotBlank()) "Sin coincidencias"
                  else "Aún no tienes contactos guardados",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (searchQuery.isNotBlank()) "Prueba con otro nombre o dirección Bluetooth."
                  else "Agrega teléfonos Bluetooth cercanos o vinculados para chatear rápido y conservar sus nombres y fotos.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
          }
        }
      } else {
        items(contacts, key = { it.address }) { contact ->
          ContactItemCard(
            contact = contact,
            isConnected = connectedAddress == contact.address,
            onClick = { onOpenChat(contact) },
            onEdit = { editingContact = contact },
            onDelete = { deletingContact = contact },
          )
        }
      }
    }
  }

  editingContact?.let { target ->
    // Keep dialog synced with latest contact state if avatar updated
    val latest = contacts.find { it.address == target.address } ?: target
    EditContactDialog(
      contact = latest,
      onDismiss = { editingContact = null },
      onSaveNameAndColor = { newName, colorIndex ->
        onSaveContact(latest.address, newName, colorIndex)
        editingContact = null
      },
      onPickPhoto = { onPickContactPhoto(latest.address) },
      onRemovePhoto = { onRemoveContactPhoto(latest.address) },
    )
  }

  deletingContact?.let { target ->
    AlertDialog(
      onDismissRequest = { deletingContact = null },
      containerColor = MidnightSurfaceHigh,
      title = { Text("Eliminar contacto") },
      text = {
        Text(
          "¿Quieres eliminar a \"${target.displayName}\" de tu agenda local? Tus conversaciones guardadas seguirán en el historial si no las borras.",
          color = TextSecondary,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteContact(target.address)
            deletingContact = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = StatusDisconnected),
        ) {
          Text("Eliminar", color = Color.White)
        }
      },
      dismissButton = {
        TextButton(onClick = { deletingContact = null }) {
          Text("Cancelar", color = TextSecondary)
        }
      },
    )
  }

  if (showAddFromBluetoothDialog) {
    val existingAddresses = remember(contacts) { contacts.map { it.address }.toSet() }
    val allBluetoothCandidates =
      remember(pairedDevices, discoveredDevices) {
        (discoveredDevices + pairedDevices).distinctBy { it.address }
      }
    AddContactFromBluetoothDialog(
      candidates = allBluetoothCandidates,
      existingAddresses = existingAddresses,
      onDismiss = { showAddFromBluetoothDialog = false },
      onAddDevice = { device ->
        onSaveContact(device.address, device.name, null)
        showAddFromBluetoothDialog = false
      },
      onScanMore = {
        showAddFromBluetoothDialog = false
        onStartBluetoothDiscovery()
      },
    )
  }
}

@Composable
private fun AddContactFromBluetoothDialog(
  candidates: List<BluetoothDeviceUi>,
  existingAddresses: Set<String>,
  onDismiss: () -> Unit,
  onAddDevice: (BluetoothDeviceUi) -> Unit,
  onScanMore: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = { Text("Agregar contacto Bluetooth") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (candidates.isEmpty()) {
          Text(
            text = "No hay dispositivos vinculados o detectados en este momento. Busca dispositivos cercanos desde Inicio primero.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
        } else {
          Text(
            text = "Elige un dispositivo Bluetooth para guardarlo sin duplicados en tu agenda:",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          candidates.take(8).forEach { device ->
            val alreadySaved = device.address in existingAddresses
            Surface(
              onClick = { if (!alreadySaved) onAddDevice(device) },
              shape = RoundedCornerShape(14.dp),
              color = MidnightSurface,
              border = BorderStroke(1.dp, MidnightOutline),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = ElectricBlueBright,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(device.name, style = MaterialTheme.typography.titleSmall)
                  Text(
                    device.address,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                  )
                }
                Text(
                  text = if (alreadySaved) "Guardado" else "Agregar",
                  style = MaterialTheme.typography.labelLarge,
                  color = if (alreadySaved) TextMuted else ElectricBlueBright,
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onScanMore) { Text("Buscar cercanos", color = ElectricBlueBright) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar", color = TextSecondary) }
    },
  )
}
