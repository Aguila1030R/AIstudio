package com.example.comms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Pure Web Mercator math helpers for worldwide Slippy Map rendering.
 */
object WebMercator {
  const val TILE_SIZE = 256.0
  const val MAX_LAT = 85.05112878

  fun clampLat(lat: Double): Double = lat.coerceIn(-MAX_LAT, MAX_LAT)

  fun wrapLon(lon: Double): Double {
    var v = lon
    while (v < -180.0) v += 360.0
    while (v > 180.0) v -= 360.0
    return v
  }

  fun worldSize(zoom: Double): Double = TILE_SIZE * 2.0.pow(zoom)

  fun lonToWorldX(lon: Double, zoom: Double): Double =
    ((wrapLon(lon) + 180.0) / 360.0) * worldSize(zoom)

  fun latToWorldY(lat: Double, zoom: Double): Double {
    val rad = Math.toRadians(clampLat(lat))
    val n = ln(tan(rad) + 1.0 / cos(rad))
    return ((1.0 - n / PI) / 2.0) * worldSize(zoom)
  }

  fun worldXToLon(wx: Double, zoom: Double): Double =
    wrapLon(unwrappedWorldXToLon(wx, zoom))

  fun unwrappedWorldXToLon(wx: Double, zoom: Double): Double =
    (wx / worldSize(zoom)) * 360.0 - 180.0

  fun worldYToLat(wy: Double, zoom: Double): Double {
    val ws = worldSize(zoom)
    val n = PI - 2.0 * PI * (wy / ws).coerceIn(0.0, 1.0)
    return Math.toDegrees(atan(sinh(n)))
  }

  fun metersToPixels(meters: Double, lat: Double, zoom: Double): Double {
    val latRad = Math.toRadians(clampLat(lat))
    val metersPerPixel = (156543.03392 * cos(latRad)) / 2.0.pow(zoom)
    return if (metersPerPixel > 0.0) meters / metersPerPixel else 0.0
  }
}

/**
 * Lightweight two-tier (memory LRU + disk cache) worldwide dark map tile loader.
 * Downloads tiles opportunistically when online and silently falls back to cached
 * tiles / cartographic grid when offline so nothing else in BlueChat is affected.
 */
class WorldMapTileCache(context: Context) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val cacheDir = File(context.cacheDir, "world_map_tiles").apply { mkdirs() }
  private val memCache = LruCache<String, Bitmap>(80)
  private val inFlight = Collections.synchronizedSet(mutableSetOf<String>())
  private val failedRecently = Collections.synchronizedMap(mutableMapOf<String, Long>())

  private val _tileRevision = MutableStateFlow(0L)
  val tileRevision: StateFlow<Long> = _tileRevision.asStateFlow()

  fun getTile(z: Int, x: Int, y: Int, allowNetwork: Boolean = true): Bitmap? {
    val maxIdx = (1 shl z)
    if (y < 0 || y >= maxIdx) return null
    val wrappedX = ((x % maxIdx) + maxIdx) % maxIdx
    val key = "${z}_${wrappedX}_${y}"

    memCache.get(key)?.let { return it }

    if (inFlight.add(key)) {
      scope.launch {
        try {
          val diskFile = File(cacheDir, "$key.png")
          if (diskFile.exists() && diskFile.length() > 128L) {
            val diskBmp = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
            if (diskBmp != null) {
              memCache.put(key, diskBmp)
              _tileRevision.value = _tileRevision.value + 1L
              return@launch
            } else {
              runCatching { diskFile.delete() }
            }
          }

          if (allowNetwork) {
            val lastFail = failedRecently[key] ?: 0L
            if (System.currentTimeMillis() - lastFail > 30_000L) {
              val downloaded = downloadTileBytes(z, wrappedX, y)
              if (downloaded != null && downloaded.size > 128) {
                val bmp =
                  runCatching { BitmapFactory.decodeByteArray(downloaded, 0, downloaded.size) }
                    .getOrNull()
                if (bmp != null) {
                  memCache.put(key, bmp)
                  runCatching {
                    FileOutputStream(diskFile).use { it.write(downloaded) }
                  }
                  trimDiskCacheIfNeeded()
                  failedRecently.remove(key)
                  _tileRevision.value = _tileRevision.value + 1L
                } else {
                  failedRecently[key] = System.currentTimeMillis()
                }
              } else {
                failedRecently[key] = System.currentTimeMillis()
              }
            }
          }
        } finally {
          inFlight.remove(key)
        }
      }
    }
    return null
  }

  fun release() {
    scope.cancel()
  }

  private fun downloadTileBytes(z: Int, x: Int, y: Int): ByteArray? {
    val urls =
      listOf(
        "https://a.basemaps.cartocdn.com/dark_all/$z/$x/$y.png",
        "https://tile.openstreetmap.org/$z/$x/$y.png",
      )
    for (u in urls) {
      val bytes =
        runCatching {
          val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 6_000
            setRequestProperty("User-Agent", "BlueChatAndroid/5.0 (coverage-map)")
          }
          try {
            if (conn.responseCode in 200..299) {
              conn.inputStream.use { it.readBytes() }
            } else null
          } finally {
            conn.disconnect()
          }
        }.getOrNull()
      if (bytes != null && bytes.size > 128) return bytes
    }
    return null
  }

  private fun trimDiskCacheIfNeeded() {
    runCatching {
      val files = cacheDir.listFiles() ?: return
      if (files.size > 350) {
        files.sortedBy { it.lastModified() }.take(files.size - 280).forEach { it.delete() }
      }
    }
  }
}
