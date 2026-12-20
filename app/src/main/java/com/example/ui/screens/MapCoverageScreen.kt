package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.bridge.BridgeNodeInfo
import com.example.comms.CoverageRankingEntry
import com.example.comms.CoverageSource
import com.example.comms.GoogleAuthHelper
import com.example.comms.LocationCoverageUiState
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun MapCoverageScreen(
  coverageState: LocationCoverageUiState,
  bridgeNodes: List<BridgeNodeInfo>,
  coverageShareEnabled: Boolean,
  coverageEndpointUrl: String,
  onToggleCoverageShare: (Boolean) -> Unit,
  onUpdateEndpointUrl: (String) -> Unit,
  onRequestLocationPermission: () -> Unit,
  onRefresh: () -> Unit,
  onOpenBridge: () -> Unit,
  onCloudAuthChanged: () -> Unit = {},
  onRemovePublishedPin: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var selectedMode by remember { mutableStateOf(0) } // 0 = Mapa, 1 = Ranking
  var showShareDialog by remember { mutableStateOf(false) }
  var isSigningIn by remember { mutableStateOf(false) }
  var authFeedback by remember { mutableStateOf("") }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  val profile = coverageState.rangeProfile
  val localEntry = coverageState.rankingEntries.firstOrNull { it.isLocal }

  BlueScreenShell(modifier = modifier) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .padding(horizontal = BlueDesignTokens.ScreenPaddingHorizontal)
          .padding(top = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Minimal single-row header
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Mapa",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
          )
          Text(
            text =
              if (coverageState.hasFix)
                String.format(Locale.US, "%.4f, %.4f", coverageState.latitude, coverageState.longitude)
              else "Ubicación opcional • red local activa",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = { showShareDialog = true }, modifier = Modifier.testTag("map_share_config_button")) {
          Icon(
            imageVector = Icons.Rounded.CloudUpload,
            contentDescription = "Compartir cobertura por internet",
            tint = if (coverageShareEnabled) StatusConnected else TextSecondary,
          )
        }
        IconButton(onClick = onRefresh, modifier = Modifier.testTag("map_refresh_button")) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = "Actualizar ubicación y cobertura",
            tint = TextSecondary,
          )
        }
      }

      // Calm 2-option segmented switcher
      Surface(
        shape = BlueDesignTokens.PillShape,
        color = MidnightSurface,
        border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(modifier = Modifier.padding(4.dp)) {
          SegmentPill(
            label = "Mapa",
            icon = Icons.Rounded.Map,
            selected = selectedMode == 0,
            onClick = { selectedMode = 0 },
            modifier = Modifier.weight(1f).testTag("map_tab_canvas"),
          )
          SegmentPill(
            label = "Ranking (${coverageState.rankingEntries.size})",
            icon = Icons.Rounded.EmojiEvents,
            selected = selectedMode == 1,
            onClick = { selectedMode = 1 },
            modifier = Modifier.weight(1f).testTag("map_tab_ranking"),
          )
        }
      }

      if (selectedMode == 0) {
        // Real interactive worldwide Web Mercator coverage map (with offline cached tiles & grid fallback)
        WorldCoverageMap(
          hasLocalFix = coverageState.hasFix,
          localLatitude = coverageState.latitude,
          localLongitude = coverageState.longitude,
          entries = coverageState.rankingEntries,
          bridgeNodes = bridgeNodes,
          modifier = Modifier.weight(1f),
        )

        // Clean compact metrics strip (no noisy grid!)
        Surface(
          shape = BlueDesignTokens.CardShape,
          color = MidnightSurface,
          border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
          modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              MetricStat(
                label = if (profile?.isMeasuredSignal == true) "Alcance medido" else "Alcance est.",
                value =
                  String.format(
                    Locale.US,
                    "%.2f km",
                    profile?.maxEstimatedChainKm ?: 0.06,
                  ),
              )
              MetricStat(
                label = "Área",
                value =
                  String.format(
                    Locale.US,
                    "%.2f km²",
                    localEntry?.coverageAreaKm2 ?: 0.01,
                  ),
              )
              MetricStat(
                label = if (profile?.measuredRssiDbm != null) "Señal real" else "Radio",
                value =
                  when {
                    profile?.measuredRssiDbm != null -> "${profile.measuredRssiDbm} dBm"
                    profile?.wifiDirectLinked == true -> "Wi-Fi P2P"
                    profile?.supportsBleCodedPhy == true -> "Coded PHY"
                    else -> "Estándar"
                  },
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (!coverageState.hasLocationPermission) {
                Button(
                  onClick = onRequestLocationPermission,
                  shape = BlueDesignTokens.CompactShape,
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                  modifier = Modifier.weight(1f).testTag("map_enable_gps_button"),
                ) {
                  Icon(Icons.Rounded.GpsFixed, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Activar GPS", color = Color.White, maxLines = 1)
                }
              } else {
                Text(
                  text =
                    if (coverageState.hasFix)
                      "GPS ±${coverageState.accuracyMeters.toInt()} m • ${profile?.summaryLabel.orEmpty()}"
                    else "Buscando señal GPS…",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
              }
              TextButton(onClick = onOpenBridge) {
                Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Puentes", color = ElectricBlueBright)
              }
            }
          }
        }
      } else {
        // Clean Coverage Ranking list + optional internet auto-sync toggle
        LazyColumn(
          modifier = Modifier.fillMaxSize().weight(1f).testTag("coverage_ranking_list"),
          contentPadding = PaddingValues(bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          item {
            Surface(
              shape = BlueDesignTokens.CardShape,
              color = MidnightSurface,
              border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = "Publicar cobertura mundial (internet)",
                      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                      color = TextPrimary,
                    )
                    Text(
                      text = coverageState.lastSyncStatus,
                      style = MaterialTheme.typography.bodySmall,
                      color = TextSecondary,
                    )
                  }
                  Switch(
                    checked = coverageShareEnabled,
                    onCheckedChange = onToggleCoverageShare,
                    colors =
                      SwitchDefaults.colors(
                        checkedTrackColor = StatusConnected,
                        checkedThumbColor = Color.White,
                      ),
                    modifier = Modifier.testTag("coverage_internet_switch"),
                  )
                }

                if (!coverageState.isCloudSignedIn) {
                  Button(
                    onClick = {
                      isSigningIn = true
                      authFeedback = ""
                      GoogleAuthHelper.onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        scope = scope,
                        onAuthSuccess = {
                          isSigningIn = false
                          authFeedback = ""
                          onToggleCoverageShare(true)
                          onCloudAuthChanged()
                        },
                        onAuthError = { msg ->
                          isSigningIn = false
                          authFeedback = msg
                        },
                        onAuthCancelled = {
                          isSigningIn = false
                        },
                      )
                    },
                    enabled = !isSigningIn,
                    shape = BlueDesignTokens.CompactShape,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier.fillMaxWidth().testTag("map_google_signin_button"),
                  ) {
                    Text(
                      text = if (isSigningIn) "Conectando…" else "Conectar Google para publicar",
                      color = Color.White,
                    )
                  }
                } else {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "Cada ${coverageState.syncIntervalMinutes} min • ${coverageState.cloudUserDisplayName.ifBlank { "Cuenta conectada" }}",
                      style = MaterialTheme.typography.labelSmall,
                      color = StatusConnected,
                    )
                    TextButton(onClick = { showShareDialog = true }) {
                      Text("Gestionar", color = ElectricBlueBright)
                    }
                  }
                }
                if (authFeedback.isNotBlank()) {
                  Text(
                    text = authFeedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                  )
                }
              }
            }
          }

          item { BlueSectionHeader(title = "Ranking mundial de cobertura", count = coverageState.rankingEntries.size) }

          itemsIndexed(coverageState.rankingEntries, key = { _, e -> e.nodeId }) { index, entry ->
            RankingRow(rank = index + 1, entry = entry)
          }
        }
      }
    }
  }

  if (showShareDialog) {
    var draftUrl by remember(coverageEndpointUrl) { mutableStateOf(coverageEndpointUrl) }
    AlertDialog(
      onDismissRequest = { showShareDialog = false },
      containerColor = MidnightSurfaceHigh,
      title = { Text("Mapa mundial de cobertura", color = TextPrimary) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              "Publicar cada ${coverageState.syncIntervalMinutes} min por internet",
              style = MaterialTheme.typography.bodyMedium,
              color = TextPrimary,
              modifier = Modifier.weight(1f),
            )
            Switch(checked = coverageShareEnabled, onCheckedChange = onToggleCoverageShare)
          }
          Text(
            text =
              "Opcional y desactivable. Publica únicamente tu alias, coordenadas aproximadas, " +
                "alcance estimado y enlaces de puentes (sin correo ni datos personales). " +
                "Si no hay internet, las demás funciones siguen operando normalmente.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )

          if (!coverageState.isCloudSignedIn) {
            Button(
              onClick = {
                isSigningIn = true
                authFeedback = ""
                GoogleAuthHelper.onGoogleSignInClicked(
                  context = context,
                  credentialManager = credentialManager,
                  scope = scope,
                  onAuthSuccess = {
                    isSigningIn = false
                    authFeedback = ""
                    onToggleCoverageShare(true)
                    onCloudAuthChanged()
                  },
                  onAuthError = { msg ->
                    isSigningIn = false
                    authFeedback = msg
                  },
                  onAuthCancelled = {
                    isSigningIn = false
                  },
                )
              },
              enabled = !isSigningIn,
              colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(if (isSigningIn) "Conectando…" else "Conectar Google para publicar", color = Color.White)
            }
          } else {
            OutlinedButton(
              onClick = {
                onRemovePublishedPin()
                onToggleCoverageShare(false)
                GoogleAuthHelper.signOut(credentialManager, scope) {
                  onCloudAuthChanged()
                }
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Retirar mi pin y cerrar sesión Google", color = TextPrimary)
            }
          }

          if (authFeedback.isNotBlank()) {
            Text(text = authFeedback, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
          }

          OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            singleLine = true,
            label = { Text("Servidor HTTPS extra (opcional)") },
            placeholder = { Text("https://tu-servidor/api/coverage") },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onUpdateEndpointUrl(draftUrl)
            showShareDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
        ) {
          Text("Guardar", color = Color.White)
        }
      },
      dismissButton = {
        TextButton(onClick = { showShareDialog = false }) {
          Text("Cerrar", color = TextSecondary)
        }
      },
    )
  }
}

