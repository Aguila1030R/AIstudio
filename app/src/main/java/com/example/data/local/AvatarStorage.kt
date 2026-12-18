package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AvatarStorage {
  private const val AVATARS_DIR = "avatars"
  private const val MAX_DIMENSION_PX = 384

  suspend fun saveAvatarFromUri(context: Context, uri: Uri, key: String): String? =
    withContext(Dispatchers.IO) {
      runCatching {
          val dir = File(context.filesDir, AVATARS_DIR).apply { mkdirs() }
          val safeKey = key.replace(Regex("[^a-zA-Z0-9_-]"), "_")
          val targetFile = File(dir, "avatar_${safeKey}_${System.currentTimeMillis()}.jpg")

          // Clean up older avatar files for this key
          dir.listFiles()?.forEach { existing ->
            if (existing.name.startsWith("avatar_${safeKey}_") && existing != targetFile) {
              existing.delete()
            }
          }

          val decoded =
            context.contentResolver.openInputStream(uri)?.use { stream ->
              BitmapFactory.decodeStream(stream)
            } ?: return@runCatching null

          val scaled = scaleDownIfNeeded(decoded)
          FileOutputStream(targetFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
          }
          if (scaled !== decoded) {
            scaled.recycle()
          }
          decoded.recycle()
          targetFile.absolutePath
        }
        .getOrNull()
    }

  suspend fun loadAvatarBitmap(path: String?): ImageBitmap? =
    withContext(Dispatchers.IO) {
      if (path.isNullOrBlank()) return@withContext null
      runCatching {
          val file = File(path)
          if (!file.exists()) return@runCatching null
          BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        }
        .getOrNull()
    }

  fun deleteAvatarFile(path: String?) {
    if (path.isNullOrBlank()) return
    runCatching { File(path).delete() }
  }

  private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
    val maxSide = max(bitmap.width, bitmap.height)
    if (maxSide <= MAX_DIMENSION_PX) return bitmap
    val ratio = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
    val targetWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
  }
}
