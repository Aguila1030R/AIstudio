package com.example.data.local

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RecordedVoiceNote(val file: File, val durationMs: Long)

class AudioVoiceHelper(context: Context) {
  private val appContext = context.applicationContext
  private var recorder: MediaRecorder? = null
  private var currentRecordingFile: File? = null
  private var recordingStartedAtMs: Long = 0L

  private var mediaPlayer: MediaPlayer? = null

  private val _isRecording = MutableStateFlow(false)
  val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

  private val _playingMessageId = MutableStateFlow<String?>(null)
  val playingMessageId: StateFlow<String?> = _playingMessageId.asStateFlow()

  fun startRecording(): Boolean {
    if (_isRecording.value) return false
    stopPlayback()
    val voiceDir = File(appContext.cacheDir, "voice_tmp").apply { mkdirs() }
    val outFile = File(voiceDir, "rec_${UUID.randomUUID().toString().take(8)}.m4a")

    val createdRecorder =
      runCatching {
          @Suppress("DEPRECATION")
          val mr =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
              MediaRecorder(appContext)
            } else {
              MediaRecorder()
            }
          mr.setAudioSource(MediaRecorder.AudioSource.MIC)
          mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
          mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
          mr.setAudioEncodingBitRate(32_000)
          mr.setAudioSamplingRate(16_000)
          mr.setMaxDuration(MAX_VOICE_DURATION_MS)
          mr.setOutputFile(outFile.absolutePath)
          mr.prepare()
          mr.start()
          mr
        }
        .getOrNull()

    if (createdRecorder == null) {
      outFile.delete()
      return false
    }
    recorder = createdRecorder
    currentRecordingFile = outFile
    recordingStartedAtMs = System.currentTimeMillis()
    _isRecording.value = true
    return true
  }

  fun stopRecording(discard: Boolean = false): RecordedVoiceNote? {
    val active = recorder ?: return null
    val file = currentRecordingFile
    val elapsed = (System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(0L)
    recorder = null
    currentRecordingFile = null
    _isRecording.value = false

    runCatching { active.stop() }
    runCatching { active.release() }

    if (discard || file == null || !file.exists() || elapsed < MIN_VOICE_DURATION_MS) {
      file?.delete()
      return null
    }
    return RecordedVoiceNote(file = file, durationMs = elapsed)
  }

  fun togglePlay(messageId: String, localFilePath: String) {
    if (_playingMessageId.value == messageId) {
      stopPlayback()
      return
    }
    stopPlayback()
    val file = File(localFilePath)
    if (!file.exists()) return
    val player =
      runCatching {
          MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            setOnCompletionListener { stopPlayback() }
            start()
          }
        }
        .getOrNull()
    if (player != null) {
      mediaPlayer = player
      _playingMessageId.value = messageId
    }
  }

  fun stopPlayback() {
    runCatching { mediaPlayer?.stop() }
    runCatching { mediaPlayer?.release() }
    mediaPlayer = null
    _playingMessageId.value = null
  }

  fun release() {
    stopRecording(discard = true)
    stopPlayback()
  }

  companion object {
    const val MIN_VOICE_DURATION_MS = 600L
    const val MAX_VOICE_DURATION_MS = 60_000
  }
}
