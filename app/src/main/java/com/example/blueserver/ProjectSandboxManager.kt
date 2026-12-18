package com.example.blueserver

import android.content.Context
import android.net.Uri
import com.example.data.local.ServerProjectEntity
import com.example.data.local.ServerRuntimeType
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SandboxFileItem(
  val relativePath: String,
  val name: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModified: Long,
)

class ProjectSandboxManager(context: Context) {
  private val appContext = context.applicationContext
  val rootDir: File = File(appContext.filesDir, "servers").apply { mkdirs() }

  fun resolveSafe(baseDir: File, relativePath: String): File {
    val cleanRel = relativePath.trim().trimStart('/').ifBlank { "." }
    val baseCanon = baseDir.canonicalFile
    val target = File(baseCanon, cleanRel).canonicalFile
    if (target != baseCanon && !target.path.startsWith(baseCanon.path + File.separator)) {
      throw SecurityException("Ruta fuera del sandbox permitida: $relativePath")
    }
    return target
  }

  fun getProjectDir(project: ServerProjectEntity): File =
    File(project.sandboxDir).apply { mkdirs() }

  fun listFiles(projectDir: File, subPath: String = ""): List<SandboxFileItem> {
    val dir = resolveSafe(projectDir, subPath)
    if (!dir.exists() || !dir.isDirectory) return emptyList()
    val baseCanon = projectDir.canonicalFile
    return (dir.listFiles() ?: emptyArray())
      .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
      .map { file ->
        val rel = file.canonicalFile.relativeTo(baseCanon).path.replace(File.separatorChar, '/')
        SandboxFileItem(
          relativePath = rel,
          name = file.name,
          isDirectory = file.isDirectory,
          sizeBytes = if (file.isDirectory) 0L else file.length(),
          lastModified = file.lastModified(),
        )
      }
  }

  fun listAllRelativeFiles(projectDir: File): List<String> {
    val baseCanon = projectDir.canonicalFile
    if (!baseCanon.exists()) return emptyList()
    return baseCanon
      .walkTopDown()
      .filter { it.isFile }
      .map { it.canonicalFile.relativeTo(baseCanon).path.replace(File.separatorChar, '/') }
      .sorted()
      .toList()
  }

  fun readTextFile(projectDir: File, relativePath: String): String {
    val file = resolveSafe(projectDir, relativePath)
    if (!file.exists() || !file.isFile) {
      throw IllegalArgumentException("Archivo no encontrado: $relativePath")
    }
    if (file.length() > MAX_TEXT_READ_BYTES) {
      throw IllegalArgumentException("Archivo demasiado grande para lectura de texto")
    }
    return file.readText(StandardCharsets.UTF_8)
  }

  fun readBytesFile(projectDir: File, relativePath: String): ByteArray {
    val file = resolveSafe(projectDir, relativePath)
    if (!file.exists() || !file.isFile) {
      throw IllegalArgumentException("Archivo no encontrado: $relativePath")
    }
    if (file.length() > MAX_PROJECT_BYTES) {
      throw IllegalArgumentException("Archivo supera el límite permitido")
    }
    return file.readBytes()
  }

  fun writeTextFile(projectDir: File, relativePath: String, content: String): File {
    val file = resolveSafe(projectDir, relativePath)
    file.parentFile?.mkdirs()
    file.writeText(content, StandardCharsets.UTF_8)
    return file
  }

  fun deleteEntry(projectDir: File, relativePath: String): Boolean {
    val target = resolveSafe(projectDir, relativePath)
    if (target == projectDir.canonicalFile) return false
    return target.deleteRecursively()
  }

