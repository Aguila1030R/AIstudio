package com.example.remotecontrol

import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaCodecList
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import androidx.core.content.ContextCompat
import com.example.bluetooth.BlueChatNotifications
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object RemoteProjectionBridge {
  @Volatile var onEncodedFrame: ((bytes: ByteArray, width: Int, height: Int, quality: Int, fps: Int, codec: String) -> Unit)? = null
  @Volatile var onStateChanged: ((active: Boolean, reason: String?) -> Unit)? = null
  @Volatile var queryTargetProfile: (() -> AdaptiveQualityProfile)? = null

  fun detectCodecLabel(): String {
    val hasHardwareAvc =
      runCatching {
          MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any {
            it.isEncoder && it.supportedTypes.any { type -> type.equals("video/avc", ignoreCase = true) }
          }
        }
        .getOrDefault(false)
    return if (hasHardwareAvc) {
      "MediaProjection + Adaptive JPEG (H.264 HW listo)"
    } else {
      "MediaProjection + Adaptive JPEG"
    }
  }
}

class RemoteScreenProjectionService : Service() {

  private var mediaProjection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var imageReader: ImageReader? = null
  private var captureThread: HandlerThread? = null
  private var captureHandler: Handler? = null

  private val isRunning = AtomicBoolean(false)
  private val frameSequence = AtomicInteger(0)
  @Volatile private var lastCaptureMs = 0L
  @Volatile private var currentWidth = 0
  @Volatile private var currentHeight = 0

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_PROJECTION) {
      stopProjection("Transmisión de pantalla detenida.")
      return START_NOT_STICKY
    }

    val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
    val dataIntent: Intent? =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent?.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
      } else {
        @Suppress("DEPRECATION")
        intent?.getParcelableExtra(EXTRA_DATA_INTENT)
      }
    val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty()

    if (resultCode != Activity.RESULT_OK || dataIntent == null) {
      stopProjection("Autorización de MediaProjection cancelada o inválida.")
      return START_NOT_STICKY
    }

    val stopIntent =
      Intent(this, RemoteScreenProjectionService::class.java).apply {
        action = ACTION_STOP_PROJECTION
      }
    val stopPending =
      PendingIntent.getService(
        this,
        2002,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notification = BlueChatNotifications.buildScreenProjectionNotification(this, peerName, stopPending)

    val fgsStarted =
      runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
              PROJECTION_NOTIFICATION_ID,
              notification,
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
          } else {
            startForeground(PROJECTION_NOTIFICATION_ID, notification)
          }
          true
        }
        .getOrDefault(false)

    if (!fgsStarted) {
      stopProjection("No se pudo iniciar el servicio foreground de MediaProjection.")
      return START_NOT_STICKY
    }

    val mgr = getSystemService(MediaProjectionManager::class.java)
    val projection =
      runCatching { mgr?.getMediaProjection(resultCode, dataIntent) }.getOrNull()
    if (projection == null) {
      stopProjection("MediaProjection no disponible en este dispositivo.")
      return START_NOT_STICKY
    }

    releaseProjectionOnly()
    mediaProjection = projection
    isRunning.set(true)

    val thread = HandlerThread("BlueRemoteScreenCapture").apply { start() }
    captureThread = thread
    captureHandler = Handler(thread.looper)

    projection.registerCallback(
      object : MediaProjection.Callback() {
        override fun onStop() {
          stopProjection("Android detuvo la captura de pantalla.")
        }
      },
      captureHandler,
    )

    val initialProfile = RemoteProjectionBridge.queryTargetProfile?.invoke() ?: AdaptiveQualityProfile.BALANCED
    setupVirtualDisplayForProfile(initialProfile)
    RemoteProjectionBridge.onStateChanged?.invoke(true, null)

    return START_NOT_STICKY
  }

  private fun setupVirtualDisplayForProfile(profile: AdaptiveQualityProfile) {
    val metrics = resources.displayMetrics
    val rawW = metrics.widthPixels.coerceAtLeast(360)
    val rawH = metrics.heightPixels.coerceAtLeast(640)
    val shortSide = minOf(rawW, rawH).toFloat()
    val scale = (profile.maxShortSidePx.toFloat() / shortSide).coerceAtMost(1f)
    val targetW = ((rawW * scale).toInt() / 2) * 2
    val targetH = ((rawH * scale).toInt() / 2) * 2

    if (targetW == currentWidth && targetH == currentHeight && imageReader != null) return

    virtualDisplay?.release()
    virtualDisplay = null
    imageReader?.close()
    imageReader = null

    currentWidth = targetW.coerceAtLeast(160)
    currentHeight = targetH.coerceAtLeast(240)

    val reader =
      ImageReader.newInstance(currentWidth, currentHeight, PixelFormat.RGBA_8888, 2)
    reader.setOnImageAvailableListener(
      { r ->
        if (!isRunning.get()) return@setOnImageAvailableListener
        val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
        try {
          val liveProfile =
            RemoteProjectionBridge.queryTargetProfile?.invoke() ?: AdaptiveQualityProfile.BALANCED
          val minIntervalMs = (1000L / liveProfile.targetFps.coerceAtLeast(1)).coerceAtLeast(140L)
          val now = System.currentTimeMillis()
          if (now - lastCaptureMs < minIntervalMs) {
            return@setOnImageAvailableListener
          }
          lastCaptureMs = now

          val plane = image.planes.firstOrNull() ?: return@setOnImageAvailableListener
          val buffer = plane.buffer
          val pixelStride = plane.pixelStride
          val rowStride = plane.rowStride
          val rowPadding = rowStride - pixelStride * currentWidth
          val fullBitmap =
            Bitmap.createBitmap(
              currentWidth + rowPadding / pixelStride,
              currentHeight,
              Bitmap.Config.ARGB_8888,
            )
          fullBitmap.copyPixelsFromBuffer(buffer)
          val croppedBitmap =
            if (rowPadding > 0) {
              Bitmap.createBitmap(fullBitmap, 0, 0, currentWidth, currentHeight).also {
                fullBitmap.recycle()
              }
            } else {
              fullBitmap
            }

          val out = ByteArrayOutputStream()
          var q = liveProfile.jpegQuality
          croppedBitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
          var jpegBytes = out.toByteArray()
          // Guarantee each Bluetooth packet stays well below 256 KB wire limit (~95 KB target)
          if (jpegBytes.size > 95_000) {
            out.reset()
            q = (q - 15).coerceAtLeast(22)
            croppedBitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
            jpegBytes = out.toByteArray()
          }
          val encodedW = croppedBitmap.width
          val encodedH = croppedBitmap.height
          croppedBitmap.recycle()

          if (jpegBytes.size <= 140_000) {
            frameSequence.incrementAndGet()
            RemoteProjectionBridge.onEncodedFrame?.invoke(
              jpegBytes,
              encodedW,
              encodedH,
              q,
              liveProfile.targetFps,
              RemoteProjectionBridge.detectCodecLabel(),
            )
          }

          // Reconfigure VirtualDisplay dimensions when Bluetooth congestion steps profile down/up
          if (liveProfile.maxShortSidePx != profile.maxShortSidePx) {
            captureHandler?.post {
              if (isRunning.get()) setupVirtualDisplayForProfile(liveProfile)
            }
          }
        } catch (_: Throwable) {
          // Skip transient frame errors cleanly without crashing capture thread
        } finally {
          image.close()
        }
      },
      captureHandler,
    )
    imageReader = reader

    val density = metrics.densityDpi.coerceAtLeast(120)
    virtualDisplay =
      mediaProjection?.createVirtualDisplay(
        "BlueRemoteScreen",
        currentWidth,
        currentHeight,
        density,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        reader.surface,
        null,
        captureHandler,
      )
  }

  private fun releaseProjectionOnly() {
    isRunning.set(false)
    runCatching { virtualDisplay?.release() }
    virtualDisplay = null
    runCatching { imageReader?.close() }
    imageReader = null
    runCatching { mediaProjection?.stop() }
    mediaProjection = null
    captureThread?.quitSafely()
    captureThread = null
    captureHandler = null
    currentWidth = 0
    currentHeight = 0
  }

  private fun stopProjection(reason: String) {
    releaseProjectionOnly()
    RemoteProjectionBridge.onStateChanged?.invoke(false, reason)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
    stopSelf()
  }

  override fun onDestroy() {
    releaseProjectionOnly()
    RemoteProjectionBridge.onStateChanged?.invoke(false, null)
    super.onDestroy()
  }

  companion object {
    private const val PROJECTION_NOTIFICATION_ID = 2002
    const val ACTION_START_PROJECTION = "com.example.action.START_REMOTE_PROJECTION"
    const val ACTION_STOP_PROJECTION = "com.example.action.STOP_REMOTE_PROJECTION"
    private const val EXTRA_RESULT_CODE = "extra_result_code"
    private const val EXTRA_DATA_INTENT = "extra_data_intent"
    private const val EXTRA_PEER_NAME = "extra_peer_name"

    fun start(context: Context, resultCode: Int, data: Intent, peerName: String) {
      val intent =
        Intent(context, RemoteScreenProjectionService::class.java).apply {
          action = ACTION_START_PROJECTION
          putExtra(EXTRA_RESULT_CODE, resultCode)
          putExtra(EXTRA_DATA_INTENT, data)
          putExtra(EXTRA_PEER_NAME, peerName)
        }
      runCatching { ContextCompat.startForegroundService(context, intent) }
    }

    fun stop(context: Context) {
      val intent =
        Intent(context, RemoteScreenProjectionService::class.java).apply {
          action = ACTION_STOP_PROJECTION
        }
      runCatching { context.stopService(intent) }
    }

    fun encodeFrameBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
  }
}
