package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.bridge.BridgeNodeInfo
import com.example.comms.CoverageRankingEntry
import com.example.comms.CoverageSource
import com.example.comms.WebMercator
import com.example.comms.WorldMapTileCache
import com.example.ui.designsystem.BlueDesignTokens
import com.example.ui.designsystem.BlueStatusChip
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutlineSubtle
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Interactive worldwide Web Mercator coverage map backed by cached dark-mode tiles
 * (works offline with a crisp coordinate graticule fallback), real meter-scaled
 * coverage circles, true lat/lon bridge links, and tap-to-inspect node details.
 */
@Composable
fun WorldCoverageMap(
  hasLocalFix: Boolean,
  localLatitude: Double,
  localLongitude: Double,
  entries: List<CoverageRankingEntry>,
  bridgeNodes: List<BridgeNodeInfo>,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val tileCache = remember { WorldMapTileCache(context.applicationContext) }
  DisposableEffect(tileCache) {
    onDispose { tileCache.release() }
  }
  val tileRevision by tileCache.tileRevision.collectAsStateWithLifecycle()

  var centerLat by remember {
    mutableDoubleStateOf(if (hasLocalFix) localLatitude else 20.0)
  }
  var centerLon by remember {
    mutableDoubleStateOf(if (hasLocalFix) localLongitude else -40.0)
  }
  var zoom by remember {
    mutableDoubleStateOf(if (hasLocalFix) 13.5 else 2.3)
  }
  var hasAutoCenteredOnFix by remember { mutableStateOf(hasLocalFix) }
  var selectedNode by remember { mutableStateOf<CoverageRankingEntry?>(null) }

  LaunchedEffect(hasLocalFix) {
    if (hasLocalFix && !hasAutoCenteredOnFix) {
      centerLat = localLatitude
      centerLon = localLongitude
      zoom = 13.5
      hasAutoCenteredOnFix = true
    }
  }

  val geoEntries = remember(entries) { entries.filter { it.hasLocation } }
  val nodeLookup = remember(geoEntries) { geoEntries.associateBy { it.nodeId } }
  val remoteBridgesCount = remember(bridgeNodes) { bridgeNodes.size }
  val globalNodesCount = remember(geoEntries) { geoEntries.count { it.source == CoverageSource.GLOBAL && !it.isLocal } }

  // Store projected node screen points for tap hit-testing without triggering Canvas recomposition
  val lastProjectedPoints = remember { ArrayList<Pair<CoverageRankingEntry, Offset>>() }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .background(MidnightSurface)
        .pointerInput(Unit) {
          detectTransformGestures { _, pan, gestureZoom, _ ->
            val nextZoom = (zoom + ln(gestureZoom.toDouble()) / ln(2.0)).coerceIn(2.0, 17.0)
            val centerWX = WebMercator.lonToWorldX(centerLon, nextZoom) - pan.x
            val centerWY = WebMercator.latToWorldY(centerLat, nextZoom) - pan.y
            zoom = nextZoom
            centerLon = WebMercator.worldXToLon(centerWX, nextZoom)
            centerLat = WebMercator.worldYToLat(centerWY, nextZoom)
          }
        }
        .pointerInput(geoEntries) {
          detectTapGestures { tapOffset ->
            val hit =
              lastProjectedPoints.minByOrNull { (_, pt) -> hypot(pt.x - tapOffset.x, pt.y - tapOffset.y) }
            selectedNode =
              if (hit != null && hypot(hit.second.x - tapOffset.x, hit.second.y - tapOffset.y) <= 44.dp.toPx()) {
                hit.first
              } else {
                null
              }
          }
        }
        .testTag("coverage_map_canvas"),
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      // Read revision to trigger redraw when newly downloaded tiles arrive
      @Suppress("UNUSED_EXPRESSION")
      tileRevision

      val w = size.width
      val h = size.height
      val zInt = zoom.roundToInt().coerceIn(2, 17)
      val scaleFactor = Math.pow(2.0, zoom - zInt)
      val tileDrawPx = WebMercator.TILE_SIZE * scaleFactor
      val centerWX = WebMercator.lonToWorldX(centerLon, zoom)
      val centerWY = WebMercator.latToWorldY(centerLat, zoom)
      val originWX = centerWX - w / 2.0
      val originWY = centerWY - h / 2.0

      // 1) Crisp dark coordinate graticule fallback (always visible if tiles aren't cached)
      val gridStepDeg =
        when {
          zoom >= 13.0 -> 0.01
          zoom >= 10.0 -> 0.1
          zoom >= 7.0 -> 1.0
          zoom >= 4.0 -> 10.0
          else -> 30.0
        }
      val rawMinLon = WebMercator.unwrappedWorldXToLon(originWX, zoom)
      val rawMaxLon = WebMercator.unwrappedWorldXToLon(originWX + w, zoom)
      val worldWidthPx = WebMercator.worldSize(zoom)
      if (rawMaxLon > rawMinLon) {
        var gLon = floor(rawMinLon / gridStepDeg) * gridStepDeg
        val clampedMaxLon = rawMaxLon.coerceAtMost(rawMinLon + 720.0)
        while (gLon <= clampedMaxLon + gridStepDeg) {
          val x = (((gLon + 180.0) / 360.0) * worldWidthPx - originWX).toFloat()
          if (x in -2f..(w + 2f)) {
            drawLine(Color(0xFF142035), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
          }
          gLon += gridStepDeg
        }
      }
      val maxLat = WebMercator.worldYToLat(originWY, zoom)
      val minLat = WebMercator.worldYToLat(originWY + h, zoom)
      var gLat = floor(minLat / gridStepDeg) * gridStepDeg
      while (gLat <= maxLat + gridStepDeg) {
        val y = (WebMercator.latToWorldY(gLat, zoom) - originWY).toFloat()
        if (y in -2f..(h + 2f)) {
          drawLine(Color(0xFF142035), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        gLat += gridStepDeg
      }

      // 2) Real worldwide dark raster tiles (memory + disk cache, async fetch when online)
      val maxTileIdx = 1 shl zInt
      val startTileX = floor(originWX / tileDrawPx).toInt() - 1
      val endTileX = ceil((originWX + w) / tileDrawPx).toInt() + 1
      val startTileY = floor(originWY / tileDrawPx).toInt().coerceAtLeast(0)
      val endTileY = ceil((originWY + h) / tileDrawPx).toInt().coerceAtMost(maxTileIdx - 1)

      for (tx in startTileX..endTileX) {
        for (ty in startTileY..endTileY) {
          val bmp = tileCache.getTile(zInt, tx, ty, allowNetwork = true) ?: continue
          val left = (tx * tileDrawPx - originWX).roundToInt()
          val top = (ty * tileDrawPx - originWY).roundToInt()
          val drawSize = ceil(tileDrawPx).toInt() + 1
          drawImage(
            image = bmp.asImageBitmap(),
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(drawSize, drawSize),
          )
        }
      }

      // Helper to project lat/lon into Canvas coordinates
      fun project(lat: Double, lon: Double): Offset {
        val wx = WebMercator.lonToWorldX(lon, zoom)
        val wy = WebMercator.latToWorldY(lat, zoom)
        return Offset((wx - originWX).toFloat(), (wy - originWY).toFloat())
      }

      // 3) Draw real bridge connection polylines between linked geolocated nodes
      val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
      geoEntries.forEach { node ->
        val start = project(node.latitude, node.longitude)
        node.connectedNodeIds.forEach { targetId ->
          val target = nodeLookup[targetId] ?: return@forEach
          if (target.nodeId == node.nodeId) return@forEach
          val end = project(target.latitude, target.longitude)
          drawLine(
            color = StatusConnected.copy(alpha = 0.72f),
            start = start,
            end = end,
            strokeWidth = 2.6f,
            pathEffect = dash,
          )
        }
      }

      // 4) Draw geographically scaled coverage circles and node markers
      lastProjectedPoints.clear()
      geoEntries.forEach { node ->
        val pt = project(node.latitude, node.longitude)
        lastProjectedPoints.add(node to pt)

        val accent =
          when {
            node.isLocal -> ElectricBlue
            node.source == CoverageSource.BLUETOOTH_MESH -> StatusConnected
            else -> CyanAccent
          }
        val radiusPx =
          WebMercator.metersToPixels(node.localRadiusMeters.toDouble(), node.latitude, zoom)
            .toFloat()
            .coerceIn(10.dp.toPx(), minOf(w, h) * 0.85f)

        drawCircle(color = accent.copy(alpha = 0.14f), radius = radiusPx, center = pt)
        drawCircle(
          color = accent.copy(alpha = 0.58f),
          radius = radiusPx,
          center = pt,
          style = Stroke(width = if (node.isLocal) 2.2f else 1.5f, pathEffect = if (node.bridgeNodesCount > 0) dash else null),
        )

        val isSelected = selectedNode?.nodeId == node.nodeId
        val markerOuter = if (isSelected) 12.dp.toPx() else 8.dp.toPx()
        drawCircle(color = accent.copy(alpha = 0.30f), radius = markerOuter + 6.dp.toPx(), center = pt)
        drawCircle(color = Color.White, radius = markerOuter, center = pt)
        drawCircle(color = accent, radius = markerOuter - 2.5.dp.toPx(), center = pt)
      }
    }

    // Top-left live status pill
    BlueStatusChip(
      label =
        buildString {
          append(if (globalNodesCount > 0) "$globalNodesCount mundial(es)" else "Mapa mundial")
          if (remoteBridgesCount > 0) append(" • $remoteBridgesCount puente(s)")
        },
      accentColor = if (globalNodesCount > 0 || remoteBridgesCount > 0) StatusConnected else CyanAccent,
      modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
    )

    // Selected node info card
    selectedNode?.let { node ->
      Surface(
        shape = BlueDesignTokens.CardShape,
        color = MidnightBackground.copy(alpha = 0.94f),
        border = BorderStroke(BlueDesignTokens.HairlineBorder, MidnightOutlineSubtle),
        modifier =
          Modifier.align(Alignment.BottomStart)
            .padding(start = 12.dp, bottom = 12.dp, end = 70.dp)
            .testTag("map_selected_node_card"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val tag =
              when {
                node.isLocal -> "Tú"
                node.source == CoverageSource.BLUETOOTH_MESH -> "Bluetooth"
                else -> "Mundial"
              }
            Text(
              text = "${node.displayName} ($tag)",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text =
                String.format(
                  Locale.US,
                  "%d m • %.2f km² • %d puente(s) • %d salto(s)",
                  node.localRadiusMeters,
                  node.coverageAreaKm2,
                  node.bridgeNodesCount,
                  node.maxHopCount,
                ),
              style = MaterialTheme.typography.labelSmall,
              color = TextSecondary,
            )
          }
          IconButton(onClick = { selectedNode = null }) {
            Icon(Icons.Rounded.Close, contentDescription = "Cerrar detalle", tint = TextMuted)
          }
        }
      }
    }

    // Minimal right-side map controls (+, -, World view, My Location)
    Column(
      modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.88f)) {
        IconButton(onClick = { zoom = (zoom + 1.0).coerceAtMost(17.0) }) {
          Icon(Icons.Rounded.Add, contentDescription = "Acercar", tint = TextPrimary)
        }
      }
      Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.88f)) {
        IconButton(onClick = { zoom = (zoom - 1.0).coerceAtLeast(2.0) }) {
          Icon(Icons.Rounded.Remove, contentDescription = "Alejar", tint = TextPrimary)
        }
      }
      Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.88f)) {
        IconButton(
          onClick = {
            centerLat = 20.0
            centerLon = -20.0
            zoom = 2.2
          },
          modifier = Modifier.testTag("map_world_view_button"),
        ) {
          Icon(Icons.Rounded.Public, contentDescription = "Vista mundial", tint = CyanAccent)
        }
      }
      Surface(shape = CircleShape, color = MidnightBackground.copy(alpha = 0.88f)) {
        IconButton(
          onClick = {
            if (hasLocalFix) {
              centerLat = localLatitude
              centerLon = localLongitude
              zoom = 14.5
            } else {
              val first = geoEntries.firstOrNull()
              if (first != null) {
                centerLat = first.latitude
                centerLon = first.longitude
                zoom = 11.0
              }
            }
          },
          modifier = Modifier.testTag("map_recenter_button"),
        ) {
          Icon(Icons.Rounded.MyLocation, contentDescription = "Mi ubicación", tint = ElectricBlue)
        }
      }
    }

    // Subtle attribution pill required for OSM / Carto tiles
    Text(
      text = "© OpenStreetMap © CARTO",
      style = MaterialTheme.typography.labelSmall,
      color = TextMuted.copy(alpha = 0.72f),
      modifier =
        Modifier.align(Alignment.TopEnd)
          .padding(10.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(MidnightBackground.copy(alpha = 0.55f))
          .padding(horizontal = 6.dp, vertical = 2.dp),
    )
  }
}
