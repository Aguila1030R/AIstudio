package com.example.comms

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BluetoothPermissions
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
  val elapsedSeconds: Long = 0L,
  val statusMessage: String = "Sin llamada activa",
  val remoteVideoFrame: Bitmap? = null,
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
  private var timerJob: Job? = null
  private var audioTrack: AudioTrack? = null
  private var lastVideoSentMs: Long = 0L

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
    _uiState.value = cur.copy(isCameraEnabled = !cur.isCameraEnabled)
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
          val targetH = ((bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)) * targetW).toInt().coerceIn(160, 360)
          Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        }.getOrNull() ?: return@launch
      val out = ByteArrayOutputStream()
      scaled.compress(Bitmap.CompressFormat.JPEG, 42, out)
      val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
      sendPacketToPeer(
        cur.peerAddress,
        BlueChatPacket.CallVideoFrame(
          callId = cur.callId,
          width = scaled.width,
          height = scaled.height,
          jpegBase64 = b64,
        ),
      )
      if (scaled !== bitmap) scaled.recycle()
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
            ensureAudioTrack(packet.sampleRateHz)
            runCatching { audioTrack?.write(pcm, 0, pcm.size) }
          }
        }
      }
      is BlueChatPacket.CallVideoFrame -> {
        val cur = _uiState.value
        if (cur.phase == CallPhase.CONNECTED && cur.callId == packet.callId) {
          val jpg = runCatching { Base64.decode(packet.jpegBase64, Base64.NO_WRAP) }.getOrNull() ?: return
          val bmp = runCatching { BitmapFactory.decodeByteArray(jpg, 0, jpg.size) }.getOrNull()
          if (bmp != null) {
            _uiState.value = cur.copy(remoteVideoFrame = bmp)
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
        statusMessage = if (isVideo) "En videollamada" else "En llamada de voz",
      )
    startAudioLoop(callId, peerAddress)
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

  private fun ensureAudioTrack(sampleRate: Int) {
    if (audioTrack != null) return
    val minBuf =
      AudioTrack.getMinBufferSize(
        sampleRate,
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
              .setSampleRate(sampleRate)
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
    audioJob?.cancel()
    audioJob = null
    timerJob?.cancel()
    timerJob = null
    runCatching { audioTrack?.release() }
    audioTrack = null
    _uiState.value = CallUiState(phase = CallPhase.IDLE, statusMessage = status)
  }

  fun release() {
    hangup()
  }
}