  fun computeDirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }

  fun createProjectWithTemplate(
    name: String,
    runtimeType: ServerRuntimeType,
    authorNodeId: String,
  ): ServerProjectEntity {
    val projectId = "prj_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val slug = sanitizeSlug(name, projectId.takeLast(5))
    val dir = File(rootDir, slug).apply { mkdirs() }

    val entryFile =
      when (runtimeType) {
        ServerRuntimeType.WEB -> {
          writeTextFile(
            dir,
            "index.html",
            """
            <!DOCTYPE html>
            <html lang="es">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$name</title>
              <link rel="stylesheet" href="style.css" />
            </head>
            <body>
              <main class="card">
                <span class="tag">BLUESERVER OFFLINE</span>
                <h1>$name</h1>
                <p>Servido localmente y por Bluetooth RFCOMM sin internet.</p>
                <div class="row">
                  <button onclick="pingApi()">Consultar /api/status</button>
                  <button onclick="saveNote()">Guardar nota SQLite</button>
                </div>
                <pre id="out">Listo para probar…</pre>
              </main>
              <script src="app.js"></script>
            </body>
            </html>
            """.trimIndent(),
          )
          writeTextFile(
            dir,
            "style.css",
            """
            body { margin:0; padding:18px; font-family:sans-serif; background:#080D18; color:#F1F5F9; }
            .card { background:#0E1626; border:1px solid #263A5C; border-radius:16px; padding:18px; }
            .tag { display:inline-block; background:#132D5E; color:#38BDF8; padding:4px 10px; border-radius:999px; font-size:11px; font-weight:700; }
            .row { display:flex; gap:10px; flex-wrap:wrap; margin:12px 0; }
            button { background:#3B82F6; color:#fff; border:none; border-radius:10px; padding:10px 14px; font-weight:600; cursor:pointer; }
            pre { background:#152136; border:1px solid #263A5C; border-radius:10px; padding:12px; overflow:auto; color:#38BDF8; }
            """.trimIndent(),
          )
          writeTextFile(
            dir,
            "app.js",
            """
            async function pingApi() {
              const res = await BlueServer.api('GET', '/api/status', '');
              document.getElementById('out').textContent = res;
            }
            async function saveNote() {
              const ts = new Date().toLocaleTimeString();
              const sql = "CREATE TABLE IF NOT EXISTS notes(id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT); INSERT INTO notes(body) VALUES('Nota " + ts + "'); SELECT * FROM notes ORDER BY id DESC LIMIT 5;";
              const res = BlueServer.sqlite(sql);
              document.getElementById('out').textContent = res;
            }
            """.trimIndent(),
          )
          "index.html"
        }
        ServerRuntimeType.JS_API -> {
          writeTextFile(
            dir,
            "server.js",
            """
            // Manejador API JS local (recibe request = {method, path, body})
            const rows = BlueServer.sqlite("CREATE TABLE IF NOT EXISTS items(id INTEGER PRIMARY KEY AUTOINCREMENT, nombre TEXT); SELECT COUNT(*) AS total FROM items;");
            JSON.stringify({
              ok: true,
              servicio: "$name",
              ruta: (typeof request !== 'undefined' ? request.path : '/api/status'),
              db: JSON.parse(rows)
            }, null, 2);
            """.trimIndent(),
          )
          "server.js"
        }
        ServerRuntimeType.PYTHON -> {
          writeTextFile(
            dir,
            "main.py",
            """
            import json
            import math
            import sqlite3

            sqlite3.query("CREATE TABLE IF NOT EXISTS eventos(id INTEGER PRIMARY KEY AUTOINCREMENT, titulo TEXT)")
            sqlite3.query("INSERT INTO eventos(titulo) VALUES ('Inicio Python BlueServer')")
            rows = sqlite3.query("SELECT id, titulo FROM eventos ORDER BY id DESC LIMIT 5")
            print("Raíz cuadrada de 144 =", math.sqrt(144))
            print("Registros SQLite:", json.dumps(rows))
            """.trimIndent(),
          )
          "main.py"
        }
        ServerRuntimeType.SQLITE -> {
          writeTextFile(
            dir,
            "schema.sql",
            """
            CREATE TABLE IF NOT EXISTS inventario (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              producto TEXT NOT NULL,
              cantidad INTEGER NOT NULL DEFAULT 1
            );
            INSERT INTO inventario (producto, cantidad) VALUES ('Radio Bluetooth', 3);
            SELECT * FROM inventario;
            """.trimIndent(),
          )
          "schema.sql"
        }
        ServerRuntimeType.BOT -> {
          writeTextFile(
            dir,
            "bot.py",
            """
            import bluenet
            import sqlite3

            sqlite3.query("CREATE TABLE IF NOT EXISTS bot_log(id INTEGER PRIMARY KEY AUTOINCREMENT, sender TEXT, msg TEXT)")
            sender_name = trigger_sender if "trigger_sender" in globals() else "Nodo"
            incoming_text = trigger_text if "trigger_text" in globals() else "ping"
            sqlite3.query("INSERT INTO bot_log(sender, msg) VALUES ('" + sender_name.replace("'", "") + "', '" + incoming_text.replace("'", "") + "')")
            print("Bot procesó mensaje de " + sender_name + ": " + incoming_text)
            if "ayuda" in incoming_text.lower() or "hola" in incoming_text.lower():
                bluenet.reply("Bot automático activo: comando recibido -> " + incoming_text)
            """.trimIndent(),
          )
          "bot.py"
        }
      }

    return ServerProjectEntity(
      projectId = projectId,
      name = name.trim().ifBlank { "Proyecto BlueServer" },
      slug = slug,
      runtimeType = runtimeType.name,
      entryFile = entryFile,
      sandboxDir = dir.absolutePath,
      sizeBytes = computeDirSize(dir),
      version = 1,
      authorNodeId = authorNodeId,
      isReplicated = false,
      updatedAt = System.currentTimeMillis(),
    )
  }

  fun importZipFromUri(
    uri: Uri,
    projectName: String?,
    authorNodeId: String,
  ): ServerProjectEntity {
    val bytes =
      appContext.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var total = 0L
        while (true) {
          val read = input.read(chunk)
          if (read <= 0) break
          total += read
          if (total > MAX_ZIP_BYTES) {
            throw IllegalArgumentException("El ZIP supera el límite de 15 MB")
          }
          buffer.write(chunk, 0, read)
        }
        buffer.toByteArray()
      } ?: throw IllegalArgumentException("No se pudo leer el archivo ZIP")

    val fallbackName = projectName?.takeIf { it.isNotBlank() } ?: "Proyecto ZIP"
    return importZipBytes(bytes, fallbackName, authorNodeId, isReplicated = false)
  }

  fun importZipBytes(
    zipBytes: ByteArray,
    projectName: String,
    authorNodeId: String,
    isReplicated: Boolean,
  ): ServerProjectEntity {
    val projectId = "prj_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val slug = sanitizeSlug(projectName, projectId.takeLast(5))
    val targetDir = File(rootDir, slug).apply { mkdirs() }
    val targetCanon = targetDir.canonicalFile

    var entriesCount = 0
    var totalUncompressed = 0L

    ZipInputStream(BufferedInputStream(ByteArrayInputStream(zipBytes))).use { zis ->
      var entry: ZipEntry? = zis.nextEntry
      while (entry != null) {
        entriesCount++
        if (entriesCount > MAX_ZIP_ENTRIES) {
          throw IllegalArgumentException("Demasiados archivos dentro del ZIP")
        }
        val outFile = File(targetCanon, entry.name).canonicalFile
        if (!outFile.path.startsWith(targetCanon.path + File.separator) && outFile != targetCanon) {
          throw SecurityException("Ruta inválida dentro del ZIP (Zip Slip bloqueado): ${entry.name}")
        }
        if (entry.isDirectory) {
          outFile.mkdirs()
        } else {
          outFile.parentFile?.mkdirs()
          FileOutputStream(outFile).use { fos ->
            val buf = ByteArray(8192)
            while (true) {
              val n = zis.read(buf)
              if (n <= 0) break
              totalUncompressed += n
              if (totalUncompressed > MAX_PROJECT_BYTES) {
                throw IllegalArgumentException("Contenido descomprimido excede el límite (25 MB)")
              }
              fos.write(buf, 0, n)
            }
          }
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val allFiles = listAllRelativeFiles(targetDir)
    val detected = detectRuntimeAndEntry(allFiles)

    return ServerProjectEntity(
      projectId = projectId,
      name = projectName.trim().ifBlank { "Proyecto ZIP" },
      slug = slug,
      runtimeType = detected.first.name,
      entryFile = detected.second,
      sandboxDir = targetDir.absolutePath,
      sizeBytes = computeDirSize(targetDir),
      version = 1,
      authorNodeId = authorNodeId,
      isReplicated = isReplicated,
      updatedAt = System.currentTimeMillis(),
    )
  }

  fun exportProjectToZipBytes(projectDir: File): ByteArray {
    val baseCanon = projectDir.canonicalFile
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
      baseCanon
        .walkTopDown()
        .filter { it.isFile }
        .forEach { file ->
          val rel = file.canonicalFile.relativeTo(baseCanon).path.replace(File.separatorChar, '/')
          zos.putNextEntry(ZipEntry(rel))
          FileInputStream(file).use { fis -> fis.copyTo(zos) }
          zos.closeEntry()
        }
    }
    return baos.toByteArray()
  }

  fun exportProjectToUri(projectDir: File, destUri: Uri): Int {
    val bytes = exportProjectToZipBytes(projectDir)
    appContext.contentResolver.openOutputStream(destUri)?.use { os -> os.write(bytes) }
      ?: throw IllegalArgumentException("No se pudo escribir el archivo ZIP de destino")
    return bytes.size
  }

  fun sanitizeSlug(rawName: String, suffix: String): String {
    val cleaned =
      rawName
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(20)
        .ifBlank { "srv" }
    return "$cleaned-$suffix"
  }

  private fun detectRuntimeAndEntry(files: List<String>): Pair<ServerRuntimeType, String> {
    val html = files.firstOrNull { it.endsWith("index.html", ignoreCase = true) }
      ?: files.firstOrNull { it.endsWith(".html", ignoreCase = true) }
    if (html != null) return ServerRuntimeType.WEB to html
    val py = files.firstOrNull { it.endsWith("main.py", ignoreCase = true) }
      ?: files.firstOrNull { it.endsWith(".py", ignoreCase = true) }
    if (py != null) return ServerRuntimeType.PYTHON to py
    val js = files.firstOrNull { it.endsWith("server.js", ignoreCase = true) }
      ?: files.firstOrNull { it.endsWith(".js", ignoreCase = true) }
    if (js != null) return ServerRuntimeType.JS_API to js
    val sql = files.firstOrNull { it.endsWith(".sql", ignoreCase = true) }
    if (sql != null) return ServerRuntimeType.SQLITE to sql
    return ServerRuntimeType.WEB to (files.firstOrNull() ?: "index.html")
  }

  companion object {
    private const val MAX_ZIP_BYTES = 15 * 1024 * 1024L
    private const val MAX_PROJECT_BYTES = 25 * 1024 * 1024L
    private const val MAX_TEXT_READ_BYTES = 1024 * 1024L
    private const val MAX_ZIP_ENTRIES = 300
  }
}
