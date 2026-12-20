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
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
  val lastHopCount: Int = 0,
  val relayedFramesReceived: Int = 0,
  val statusText: String = "Mantén presionado para hablar",
)

/**
 * Real Push-to-Talk Walkie-Talkie engine streaming low-bandwidth 8 kHz PCM
 * audio frames over connected Bluetooth RFCOMM peers and multi-hop bridges.
 *
 * Uses a single-consumer jitter buffer [Channel] + thread-safe [audioLock]
 * around [AudioTrack] and bounded frame deduplication so incoming multi-hop
 * packets play smoothly in order without echoes or crashes.
 */
class WalkieTalkieEngine(
  private val context: Context,
  private val getLocalName: () -> String,
  private val broadcastPacket: (BlueChatPacket.WalkieTalkieFrame) -> Boolean,
  private val localNodeId: String = "",
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val _uiState = MutableStateFlow(WalkieTalkieUiState())
  val uiState: StateFlow<WalkieTalkieUiState> = _uiState.asStateFlow()

  private var transmitJob: Job? = null
  private var receiveResetJob: Job? = null
  private var playbackJob: Job? = null

  private val audioLock = Any()
  private var audioTrack: AudioTrack? = null
  private var activeTrackSampleRate: Int = 0

  private val seenFrameLock = Any()
  private val seenFrameOrder = ArrayDeque<String>(MAX_SEEN_FRAME_IDS + 1)
  private val seenFrameSet = HashSet<String>(MAX_SEEN_FRAME_IDS + 1)

  private val playbackQueue =
    Channel<Pair<Int, ByteArray>>(
      capacity = JITTER_BUFFER_FRAMES,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

  init {
    startPlaybackLoop()
  }

  private fun startPlaybackLoop() {
    playbackJob?.cancel()
    playbackJob =
      scope.launch {
        for ((sampleRate, pcm) in playbackQueue) {
          val track = ensureAudioTrack(sampleRate) ?: continue
          synchronized(audioLock) {
            if (audioTrack === track) {
              runCatching { track.write(pcm, 0, pcm.size) }
            }
          }
        }
      }
  }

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
              val frameId = UUID.randomUUID().toString()
              markFrameSeen(frameId)
              val ok =
                broadcastPacket(
                  BlueChatPacket.WalkieTalkieFrame(
                    channel = _uiState.value.channel,
                    senderName = getLocalName(),
                    sampleRateHz = sampleRate,
                    pcmBase64 = b64,
                    frameId = frameId,
                    originNodeId = localNodeId,
                    hopCount = 0,
                    ttl = DEFAULT_TTL,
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
            val endId = UUID.randomUUID().toString()
            markFrameSeen(endId)
            broadcastPacket(
              BlueChatPacket.WalkieTalkieFrame(
                channel = _uiState.value.channel,
                senderName = getLocalName(),
                sampleRateHz = sampleRate,
                pcmBase64 = "",
                isEndBeep = true,
                frameId = endId,
                originNodeId = localNodeId,
                hopCount = 0,
                ttl = DEFAULT_TTL,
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
    // Drop our own echoed frames returning via mesh loops
    if (localNodeId.isNotBlank() && frame.originNodeId == localNodeId) return
    if (frame.frameId.isNotBlank() && !markFrameSeen(frame.frameId)) return
    if (frame.channel != _uiState.value.channel) return

    val speaker = frame.senderName.ifBlank { "Nodo cercano" }
    val hopSuffix = if (frame.hopCount > 0) " (${frame.hopCount} salto${if (frame.hopCount == 1) "" else "s"})" else ""

    if (frame.isEndBeep) {
      playRogerBeep()
      _uiState.value =
        _uiState.value.copy(
          isReceiving = false,
          activeSpeakerName = "",
          lastHopCount = frame.hopCount,
          statusText = "Mantén presionado para hablar",
        )
      return
    }
    val pcm = runCatching { Base64.decode(frame.pcmBase64, Base64.NO_WRAP) }.getOrNull() ?: return
    if (pcm.isEmpty()) return

    val sampleRate = frame.sampleRateHz.coerceIn(8_000, 48_000)
    playbackQueue.trySend(sampleRate to pcm)

    val prev = _uiState.value
    _uiState.value =
      prev.copy(
        isReceiving = true,
        activeSpeakerName = speaker,
        lastHopCount = frame.hopCount,
        relayedFramesReceived =
          if (frame.hopCount > 0) prev.relayedFramesReceived + 1 else prev.relayedFramesReceived,
        statusText = "Recibiendo de $speaker$hopSuffix…",
      )

    receiveResetJob?.cancel()
    receiveResetJob =
      scope.launch {
        delay(900L)
        val cur = _uiState.value
        _uiState.value =
          cur.copy(
            isReceiving = false,
            activeSpeakerName = "",
            statusText =
              if (cur.isTransmitting) cur.statusText
              else "Mantén presionado para hablar",
          )
      }
  }

  /** Marks frameId seen and returns true if this frame has not been processed yet. */
  internal fun markFrameSeen(frameId: String): Boolean {
    if (frameId.isBlank()) return true
    synchronized(seenFrameLock) {
      if (!seenFrameSet.add(frameId)) return false
      seenFrameOrder.addLast(frameId)
      while (seenFrameOrder.size > MAX_SEEN_FRAME_IDS) {
        val oldest = seenFrameOrder.removeFirst()
        seenFrameSet.remove(oldest)
      }
      return true
    }
  }

  fun release() {
    stopTransmitting()
    receiveResetJob?.cancel()
    receiveResetJob = null
    synchronized(audioLock) {
      runCatching { audioTrack?.stop() }
      runCatching { audioTrack?.release() }
      audioTrack = null
      activeTrackSampleRate = 0
    }
  }

  private fun ensureAudioTrack(sampleRate: Int): AudioTrack? {
    synchronized(audioLock) {
      val existing = audioTrack
      if (existing != null && activeTrackSampleRate == sampleRate) return existing
      if (existing != null) {
        runCatching { existing.stop() }
        runCatching { existing.release() }
        audioTrack = null
      }
      val minBuf =
        AudioTrack.getMinBufferSize(
          sampleRate,
          AudioFormat.CHANNEL_OUT_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(2560)
      val created =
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
      audioTrack = created
      activeTrackSampleRate = if (created != null) sampleRate else 0
      return created
    }
  }

  private fun playRogerBeep() {
    scope.launch {
      runCatching {
        val tone = ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 45)
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        delay(160L)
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
    const val DEFAULT_TTL = 5
    private const val JITTER_BUFFER_FRAMES = 24
    private const val MAX_SEEN_FRAME_IDS = 256
  }
}
