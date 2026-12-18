package com.example.comms

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.util.Base64
import com.example.bluetooth.BlueChatPacket
import com.example.bluetooth.BluetoothPermissions
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class WalkieTalkieUiState(
  val channel: Int = 1,
  val isTransmitting: Boolean = false,
  val isReceiving: Boolean = false,
  val activeSpeakerName: String = "",
  val micLevel: Float = 0f,
  val statusText: String = "Mantén presionado para hablar",
)

/**
 * Real Push-to-Talk Walkie-Talkie engine streaming low-bandwidth 8 kHz PCM
 * audio frames directly over connected Bluetooth RFCOMM peers.
 */
class WalkieTalkieEngine(
  private val context: Context,
  private val getLocalName: () -> String,
  private val broadcastPacket: (BlueChatPacket.WalkieTalkieFrame) -> Boolean,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val _uiState = MutableStateFlow(WalkieTalkieUiState())
  val uiState: StateFlow<WalkieTalkieUiState> = _uiState.asStateFlow()

  private var transmitJob: Job? = null
  private var audioTrack: AudioTrack? = null
  private var receiveResetJob: Job? = null

  fun setChannel(channel: Int) {
    val clamped = channel.coerceIn(1, 8)
    _uiState.value = _uiState.value.copy(channel = clamped)
  }

  @SuppressLint("MissingPermission")
  fun startTransmitting(): Boolean {
    if (!BluetoothPermissions.hasRecordAudioPermission(context)) {
      _uiState.value = _uiState.value.copy(statusText = "Permiso de micrófono requerido")
      return false
    }
    if (transmitJob?.isActive == true) return true

    val sampleRate = SAMPLE_RATE_HZ
    val minBuf =
      AudioRecord.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      ).coerceAtLeast(2560)
    val chunkBytes = 2048 // ~128 ms of 8 kHz 16-bit mono PCM

    val recorder =
      runCatching {
        AudioRecord(
          MediaRecorder.AudioSource.MIC,
          sampleRate,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          minBuf,
        )
      }.getOrNull()

    if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
      recorder?.release()
      _uiState.value = _uiState.value.copy(statusText = "No se pudo iniciar el micrófono")
      return false
    }

    _uiState.value =
      _uiState.value.copy(
        isTransmitting = true,
        statusText = "Transmitiendo en Canal ${_uiState.value.channel}…",
      )

    transmitJob =
      scope.launch {
        try {
          recorder.startRecording()
          val buffer = ByteArray(chunkBytes)
          var sentAny = false
          while (isActive && _uiState.value.isTransmitting) {
            val read = recorder.read(buffer, 0, buffer.size)
            if (read > 0) {
              val level = computeNormalizedAmplitude(buffer, read)
              val b64 = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
              val ok =
                broadcastPacket(
                  BlueChatPacket.WalkieTalkieFrame(
                    channel = _uiState.value.channel,
                    senderName = getLocalName(),
                    sampleRateHz = sampleRate,
                    pcmBase64 = b64,
                  )
                )
              sentAny = sentAny || ok
              _uiState.value =
                _uiState.value.copy(
                  micLevel = level,
                  statusText =
                    if (ok) "Transmitiendo en Canal ${_uiState.value.channel}…"
                    else "Sin dispositivos conectados en Canal ${_uiState.value.channel}",
                )
            }
          }
          if (sentAny) {
            broadcastPacket(
              BlueChatPacket.WalkieTalkieFrame(
                channel = _uiState.value.channel,
                senderName = getLocalName(),
                sampleRateHz = sampleRate,
                pcmBase64 = "",
                isEndBeep = true,
              )
            )
          }
        } finally {
          runCatching { recorder.stop() }
          runCatching { recorder.release() }
          _uiState.value =
            _uiState.value.copy(
              isTransmitting = false,
              micLevel = 0f,
              statusText = "Mantén presionado para hablar",
            )
        }
      }
    return true
  }

  fun stopTransmitting() {
    if (_uiState.value.isTransmitting) {
      _uiState.value = _uiState.value.copy(isTransmitting = false)
      playRogerBeep()
    }
    transmitJob?.cancel()
    transmitJob = null
  }

  fun handleIncomingFrame(frame: BlueChatPacket.WalkieTalkieFrame) {
    if (frame.channel != _uiState.value.channel) return
    if (frame.isEndBeep) {
      playRogerBeep()
      _uiState.value =
        _uiState.value.copy(
          isReceiving = false,
          activeSpeakerName = "",
          statusText = "Mantén presionado para hablar",
        )
      return
    }
    val pcm = runCatching { Base64.decode(frame.pcmBase64, Base64.NO_WRAP) }.getOrNull() ?: return
    if (pcm.isEmpty()) return

    ensureAudioTrack(frame.sampleRateHz)
    scope.launch {
      runCatching { audioTrack?.write(pcm, 0, pcm.size) }
    }

    _uiState.value =
      _uiState.value.copy(
        isReceiving = true,
        activeSpeakerName = frame.senderName.ifBlank { "Nodo cercano" },
        statusText = "Recibiendo de ${frame.senderName.ifBlank { "Nodo cercano" }}…",
      )

    receiveResetJob?.cancel()
    receiveResetJob =
      scope.launch {
        kotlinx.coroutines.delay(900L)
        _uiState.value =
          _uiState.value.copy(
            isReceiving = false,
            activeSpeakerName = "",
            statusText =
              if (_uiState.value.isTransmitting) _uiState.value.statusText
              else "Mantén presionado para hablar",
          )
      }
  }

  fun release() {
    stopTransmitting()
    receiveResetJob?.cancel()
    runCatching { audioTrack?.release() }
    audioTrack = null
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

  private fun playRogerBeep() {
    scope.launch {
      runCatching {
        val tone = ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 45)
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        kotlinx.coroutines.delay(160L)
        tone.release()
      }
    }
  }

  private fun computeNormalizedAmplitude(pcm: ByteArray, length: Int): Float {
    var maxSample = 0
    var i = 0
    while (i + 1 < length) {
      val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
      val magnitude = abs(sample)
      if (magnitude > maxSample) maxSample = magnitude
      i += 2
    }
    return (maxSample / 18_000f).coerceIn(0f, 1f)
  }

  companion object {
    const val SAMPLE_RATE_HZ = 8000
  }
}
