package com.example.remotecontrol

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.local.FileStorageHelper
import com.example.data.local.PreparedLocalFile
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Storage Access Framework (SAF) scoped explorer.
 * Browses ONLY user-authorized OpenDocumentTree folders without any broad storage permissions.
 */
class RemoteSafFileManager(private val context: Context) {

  @Volatile private var authorizedTreeUri: Uri? = null
  @Volatile private var authorizedRootLabel: String = ""

  fun setAuthorizedTreeUri(uri: Uri): String {
    runCatching {
      context.contentResolver.takePersistableUriPermission(
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
      )
    }
    authorizedTreeUri = uri
    val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
    val name = resolveDisplayName(uri, rootDocId).ifBlank { "Carpeta autorizada" }
    authorizedRootLabel = name
    return name
  }

  fun clearAuthorizedTree() {
    authorizedTreeUri = null
    authorizedRootLabel = ""
  }

  fun getAuthorizedRootName(): String? = authorizedTreeUri?.let { authorizedRootLabel.ifBlank { "Carpeta SAF" } }

  suspend fun listEntries(subPath: String = ""): Result<Pair<String, List<RemoteSafEntry>>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val treeUri =
          authorizedTreeUri
            ?: throw IllegalStateException("El dispositivo no ha autorizado ninguna carpeta SAF.")
        val cleanSegments = sanitizePathSegments(subPath)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        var currentDocId = rootDocId
        for (segment in cleanSegments) {
          currentDocId =
            findChildDirectoryId(treeUri, currentDocId, segment)
              ?: throw IllegalArgumentException("Subcarpeta no encontrada o no autorizada: $segment")
        }
        val entries = queryChildren(treeUri, currentDocId, cleanSegments.joinToString("/"))
        val label = authorizedRootLabel.ifBlank { "Carpeta SAF" }
        label to entries
      }
    }

  suspend fun resolveDocumentUriForPath(relativePath: String): Uri? =
    withContext(Dispatchers.IO) {
      val treeUri = authorizedTreeUri ?: return@withContext null
      val segments = sanitizePathSegments(relativePath)
      if (segments.isEmpty()) return@withContext null
      val fileName = segments.last()
      val dirSegments = segments.dropLast(1)
      var currentDocId = DocumentsContract.getTreeDocumentId(treeUri)
      for (dir in dirSegments) {
        currentDocId = findChildDirectoryId(treeUri, currentDocId, dir) ?: return@withContext null
      }
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
      val projection =
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: continue
          val mime = cursor.getString(2).orEmpty()
          if (name == fileName && mime != DocumentsContract.Document.MIME_TYPE_DIR) {
            return@withContext DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
          }
        }
      }
      null
    }

  suspend fun prepareDocumentForBluetooth(
    relativePath: String,
    transferId: String,
    chunkSizeBytes: Int,
  ): Result<PreparedLocalFile> {
    val docUri =
      resolveDocumentUriForPath(relativePath)
        ?: return Result.failure(IllegalArgumentException("Archivo no encontrado en la carpeta SAF autorizada."))
    return FileStorageHelper.prepareOutgoingFile(
      context = context,
      sourceUri = docUri,
      transferId = transferId,
      chunkSizeBytes = chunkSizeBytes,
    )
  }

  fun resolveDuplicateFileName(
    fileName: String,
    policy: RemoteSafDuplicatePolicy,
    existingCheck: (String) -> Boolean,
  ): String? {
    val safe = FileStorageHelper.sanitizeFileName(fileName)
    if (!existingCheck(safe)) return safe
    return when (policy) {
      RemoteSafDuplicatePolicy.SKIP -> null
      RemoteSafDuplicatePolicy.OVERWRITE -> safe
      RemoteSafDuplicatePolicy.RENAME -> {
        val dot = safe.lastIndexOf('.')
        val stem = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var counter = 1
        var candidate = "${stem}_($counter)$ext"
        while (existingCheck(candidate) && counter < 999) {
          counter++
          candidate = "${stem}_($counter)$ext"
        }
        candidate
      }
    }
  }

  suspend fun copyFileIntoAuthorizedFolder(sourceFile: File, desiredName: String, policy: RemoteSafDuplicatePolicy): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val treeUri = authorizedTreeUri ?: return@runCatching sourceFile.name
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val existingNames = queryChildren(treeUri, rootDocId, "").map { it.name }.toSet()
        val resolvedName =
          resolveDuplicateFileName(desiredName, policy) { it in existingNames }
            ?: throw IllegalStateException("Archivo omitido por política de duplicados.")

        val createdUri =
          DocumentsContract.createDocument(
            context.contentResolver,
            rootDocUri,
            "application/octet-stream",
            resolvedName,
          ) ?: throw IllegalStateException("No se pudo crear el archivo en la carpeta SAF.")

        context.contentResolver.openOutputStream(createdUri)?.use { out ->
          sourceFile.inputStream().use { input -> input.copyTo(out) }
        } ?: throw IllegalStateException("No se pudo escribir el archivo en SAF.")
        resolvedName
      }
    }

  private fun findChildDirectoryId(treeUri: Uri, parentDocId: String, childName: String): String? {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      while (cursor.moveToNext()) {
        val id = cursor.getString(0) ?: continue
        val name = cursor.getString(1) ?: continue
        val mime = cursor.getString(2).orEmpty()
        if (name == childName && mime == DocumentsContract.Document.MIME_TYPE_DIR) {
          return id
        }
      }
    }
    return null
  }

  private fun queryChildren(treeUri: Uri, parentDocId: String, prefixPath: String): List<RemoteSafEntry> {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
      )
    val out = mutableListOf<RemoteSafEntry>()
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      while (cursor.moveToNext()) {
        val name = cursor.getString(1) ?: continue
        val mime = cursor.getString(2).orEmpty()
        val size = if (!cursor.isNull(3)) cursor.getLong(3) else 0L
        val modified = if (!cursor.isNull(4)) cursor.getLong(4) else 0L
        val rel = if (prefixPath.isBlank()) name else "$prefixPath/$name"
        out.add(
          RemoteSafEntry(
            name = name,
            relativePath = rel,
            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
            sizeBytes = size,
            mimeType = mime,
            lastModifiedMs = modified,
          )
        )
      }
    }
    return out.sortedWith(compareBy<RemoteSafEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
  }

  private fun resolveDisplayName(treeUri: Uri, rootDocId: String): String {
    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
    context.contentResolver
      .query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
      ?.use { c ->
        if (c.moveToFirst()) return c.getString(0).orEmpty()
      }
    return rootDocId.substringAfterLast(':').substringAfterLast('/')
  }

  private fun sanitizePathSegments(raw: String): List<String> =
    raw.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }

  companion object {
    fun encodeEntriesJson(entries: List<RemoteSafEntry>): String {
      val arr = JSONArray()
      entries.take(120).forEach { e ->
        arr.put(
          JSONObject().apply {
            put("name", e.name)
            put("path", e.relativePath)
            put("dir", e.isDirectory)
            put("size", e.sizeBytes)
            put("mime", e.mimeType)
            put("mod", e.lastModifiedMs)
          }
        )
      }
      return arr.toString()
    }

    fun decodeEntriesJson(json: String): List<RemoteSafEntry> {
      val arr = runCatching { JSONArray(json) }.getOrElse { return emptyList() }
      return buildList(arr.length()) {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          add(
            RemoteSafEntry(
              name = obj.optString("name"),
              relativePath = obj.optString("path"),
              isDirectory = obj.optBoolean("dir", false),
              sizeBytes = obj.optLong("size", 0L),
              mimeType = obj.optString("mime", ""),
              lastModifiedMs = obj.optLong("mod", 0L),
            )
          )
        }
      }
    }
  }
}
