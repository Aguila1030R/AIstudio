package com.example.comms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Size
import androidx.core.content.ContextCompat
import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BluetoothPermissions
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CallPhase {
  IDLE,
  OUTGOING_RINGING,
  INCOMING_RINGING,
  CONNECTED,
}

data class CallUiState(
  val phase: CallPhase = CallPhase.IDLE,
  val callId: String = "",
  val peerAddress: String = "",
  val peerName: String = "",
  val isVideo: Boolean = false,
  val isMuted: Boolean = false,
  val isCameraEnabled: Boolean = true,
  val cameraLens: String = "FRONT",
  val isCameraActive: Boolean = false,
  val elapsedSeconds: Long = 0L,
  val statusMessage: String = "Sin llamada activa",
  val remoteVideoFrame: Bitmap? = null,
  val localVideoFrame: Bitmap? = null,
)

/**
 * Real Voice & Video call coordinator over connected Bluetooth RFCOMM peers.
 * Streams 8 kHz PCM audio and throttled adaptive JPEG video frames with full
 * signaling (invite / accept / reject / hangup).
 */
class CallManager(
  private val context: Context,
  private val getLocalName: () -> String,
  private val sendPacketToPeer: (peerAddress: String, packet: BlueChatPacket) -> Boolean,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val _uiState = MutableStateFlow(CallUiState())
  val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

  private var audioJob: Job? = null
  private var playbackJob: Job? = null
  private var timerJob: Job? = null
  private val audioLock = Any()
  private var audioTrack: AudioTrack? = null
  private var audioTrackSampleRate: Int = 0
  private val incomingAudioChannel =
    Channel<Pair<Int, ByteArray>>(capacity = 24, onBufferOverflow = BufferOverflow.DROP_OLDEST)
  @Volatile private var lastVideoSentMs: Long = 0L

  @Volatile private var cameraDevice: CameraDevice? = null
  @Volatile private var captureSession: CameraCaptureSession? = null
  @Volatile private var cameraImageReader: ImageReader? = null
  @Volatile private var cameraThread: HandlerThread? = null
  @Volatile private var cameraHandler: Handler? = null
  private val isCameraStarting = AtomicBoolean(false)
  private val isEncodingFrame = AtomicBoolean(false)
  @Volatile private var activeSensorOrientation: Int = 90
  @Volatile private var activeIsFrontLens: Boolean = true

  fun startOutgoingCall(peerAddress: String, peerName: String, isVideo: Boolean): Boolean {
    if (_uiState.value.phase != CallPhase.IDLE) return false
    val callId = UUID.randomUUID().toString()
    val sent =
      sendPacketToPeer(
        peerAddress,
        BlueChatPacket.CallInvite(callId = callId, callerName = getLocalName(), isVideo = isVideo),
      )
    if (!sent) {
      _uiState.value =
        _uiState.value.copy(statusMessage = "Conecta con $peerName antes de iniciar la llamada.")
      return false
    }
    _uiState.value =
      CallUiState(
        phase = CallPhase.OUTGOING_RINGING,
        callId = callId,
        peerAddress = peerAddress,
        peerName = peerName,
        isVideo = isVideo,
        isCameraEnabled = isVideo,
        statusMessage = if (isVideo) "Llamando con video…" else "Llamando…",
      )
    return true
  }

  fun acceptIncomingCall() {
    val cur = _uiState.value
    if (cur.phase != CallPhase.INCOMING_RINGING) return
    sendPacketToPeer(cur.peerAddress, BlueChatPacket.CallAccept(cur.callId))
    beginActiveSession(cur.callId, cur.peerAddress, cur.peerName, cur.isVideo)
  }

  fun rejectIncomingCall(reason: String = "Rechazada") {
    val cur = _uiState.value
    if (cur.phase != CallPhase.INCOMING_RINGING) return
    sendPacketToPeer(cur.peerAddress, BlueChatPacket.CallReject(cur.callId, reason))
    endSession("Llamada rechazada")
  }

  fun hangup() {
    val cur = _uiState.value
    if (cur.phase != CallPhase.IDLE && cur.peerAddress.isNotBlank()) {
      sendPacketToPeer(cur.peerAddress, BlueChatPacket.CallHangup(cur.callId))
    }
    endSession("Llamada finalizada")
  }

  fun toggleMute() {
    val cur = _uiState.value
    _uiState.value = cur.copy(isMuted = !cur.isMuted)
  }

  fun toggleCamera() {
    val cur = _uiState.value
    val nextEnabled = !cur.isCameraEnabled
    _uiState.value =
      cur.copy(
        isCameraEnabled = nextEnabled,
        localVideoFrame = if (nextEnabled) cur.localVideoFrame else null,
      )
    if (cur.phase == CallPhase.CONNECTED && cur.isVideo) {
      if (nextEnabled) {
        startCameraCapture(cur.cameraLens)
      } else {
        stopCameraCapture()
      }
    }
  }

  fun switchCamera() {
    val cur = _uiState.value
    if (!cur.isVideo) return
    val nextLens = if (cur.cameraLens == "FRONT") "BACK" else "FRONT"
    _uiState.value = cur.copy(cameraLens = nextLens)
    if (cur.phase == CallPhase.CONNECTED && cur.isCameraEnabled) {
      startCameraCapture(nextLens)
    }
  }

  /**
   * Encodes and transmits a throttled low-bandwidth camera frame during an active
   * video call (adaptive to Bluetooth RFCOMM throughput).
   */
  fun sendLocalVideoFrame(bitmap: Bitmap) {
    val cur = _uiState.value
    if (cur.phase != CallPhase.CONNECTED || !cur.isVideo || !cur.isCameraEnabled) return
    val now = System.currentTimeMillis()
    if (now - lastVideoSentMs < 450L) return // ~2 fps conservative BT cap
    lastVideoSentMs = now

    scope.launch {
      val scaled =
        runCatching {
          val targetW = 240
          val targetH =
            ((bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)) * targetW)
              .toInt()
              .coerceIn(140, 360)
          Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        }.getOrNull() ?: return@launch
      val out = ByteArrayOutputStream()
      scaled.compress(Bitmap.CompressFormat.JPEG, 42, out)
      val jpegBytes = out.toByteArray()
      if (jpegBytes.isNotEmpty() && jpegBytes.size <= 90_000) {
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        sendPacketToPeer(
          cur.peerAddress,
          BlueChatPacket.CallVideoFrame(
            callId = cur.callId,
            width = scaled.width,
            height = scaled.height,
            jpegBase64 = b64,
          ),
        )
      }
      if (_uiState.value.phase == CallPhase.CONNECTED && _uiState.value.isCameraEnabled) {
        _uiState.value = _uiState.value.copy(localVideoFrame = scaled, isCameraActive = true)
      }
    }
  }

  fun handleIncomingPacket(fromAddress: String, fromName: String, packet: BlueChatPacket) {
    when (packet) {
      is BlueChatPacket.CallInvite -> {
        if (_uiState.value.phase != CallPhase.IDLE) {
          sendPacketToPeer(fromAddress, BlueChatPacket.CallReject(packet.callId, "Ocupado"))
          return
        }
        _uiState.value =
          CallUiState(
            phase = CallPhase.INCOMING_RINGING,
            callId = packet.callId,
            peerAddress = fromAddress,
            peerName = packet.callerName.ifBlank { fromName },
            isVideo = packet.isVideo,
            isCameraEnabled = packet.isVideo,
            statusMessage =
              if (packet.isVideo) "Videollamada entrante" else "Llamada de voz entrante",
          )
      }
      is BlueChatPacket.CallAccept -> {
        val cur = _uiState.value
        if (cur.phase == CallPhase.OUTGOING_RINGING && cur.callId == packet.callId) {
          beginActiveSession(cur.callId, cur.peerAddress, cur.peerName, cur.isVideo)
        }
      }
      is BlueChatPacket.CallReject -> {
        if (_uiState.value.callId == packet.callId) {
          endSession(packet.reason.ifBlank { "Llamada rechazada" })
        }
      }
      is BlueChatPacket.CallHangup -> {
        if (_uiState.value.callId == packet.callId) {
          endSession("El contacto finalizó la llamada")
        }
      }
      is BlueChatPacket.CallAudioFrame -> {
        val cur = _uiState.value
        if (cur.phase == CallPhase.CONNECTED && cur.callId == packet.callId) {
          val pcm = runCatching { Base64.decode(packet.pcmBase64, Base64.NO_WRAP) }.getOrNull() ?: return
          if (pcm.isNotEmpty()) {
            incomingAudioChannel.trySend(packet.sampleRateHz to pcm)
          }
        }
      }
      is BlueChatPacket.CallVideoFrame -> {
        val cur = _uiState.value
        if (cur.phase == CallPhase.CONNECTED && cur.callId == packet.callId) {
          val jpg = runCatching { Base64.decode(packet.jpegBase64, Base64.NO_WRAP) }.getOrNull() ?: return
          val bmp = runCatching { BitmapFactory.decodeByteArray(jpg, 0, jpg.size) }.getOrNull()
          if (bmp != null) {
            _uiState.value = _uiState.value.copy(remoteVideoFrame = bmp)
          }
        }
      }
      else -> Unit
    }
  }

  private fun beginActiveSession(
    callId: String,
    peerAddress: String,
    peerName: String,
    isVideo: Boolean,
  ) {
    _uiState.value =
      CallUiState(
        phase = CallPhase.CONNECTED,
        callId = callId,
        peerAddress = peerAddress,
        peerName = peerName,
        isVideo = isVideo,
        isCameraEnabled = isVideo,
        cameraLens = "FRONT",
        statusMessage = if (isVideo) "En videollamada" else "En llamada de voz",
      )
    startPlaybackLoop()
    startAudioLoop(callId, peerAddress)
    if (isVideo) {
      startCameraCapture("FRONT")
    }
    timerJob?.cancel()
    timerJob =
      scope.launch {
        val startedAt = System.currentTimeMillis()
        while (isActive && _uiState.value.phase == CallPhase.CONNECTED) {
          val sec = (System.currentTimeMillis() - startedAt) / 1000L
          _uiState.value = _uiState.value.copy(elapsedSeconds = sec)
          delay(1000L)
        }
      }
  }

  fun onActivePeersChanged(peers: List<ActivePeerUi>) {
    val cur = _uiState.value
    if (cur.phase == CallPhase.IDLE || cur.peerAddress.isBlank()) return
    val stillConnected = peers.any { it.address.equals(cur.peerAddress, ignoreCase = true) }
    if (!stillConnected) {
      endSession("Conexión Bluetooth perdida con ${cur.peerName}")
    }
  }

  private fun startPlaybackLoop() {
    playbackJob?.cancel()
    while (incomingAudioChannel.tryReceive().isSuccess) {
      // Drain stale audio from prior calls
    }
    playbackJob =
      scope.launch {
        for ((sampleRate, pcm) in incomingAudioChannel) {
          if (_uiState.value.phase != CallPhase.CONNECTED) continue
          synchronized(audioLock) {
            ensureAudioTrackLocked(sampleRate)
            runCatching { audioTrack?.write(pcm, 0, pcm.size) }
          }
        }
      }
  }

  @SuppressLint("MissingPermission")
  private fun startCameraCapture(preferredLens: String) {
    stopCameraCapture()
    val hasPerm =
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    if (!hasPerm) {
      _uiState.value =
        _uiState.value.copy(
          isCameraActive = false,
          statusMessage = "En videollamada (permiso de cámara necesario)",
        )
      return
    }
    if (!isCameraStarting.compareAndSet(false, true)) return

    val cm = context.getSystemService(CameraManager::class.java)
    if (cm == null) {
      isCameraStarting.set(false)
      return
    }

    val chosen =
      findCameraForLens(cm, preferredLens)
        ?: findCameraForLens(cm, if (preferredLens == "FRONT") "BACK" else "FRONT")
    if (chosen == null) {
      isCameraStarting.set(false)
      _uiState.value =
        _uiState.value.copy(
          isCameraActive = false,
          statusMessage = "En videollamada (sin cámara disponible)",
        )
      return
    }

    val (camId, size, orientation, isFront) = chosen
    activeSensorOrientation = orientation
    activeIsFrontLens = isFront

    val thread = HandlerThread("BlueCallCamera2").apply { start() }
    val handler = Handler(thread.looper)
    cameraThread = thread
    cameraHandler = handler

    val reader =
      runCatching { ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2) }
        .getOrNull()
    if (reader == null) {
      isCameraStarting.set(false)
      stopCameraCapture()
      return
    }
    cameraImageReader = reader

    reader.setOnImageAvailableListener(
      { r ->
        val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
        try {
          val cur = _uiState.value
          if (cur.phase != CallPhase.CONNECTED || !cur.isVideo || !cur.isCameraEnabled) {
            return@setOnImageAvailableListener
          }
          val now = System.currentTimeMillis()
          if (now - lastVideoSentMs < 450L) return@setOnImageAvailableListener
          if (!isEncodingFrame.compareAndSet(false, true)) return@setOnImageAvailableListener
          lastVideoSentMs = now
          try {
            val frameBmp = yuvImageToOrientedBitmap(img, activeSensorOrientation, activeIsFrontLens)
            if (frameBmp != null) {
              val out = ByteArrayOutputStream()
              frameBmp.compress(Bitmap.CompressFormat.JPEG, 42, out)
              val jpg = out.toByteArray()
              if (jpg.isNotEmpty() && jpg.size <= 90_000) {
                val b64 = Base64.encodeToString(jpg, Base64.NO_WRAP)
                sendPacketToPeer(
                  cur.peerAddress,
                  BlueChatPacket.CallVideoFrame(
                    callId = cur.callId,
                    width = frameBmp.width,
                    height = frameBmp.height,
                    jpegBase64 = b64,
                  ),
                )
              }
              if (_uiState.value.phase == CallPhase.CONNECTED && _uiState.value.isCameraEnabled) {
                _uiState.value =
                  _uiState.value.copy(
                    localVideoFrame = frameBmp,
                    isCameraActive = true,
                    statusMessage = "En videollamada",
                  )
              }
            }
          } finally {
            isEncodingFrame.set(false)
          }
        } finally {
          img.close()
        }
      },
      handler,
    )

    runCatching {
      cm.openCamera(
        camId,
        object : CameraDevice.StateCallback() {
          override fun onOpened(device: CameraDevice) {
            isCameraStarting.set(false)
            if (_uiState.value.phase != CallPhase.CONNECTED || !_uiState.value.isCameraEnabled) {
              runCatching { device.close() }
              return
            }
            cameraDevice = device
            val surface = reader.surface
            @Suppress("DEPRECATION")
            runCatching {
              device.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                  override fun onConfigured(session: CameraCaptureSession) {
                    if (_uiState.value.phase != CallPhase.CONNECTED || !_uiState.value.isCameraEnabled) {
                      runCatching { session.close() }
                      return
                    }
                    captureSession = session
                    runCatching {
                      val req =
                        device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                          addTarget(surface)
                          set(
                            CaptureRequest.CONTROL_MODE,
                            CaptureRequest.CONTROL_MODE_AUTO,
                          )
                        }
                      session.setRepeatingRequest(req.build(), null, handler)
                      _uiState.value = _uiState.value.copy(isCameraActive = true)
                    }
                  }

                  override fun onConfigureFailed(session: CameraCaptureSession) {
                    _uiState.value =
                      _uiState.value.copy(
                        isCameraActive = false,
                        statusMessage = "No se pudo configurar la cámara",
                      )
                  }
                },
                handler,
              )
            }
          }

          override fun onDisconnected(device: CameraDevice) {
            isCameraStarting.set(false)
            runCatching { device.close() }
            cameraDevice = null
            _uiState.value = _uiState.value.copy(isCameraActive = false)
          }

          override fun onError(device: CameraDevice, error: Int) {
            isCameraStarting.set(false)
            runCatching { device.close() }
            cameraDevice = null
            _uiState.value =
              _uiState.value.copy(
                isCameraActive = false,
                statusMessage = "Error de cámara ($error) • solo audio",
              )
          }
        },
        handler,
      )
    }.onFailure {
      isCameraStarting.set(false)
      stopCameraCapture()
      _uiState.value =
        _uiState.value.copy(
          isCameraActive = false,
          statusMessage = "No se pudo abrir la cámara • solo audio",
        )
    }
  }

  private fun stopCameraCapture() {
    isCameraStarting.set(false)
    runCatching { captureSession?.stopRepeating() }
    runCatching { captureSession?.close() }
    captureSession = null
    runCatching { cameraDevice?.close() }
    cameraDevice = null
    runCatching { cameraImageReader?.close() }
    cameraImageReader = null
    runCatching { cameraThread?.quitSafely() }
    cameraThread = null
    cameraHandler = null
    val cur = _uiState.value
    if (cur.isCameraActive) {
      _uiState.value = cur.copy(isCameraActive = false)
    }
  }

  private data class CameraCandidate(
    val id: String,
    val size: Size,
    val sensorOrientation: Int,
    val isFront: Boolean,
  )

  private fun findCameraForLens(cm: CameraManager, lens: String): CameraCandidate? {
    val desired =
      if (lens.equals("FRONT", ignoreCase = true)) CameraCharacteristics.LENS_FACING_FRONT
      else CameraCharacteristics.LENS_FACING_BACK
    return runCatching {
      for (id in cm.cameraIdList) {
        val chars = cm.getCameraCharacteristics(id)
        if (chars.get(CameraCharacteristics.LENS_FACING) == desired) {
          val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
          val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
          val chosen =
            sizes
              .filter { it.width in 160..640 && it.height in 120..480 }
              .minByOrNull { kotlin.math.abs(it.width - 320) + kotlin.math.abs(it.height - 240) }
              ?: sizes.minByOrNull { it.width * it.height }
              ?: Size(320, 240)
          val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
          return@runCatching CameraCandidate(
            id = id,
            size = chosen,
            sensorOrientation = orientation,
            isFront = desired == CameraCharacteristics.LENS_FACING_FRONT,
          )
        }
      }
      null
    }.getOrNull()
  }

  private fun yuvImageToOrientedBitmap(
    image: Image,
    sensorOrientation: Int,
    isFront: Boolean,
  ): Bitmap? {
    return runCatching {
      val width = image.width
      val height = image.height
      val nv21 = yuv420ToNv21(image) ?: return null
      val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
      val out = ByteArrayOutputStream()
      yuv.compressToJpeg(Rect(0, 0, width, height), 60, out)
      val raw = out.toByteArray()
      val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null

      val matrix = Matrix().apply {
        postRotate(sensorOrientation.toFloat())
        if (isFront) {
          postScale(-1f, 1f)
        }
      }
      val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
      val targetW = 240
      val targetH =
        ((rotated.height.toFloat() / rotated.width.coerceAtLeast(1)) * targetW)
          .toInt()
          .coerceIn(140, 360)
      val scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true)
      if (rotated !== decoded) decoded.recycle()
      if (scaled !== rotated) rotated.recycle()
      scaled
    }.getOrNull()
  }

  private fun yuv420ToNv21(image: Image): ByteArray? {
    val planes = image.planes
    if (planes.size < 3) return null
    val width = image.width
    val height = image.height
    val nv21 = ByteArray(width * height * 3 / 2)

    val yPlane = planes[0]
    val uPlane = planes[1]
    val vPlane = planes[2]

    val yBuf = yPlane.buffer
    val uBuf = uPlane.buffer
    val vBuf = vPlane.buffer

    var pos = 0
    val yRowStride = yPlane.rowStride
    val yPixelStride = yPlane.pixelStride
    for (row in 0 until height) {
      val rowStart = row * yRowStride
      if (yPixelStride == 1 && rowStart + width <= yBuf.limit()) {
        yBuf.position(rowStart)
        yBuf.get(nv21, pos, width)
        pos += width
      } else {
        for (col in 0 until width) {
          val idx = rowStart + col * yPixelStride
          nv21[pos++] = if (idx < yBuf.limit()) yBuf.get(idx) else 0
        }
      }
    }

    val chromaHeight = height / 2
    val chromaWidth = width / 2
    val vRowStride = vPlane.rowStride
    val vPixelStride = vPlane.pixelStride
    val uRowStride = uPlane.rowStride
    val uPixelStride = uPlane.pixelStride
    for (row in 0 until chromaHeight) {
      for (col in 0 until chromaWidth) {
        val vIdx = row * vRowStride + col * vPixelStride
        val uIdx = row * uRowStride + col * uPixelStride
        nv21[pos++] = if (vIdx < vBuf.limit()) vBuf.get(vIdx) else 128.toByte()
        nv21[pos++] = if (uIdx < uBuf.limit()) uBuf.get(uIdx) else 128.toByte()
      }
    }
    return nv21
  }

  @SuppressLint("MissingPermission")
  private fun startAudioLoop(callId: String, peerAddress: String) {
    audioJob?.cancel()
    if (!BluetoothPermissions.hasRecordAudioPermission(context)) {
      _uiState.value = _uiState.value.copy(statusMessage = "Permiso de micrófono necesario")
      return
    }

    audioJob =
      scope.launch {
        val sr = 8000
        val minBuf =
          AudioRecord.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
          ).coerceAtLeast(2560)
        val recorder =
          runCatching {
            AudioRecord(
              MediaRecorder.AudioSource.VOICE_COMMUNICATION,
              sr,
              AudioFormat.CHANNEL_IN_MONO,
              AudioFormat.ENCODING_PCM_16BIT,
              minBuf,
            )
          }.getOrNull() ?: return@launch

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
          recorder.release()
          return@launch
        }

        try {
          recorder.startRecording()
          val buf = ByteArray(1920)
          while (isActive && _uiState.value.phase == CallPhase.CONNECTED) {
            val read = recorder.read(buf, 0, buf.size)
            if (read > 0 && !_uiState.value.isMuted) {
              val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
              sendPacketToPeer(
                peerAddress,
                BlueChatPacket.CallAudioFrame(callId = callId, pcmBase64 = b64, sampleRateHz = sr),
              )
            }
          }
        } finally {
          runCatching { recorder.stop() }
          runCatching { recorder.release() }
        }
      }
  }

  private fun ensureAudioTrackLocked(sampleRate: Int) {
    val safeRate = sampleRate.coerceIn(8000, 48000)
    if (audioTrack != null && audioTrackSampleRate == safeRate) return
    runCatching { audioTrack?.release() }
    audioTrack = null
    audioTrackSampleRate = safeRate
    val minBuf =
      AudioTrack.getMinBufferSize(
        safeRate,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      ).coerceAtLeast(2560)
    audioTrack =
      runCatching {
        AudioTrack.Builder()
          .setAudioAttributes(
            AudioAttributes.Builder()
              .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
              .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
              .build()
          )
          .setAudioFormat(
            AudioFormat.Builder()
              .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
              .setSampleRate(safeRate)
              .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
              .build()
          )
          .setBufferSizeInBytes(minBuf)
          .setTransferMode(AudioTrack.MODE_STREAM)
          .build()
          .also { it.play() }
      }.getOrNull()
  }

  private fun endSession(status: String) {
    stopCameraCapture()
    audioJob?.cancel()
    audioJob = null
    playbackJob?.cancel()
    playbackJob = null
    while (incomingAudioChannel.tryReceive().isSuccess) {
      // Drain buffered frames
    }
    timerJob?.cancel()
    timerJob = null
    synchronized(audioLock) {
      runCatching { audioTrack?.release() }
      audioTrack = null
      audioTrackSampleRate = 0
    }
    _uiState.value = CallUiState(phase = CallPhase.IDLE, statusMessage = status)
  }

  fun release() {
    hangup()
    scope.cancel()
  }
}
