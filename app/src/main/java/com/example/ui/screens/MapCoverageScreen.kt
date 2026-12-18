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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.bridge.BridgeNodeInfo
import com.example.comms.CoverageRankingEntry
import com.example.comms.LocationCoverageUiState
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueScreenShell
import com.example.ui.designsystem.BlueSectionHeader
import com.example.ui.designsystem.BlueStatusChip
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
  modifier: Modifier = Modifier,
) {
  var selectedMode by remember { mutableStateOf(0) } // 0 = Mapa, 1 = Ranking
  var showShareDialog by remember { mutableStateOf(false) }
  var mapZoom by remember { mutableFloatStateOf(1f) }
  var mapOffset by remember { mutableStateOf(Offset.Zero) }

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
        // Interactive Coverage & Location Canvas Map
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .weight(1f)
              .clip(RoundedCornerShape(24.dp))
              .background(MidnightSurface)
              .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                  mapZoom = (mapZoom * zoom).coerceIn(0.6f, 3.2f)
                  mapOffset += pan
                }
              }
              .testTag("coverage_map_canvas"),
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val center = Offset(w / 2f + mapOffset.x, h / 2f + mapOffset.y)

            // Subtle cartographic grid
            val step = (44.dp.toPx() * mapZoom).coerceAtLeast(24f)
            var gx = center.x % step
            while (gx < w) {
              drawLine(Color(0xFF142035), Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
              gx += step
            }
            var gy = center.y % step
            while (gy < h) {
              drawLine(Color(0xFF142035), Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
              gy += step
            }

            // Concentric range rings (multi-hop estimate)
            val baseRadius = (minOf(w, h) * 0.16f) * mapZoom
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            listOf(1f to 0.25f, 2f to 0.14f, 3f to 0.08f).forEach { (mult, alpha) ->
              val r = baseRadius * mult
              drawCircle(
                color = ElectricBlue.copy(alpha = alpha * 0.45f),
                radius = r,
                center = center,
              )
              drawCircle(
                color = CyanAccent.copy(alpha = alpha + 0.18f),
                radius = r,
                center = center,
                style = Stroke(width = 1.5f, pathEffect = if (mult > 1f) dash else null),
              )
            }

            // Plot real remote bridge / mesh nodes around center
            val remoteBridges = bridgeNodes.filter { !it.isLocal }
            val count = remoteBridges.size
            if (count > 0) {
              val ringDist = (baseRadius * 1.45f).coerceAtLeast(64f)
              remoteBridges.forEachIndexed { idx, _ ->
                val angle = (2.0 * PI * idx / count) - (PI / 2.0)
                val nodePt =
                  Offset(
                    x = center.x + (cos(angle) * ringDist).toFloat(),
                    y = center.y + (sin(angle) * ringDist).toFloat(),
                  )
                drawLine(
                  color = StatusConnected.copy(alpha = 0.65f),
                  start = center,
                  end = nodePt,
                  strokeWidth = 2.5f,
                )
                drawCircle(
                  color = StatusConnected.copy(alpha = 0.22f),
                  radius = 18.dp.toPx() * mapZoom.coerceAtMost(1.4f),
                  center = nodePt,
                )
                drawCircle(color = StatusConnected, radius = 6.dp.toPx(), center = nodePt)
              }
            }

            // Local device marker
            drawCircle(color = ElectricBlue.copy(alpha = 0.28f), radius = 18.dp.toPx(), center = center)
            drawCircle(color = Color.White, radius = 8.dp.toPx(), center = center)
            drawCircle(color = ElectricBlue, radius = 5.5.dp.toPx(), center = center)
          }

          // Top-left live status badge
          BlueStatusChip(
            label =
              if (bridgeNodes.count { !it.isLocal } == 0) "Solo tu nodo"
              else "${bridgeNodes.count { !it.isLocal }} puente(s) conectado(s)",
            accentColor = if (bridgeNodes.any { !it.isLocal }) StatusConnected else CyanAccent,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
          )

          // Right minimal zoom/recenter controls
          Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.85f)) {
              IconButton(onClick = { mapZoom = (mapZoom * 1.25f).coerceAtMost(3.2f) }) {
                Icon(Icons.Rounded.Add, contentDescription = "Acercar", tint = TextPrimary)
              }
            }
            Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.85f)) {
              IconButton(onClick = { mapZoom = (mapZoom * 0.8f).coerceAtLeast(0.6f) }) {
                Icon(Icons.Rounded.Remove, contentDescription = "Alejar", tint = TextPrimary)
              }
            }
            Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.85f)) {
              IconButton(
                onClick = {
                  mapZoom = 1f
                  mapOffset = Offset.Zero
                }
              ) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "Centrar", tint = CyanAccent)
              }
            }
          }
        }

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
                label = "Alcance est.",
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
                label = "Radio",
                value = if (profile?.supportsBleCodedPhy == true) "Coded PHY" else "Estándar",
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
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "Compartir cobertura (internet)",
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
            }
          }

          item { BlueSectionHeader(title = "Ranking de cobertura", count = coverageState.rankingEntries.size) }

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
      title = { Text("Transmisión de cobertura", color = TextPrimary) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              "Envío automático por internet",
              style = MaterialTheme.typography.bodyMedium,
              color = TextPrimary,
              modifier = Modifier.weight(1f),
            )
            Switch(checked = coverageShareEnabled, onCheckedChange = onToggleCoverageShare)
          }
          Text(
            text =
              "Opcional y desactivable. Transmite el alcance estimado de tu teléfono + puentes conectados. " +
                "Sin servidor externo, el ranking igual se comparte entre nodos por Bluetooth.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
          )
          OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            singleLine = true,
            label = { Text("Servidor HTTPS de ranking (opcional)") },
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
        Text(
          text = "${entry.bridgeNodesCount} puente(s) • ${entry.localRadiusMeters} m alcance",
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