@Composable
private fun SegmentPill(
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

@Composable
private fun MetricStat(label: String, value: String) {
  Column(horizontalAlignment = Alignment.Start) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    Text(
      text = value,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = TextPrimary,
    )
  }
}

@Composable
private fun RankingRow(rank: Int, entry: CoverageRankingEntry) {
  Surface(
    shape = BlueDesignTokens.TileShape,
    color = if (entry.isLocal) ElectricBlueContainer.copy(alpha = 0.35f) else MidnightSurface,
    border =
      BorderStroke(
        BlueDesignTokens.HairlineBorder,
        if (entry.isLocal) ElectricBlueBright.copy(alpha = 0.45f) else MidnightOutlineSubtle,
      ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "#$rank",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = if (rank == 1) StatusConnected else CyanAccent,
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = if (entry.isLocal) "${entry.displayName} (Tú)" else entry.displayName,
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
          color = TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val sourceTag =
          when {
            entry.isLocal -> "Tú"
            entry.source == CoverageSource.BLUETOOTH_MESH -> "Bluetooth"
            else -> "Mundial"
          }
        Text(
          text = "$sourceTag • ${entry.bridgeNodesCount} puente(s) • ${entry.localRadiusMeters} m alcance",
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
        )
      }
      Text(
        text = String.format(Locale.US, "%.2f km²", entry.coverageAreaKm2),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        color = TextPrimary,
      )
    }
  }
}
