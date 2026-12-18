package com.example.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.security.NodeIdentityManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PreparedLocalFile(
  val transferId: String,
  val fileName: String,
  val mimeType: String,
  val totalBytes: Long,
  val totalChunks: Int,
  val chunkSizeBytes: Int,
  val sha256: String,
  val localFilePath: String,
)

object FileStorageHelper {
  const val MIN_CHUNK_SIZE_BYTES = 8 * 1024
  const val CHUNK_SIZE_BYTES = 16 * 1024
  const val MAX_CHUNK_SIZE_BYTES = 32 * 1024
  const val MAX_FILE_BYTES = 15L * 1024L * 1024L
  private const val TRANSFERS_DIR = "transfers"

  private fun transfersDir(context: Context): File =
    File(context.applicationContext.filesDir, TRANSFERS_DIR).apply { mkdirs() }

  fun sanitizeFileName(rawName: String?): String {
    val base = rawName?.trim()?.ifBlank { "archivo_bluenet" } ?: "archivo_bluenet"
    return base.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "archivo_bluenet" }
  }

  fun isSupportedAttachment(fileName: String, mimeType: String): Boolean {
    val lowerName = fileName.lowercase()
    val lowerMime = mimeType.lowercase()
    if (
      lowerName.endsWith(".apk") ||
        lowerName.endsWith(".dex") ||
        lowerName.endsWith(".jar") ||
        lowerName.endsWith(".so") ||
        lowerName.endsWith(".exe") ||
        lowerName.endsWith(".bat") ||
        lowerName.endsWith(".sh")
    ) {
      return false
    }
    return lowerMime.startsWith("image/") ||
      lowerMime.startsWith("audio/") ||
      lowerMime == "application/pdf" ||
      lowerMime.startsWith("text/") ||
      lowerMime == "application/json" ||
      lowerMime == "application/javascript" ||
      lowerMime == "application/zip" ||
      lowerMime == "application/x-zip-compressed" ||
      lowerMime == "application/octet-stream" ||
      lowerName.endsWith(".zip") ||
      lowerName.endsWith(".py") ||
      lowerName.endsWith(".js") ||
      lowerName.endsWith(".sql") ||
      lowerName.endsWith(".html") ||
      lowerName.endsWith(".css") ||
      lowerName.endsWith(".json") ||
      lowerName.endsWith(".txt") ||
      lowerName.endsWith(".md")
  }

  suspend fun prepareOutgoingFile(
    context: Context,
    sourceUri: Uri,
    transferId: String,
    chunkSizeBytes: Int = CHUNK_SIZE_BYTES,
  ): Result<PreparedLocalFile> =
    withContext(Dispatchers.IO) {
      runCatching {
        val boundedChunk = chunkSizeBytes.coerceIn(MIN_CHUNK_SIZE_BYTES, MAX_CHUNK_SIZE_BYTES)
        val resolver = context.applicationContext.contentResolver
        var rawName: String? = null
        var reportedSize = -1L
        resolver.query(sourceUri, null, null, null, null)?.use { cursor ->
          val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (cursor.moveToFirst()) {
            if (nameIdx >= 0) rawName = cursor.getString(nameIdx)
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) reportedSize = cursor.getLong(sizeIdx)
          }
        }

        if (reportedSize > MAX_FILE_BYTES) {
          throw IllegalArgumentException("El archivo supera el límite de 15 MB por Bluetooth.")
        }

        if (rawName.isNullOrBlank()) {
          rawName = sourceUri.lastPathSegment?.substringAfterLast('/')
        }
        val detectedMime =
          resolver.getType(sourceUri)
            ?: MimeTypeMap.getFileExtensionFromUrl(rawName ?: sourceUri.toString())
              ?.takeIf { it.isNotBlank() }
              ?.let { ext -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase()) }
            ?: if (rawName?.endsWith(".zip", ignoreCase = true) == true) "application/zip"
            else "application/octet-stream"

        val safeName = sanitizeFileName(rawName)
        if (!isSupportedAttachment(safeName, detectedMime)) {
          throw IllegalArgumentException(
            "Formato no permitido por seguridad. Envía imágenes, audio, PDF o documentos."
          )
        }

        val destFile = File(transfersDir(context), "${transferId}_$safeName")
        var totalWritten = 0L
        resolver.openInputStream(sourceUri)?.use { input ->
          FileOutputStream(destFile).use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
              val read = input.read(buffer)
              if (read <= 0) break
              totalWritten += read
              if (totalWritten > MAX_FILE_BYTES) {
                destFile.delete()
                throw IllegalArgumentException("El archivo supera el límite de 15 MB por Bluetooth.")
              }
              output.write(buffer, 0, read)
            }
          }
        } ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")

        if (totalWritten <= 0L) {
          destFile.delete()
          throw IllegalArgumentException("El archivo está vacío.")
        }

        val sha256 = FileInputStream(destFile).use { NodeIdentityManager.sha256Hex(it) }
        val totalChunks = ((totalWritten + boundedChunk - 1L) / boundedChunk).toInt()
        PreparedLocalFile(
          transferId = transferId,
          fileName = safeName,
          mimeType = detectedMime,
          totalBytes = totalWritten,
          totalChunks = totalChunks,
          chunkSizeBytes = boundedChunk,
          sha256 = sha256,
          localFilePath = destFile.absolutePath,
        )
      }
    }

  suspend fun prepareVoiceNoteFile(
    context: Context,
    audioFile: File,
    transferId: String,
    chunkSizeBytes: Int = CHUNK_SIZE_BYTES,
  ): Result<PreparedLocalFile> =
    withContext(Dispatchers.IO) {
      runCatching {
        if (!audioFile.exists() || audioFile.length() <= 0L) {
          throw IllegalArgumentException("Nota de voz vacía.")
        }
        val boundedChunk = chunkSizeBytes.coerceIn(MIN_CHUNK_SIZE_BYTES, MAX_CHUNK_SIZE_BYTES)
        val safeName = sanitizeFileName("voz_${transferId.take(6)}.m4a")
        val destFile = File(transfersDir(context), "${transferId}_$safeName")
        audioFile.copyTo(destFile, overwrite = true)
        audioFile.delete()
        val totalBytes = destFile.length()
        val sha256 = FileInputStream(destFile).use { NodeIdentityManager.sha256Hex(it) }
        val totalChunks = ((totalBytes + boundedChunk - 1L) / boundedChunk).toInt()
        PreparedLocalFile(
          transferId = transferId,
          fileName = safeName,
          mimeType = "audio/mp4",
          totalBytes = totalBytes,
          totalChunks = totalChunks,
          chunkSizeBytes = boundedChunk,
          sha256 = sha256,
          localFilePath = destFile.absolutePath,
        )
      }
    }

  fun readChunk(
    localFilePath: String,
    chunkIndex: Int,
    chunkSizeBytes: Int = CHUNK_SIZE_BYTES,
  ): ByteArray? {
    val file = File(localFilePath)
    if (!file.exists()) return null
    val bounded = chunkSizeBytes.coerceIn(MIN_CHUNK_SIZE_BYTES, MAX_CHUNK_SIZE_BYTES)
    val offset = chunkIndex.toLong() * bounded.toLong()
    if (offset >= file.length()) return null
    val length = minOf(bounded.toLong(), file.length() - offset).toInt()
    return RandomAccessFile(file, "r").use { raf ->
      raf.seek(offset)
      val buf = ByteArray(length)
      raf.readFully(buf)
      buf
    }
  }

  fun getIncomingPartFile(context: Context, transferId: String, fileName: String): File {
    val safe = sanitizeFileName(fileName)
    return File(transfersDir(context), "in_${transferId}_$safe.part")
  }

  fun writeChunkToPartFile(
    partFile: File,
    chunkIndex: Int,
    data: ByteArray,
    chunkSizeBytes: Int = CHUNK_SIZE_BYTES,
  ) {
    val bounded = chunkSizeBytes.coerceIn(MIN_CHUNK_SIZE_BYTES, MAX_CHUNK_SIZE_BYTES)
    RandomAccessFile(partFile, "rw").use { raf ->
      raf.seek(chunkIndex.toLong() * bounded.toLong())
      raf.write(data)
    }
  }

  fun finalizeIncomingFile(
    context: Context,
    partFile: File,
    transferId: String,
    fileName: String,
    expectedSha256: String,
  ): File? {
    if (!partFile.exists()) return null
    val actualSha256 = FileInputStream(partFile).use { NodeIdentityManager.sha256Hex(it) }
    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
      return null
    }
    val safe = sanitizeFileName(fileName)
    val finalFile = File(transfersDir(context), "${transferId}_$safe")
    if (finalFile.exists()) finalFile.delete()
    if (!partFile.renameTo(finalFile)) {
      partFile.copyTo(finalFile, overwrite = true)
      partFile.delete()
    }
    return finalFile
  }

  fun createViewIntent(context: Context, localFilePath: String, mimeType: String): Intent? {
    val file = File(localFilePath)
    if (!file.exists()) return null
    val uri =
      FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
      )
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, mimeType.ifBlank { "*/*" })
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.2f MB", mb)
  }
}
