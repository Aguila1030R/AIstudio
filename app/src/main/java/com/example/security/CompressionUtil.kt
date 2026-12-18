package com.example.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object CompressionUtil {
  private const val MIN_COMPRESS_THRESHOLD = 160
  private const val MAX_DECOMPRESSED_BYTES = 512 * 1024

  fun compressIfBeneficial(rawBytes: ByteArray): Pair<ByteArray, Boolean> {
    if (rawBytes.size < MIN_COMPRESS_THRESHOLD) return rawBytes to false
    val baos = ByteArrayOutputStream(rawBytes.size)
    GZIPOutputStream(baos).use { gzip ->
      gzip.write(rawBytes)
      gzip.finish()
    }
    val compressed = baos.toByteArray()
    return if (compressed.size + 4 < rawBytes.size) {
      compressed to true
    } else {
      rawBytes to false
    }
  }

  @Throws(IOException::class)
  fun decompress(compressedBytes: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPInputStream(ByteArrayInputStream(compressedBytes)).use { gzip ->
      val buffer = ByteArray(4096)
      var total = 0
      while (true) {
        val read = gzip.read(buffer)
        if (read == -1) break
        total += read
        if (total > MAX_DECOMPRESSED_BYTES) {
          throw IOException("Datos comprimidos exceden el límite permitido")
        }
        out.write(buffer, 0, read)
      }
    }
    return out.toByteArray()
  }
}
