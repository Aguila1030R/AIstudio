package com.example.blueserver

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.local.BlueServerDao
import com.example.data.local.ServerLogEntity
import com.example.data.local.ServerLogLevel
import com.example.data.local.ServerProjectEntity
import com.example.data.local.VirtualServerStatus
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

data class VirtualHttpRequest(
  val method: String = "GET",
  val port: Int,
  val path: String = "/",
  val body: String = "",
  val fromRemoteNodeId: String? = null,
)

data class VirtualHttpResponse(
  val statusCode: Int,
  val contentType: String,
  val bodyBytes: ByteArray,
) {
  val bodyText: String
    get() = String(bodyBytes, StandardCharsets.UTF_8)
}

class VirtualHttpRouter(
  private val dao: BlueServerDao,
  private val sandboxManager: ProjectSandboxManager,
  private val sqliteManager: ProjectSqliteManager,
  private val pythonInterpreter: MiniPythonInterpreter,
  private val jsRunner: JsWebRunner,
  private val localNodeId: String,
  private val onBotApiTrigger: suspend (projectId: String, method: String, path: String, body: String) -> Unit =
    { _, _, _, _ -> },
) {

  suspend fun handleRequest(req: VirtualHttpRequest): VirtualHttpResponse {
    val server =
      dao.getServerByPort(req.port)
        ?: return jsonError(404, "No hay ningún servidor en el puerto :${req.port}")

    if (server.status != VirtualServerStatus.RUNNING.name) {
      return jsonError(503, "El servidor '${server.name}' (:${server.virtualPort}) está detenido.")
    }
    if (req.fromRemoteNodeId != null && !server.allowRemoteBluetooth) {
      return jsonError(403, "Acceso remoto Bluetooth deshabilitado en :${server.virtualPort}")
    }

    val project =
      dao.getProjectById(server.projectId)
        ?: return jsonError(404, "Proyecto asociado no encontrado")

    dao.incrementServerRequestCount(server.serverId)
    val projectDir = sandboxManager.getProjectDir(project)
    val cleanPath = req.path.substringBefore('?').ifBlank { "/" }
    val queryString = req.path.substringAfter('?', "")

    dao.insertLog(
      ServerLogEntity(
        source = "Srv:${server.virtualPort}",
        level = ServerLogLevel.INFO.name,
        message = "${req.method} $cleanPath ${if (req.fromRemoteNodeId != null) "(remoto ${req.fromRemoteNodeId.take(6)})" else "(local)"}",
      )
    )

    if (cleanPath == "/api/status") {
      val tables = sqliteManager.listTables(projectDir)
      val files = sandboxManager.listAllRelativeFiles(projectDir)
      val payload =
        JSONObject().apply {
          put("ok", true)
          put("server", server.name)
          put("port", server.virtualPort)
          put("alias", server.domainAlias)
          put("nodeId", localNodeId)
          put("project", project.name)
          put("runtime", project.runtimeType)
          put("requests", server.requestCount + 1)
          put("sqliteTables", JSONArray(tables))
          put("files", JSONArray(files))
        }
      return VirtualHttpResponse(
        200,
        "application/json",
        payload.toString(2).toByteArray(StandardCharsets.UTF_8),
      )
    }

    if (cleanPath == "/api/sqlite") {
      val sql =
        extractSqlFromRequest(req.body, queryString)
          ?: return jsonError(400, "Envía SQL en el cuerpo JSON {\"sql\":\"...\"} o ?sql=...")
      val res = sqliteManager.executeSql(projectDir, sql)
      return VirtualHttpResponse(
        if (res.success) 200 else 400,
        "application/json",
        res.toJsonString().toByteArray(StandardCharsets.UTF_8),
      )
    }

    if (cleanPath.startsWith("/api/")) {
      onBotApiTrigger(project.projectId, req.method, cleanPath, req.body)
      return handleDynamicApiRoute(project, projectDir, req, cleanPath)
    }

    return serveStaticFile(project, projectDir, cleanPath)
  }

  /**
   * Serves a project directly for offline WebView preview without requiring a
   * virtual server port to be toggled ON first.
   */
  suspend fun handleDirectProjectRequest(
    project: ServerProjectEntity,
    req: VirtualHttpRequest,
  ): VirtualHttpResponse {
    val projectDir = sandboxManager.getProjectDir(project)
    val cleanPath = req.path.substringBefore('?').ifBlank { "/" }
    val queryString = req.path.substringAfter('?', "")

    if (cleanPath == "/api/status") {
      val tables = sqliteManager.listTables(projectDir)
      val files = sandboxManager.listAllRelativeFiles(projectDir)
      val payload =
        JSONObject().apply {
          put("ok", true)
          put("project", project.name)
          put("runtime", project.runtimeType)
          put("nodeId", localNodeId)
          put("directPreview", true)
          put("sqliteTables", JSONArray(tables))
          put("files", JSONArray(files))
        }
      return VirtualHttpResponse(
        200,
        "application/json",
        payload.toString(2).toByteArray(StandardCharsets.UTF_8),
      )
    }

    if (cleanPath == "/api/sqlite") {
      val sql =
        extractSqlFromRequest(req.body, queryString)
          ?: return jsonError(400, "Envía SQL en el cuerpo JSON {\"sql\":\"...\"} o ?sql=...")
      val res = sqliteManager.executeSql(projectDir, sql)
      return VirtualHttpResponse(
        if (res.success) 200 else 400,
        "application/json",
        res.toJsonString().toByteArray(StandardCharsets.UTF_8),
      )
    }

    if (cleanPath.startsWith("/api/")) {
      onBotApiTrigger(project.projectId, req.method, cleanPath, req.body)
      return handleDynamicApiRoute(project, projectDir, req, cleanPath)
    }

    return serveStaticFile(project, projectDir, cleanPath)
  }

  private suspend fun handleDynamicApiRoute(
    project: ServerProjectEntity,
    projectDir: File,
    req: VirtualHttpRequest,
    cleanPath: String,
  ): VirtualHttpResponse {
    val pyHandler = listOf("api.py", "server.py", "main.py").firstOrNull {
      File(projectDir, it).isFile
    }
    if (pyHandler != null) {
      val code = sandboxManager.readTextFile(projectDir, pyHandler)
      val bridge = DefaultPythonHostBridge(localNodeId, projectDir, sandboxManager, sqliteManager)
      val res =
        pythonInterpreter.execute(
          code,
          bridge,
          globalsSeed =
            mapOf(
              "request_method" to req.method,
              "request_path" to cleanPath,
              "request_body" to req.body,
            ),
        )
      return if (res.success) {
        val outObj =
          JSONObject().apply {
            put("ok", true)
            put("handler", pyHandler)
            put("path", cleanPath)
            put("output", res.stdout)
            put("durationMs", res.durationMs)
          }
        VirtualHttpResponse(200, "application/json", outObj.toString(2).toByteArray(StandardCharsets.UTF_8))
      } else {
        jsonError(500, res.stderr.ifBlank { "Error ejecutando $pyHandler" })
      }
    }

    val jsHandler = listOf("server.js", "api.js", "app.js").firstOrNull {
      File(projectDir, it).isFile
    }
    if (jsHandler != null) {
      val code = sandboxManager.readTextFile(projectDir, jsHandler)
      val reqJson =
        JSONObject().apply {
          put("method", req.method)
          put("path", cleanPath)
          put("body", req.body)
        }.toString()
      val res =
        jsRunner.evaluateScript(
          code = code,
          projectDir = projectDir,
          sandboxManager = sandboxManager,
          sqliteManager = sqliteManager,
          localNodeId = localNodeId,
          requestJson = reqJson,
        )
      return if (res.success) {
        val body =
          res.returnValue.ifBlank {
            JSONObject().apply {
              put("ok", true)
              put("handler", jsHandler)
              put("stdout", res.stdout)
            }.toString(2)
          }
        VirtualHttpResponse(200, "application/json", body.toByteArray(StandardCharsets.UTF_8))
      } else {
        jsonError(500, res.stderr.ifBlank { "Error ejecutando $jsHandler" })
      }
    }

    return jsonError(404, "No hay manejador API (server.js / api.py) en ${project.name}")
  }

  private fun serveStaticFile(
    project: ServerProjectEntity,
    projectDir: File,
    cleanPath: String,
  ): VirtualHttpResponse {
    val requestedRel =
      if (cleanPath == "/") {
        val resolved = ProjectPreviewResolver.resolve(project, projectDir, sandboxManager)
        if (resolved.htmlEntryPath != null) {
          resolved.htmlEntryPath
        } else {
          return VirtualHttpResponse(
            200,
            "text/html",
            """
            <html><body style="background:#080D18;color:#F1F5F9;font-family:sans-serif;padding:24px;">
            <h2 style="margin-top:0;">Proyecto de script (${project.name})</h2>
            <p style="color:#94A3B8;">Este proyecto no tiene una página HTML. Ábrelo en modo <strong>Consola</strong> para ejecutarlo y ver su salida.</p>
            </body></html>
            """.trimIndent().toByteArray(StandardCharsets.UTF_8),
          )
        }
      } else {
        cleanPath.trimStart('/')
      }

    var target =
      runCatching { sandboxManager.resolveSafe(projectDir, requestedRel) }.getOrNull()
        ?: return jsonError(403, "Ruta fuera del sandbox bloqueada")

    // If web entry lives in a subfolder (e.g. dist/index.html), resolve relative assets from there
    if (!target.exists() || !target.isFile) {
      val resolved = ProjectPreviewResolver.resolve(project, projectDir, sandboxManager)
      val htmlDir = resolved.htmlEntryPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
      if (htmlDir != null && cleanPath != "/") {
        val fallbackTarget =
          runCatching { sandboxManager.resolveSafe(projectDir, "$htmlDir/$requestedRel") }.getOrNull()
        if (fallbackTarget != null && fallbackTarget.exists() && fallbackTarget.isFile) {
          target = fallbackTarget
        }
      }
    }

    if (!target.exists() || !target.isFile) {
      return VirtualHttpResponse(
        404,
        "text/html",
        """
        <html><body style="background:#080D18;color:#F1F5F9;font-family:sans-serif;padding:24px;">
        <h2>404 — Recurso no encontrado</h2>
        <p>No existe <code>$requestedRel</code> en el proyecto <strong>${project.name}</strong>.</p>
        </body></html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8),
      )
    }

    val relPath = target.canonicalFile.relativeTo(projectDir.canonicalFile).path.replace(File.separatorChar, '/')
    val mime = mimeForFileName(target.name)
    val bytes = sandboxManager.readBytesFile(projectDir, relPath)
    return VirtualHttpResponse(200, mime, bytes)
  }

  private fun extractSqlFromRequest(body: String, query: String): String? {
    if (body.isNotBlank()) {
      val trimmed = body.trim()
      if (trimmed.startsWith("{")) {
        val sql = runCatching { JSONObject(trimmed).optString("sql", "") }.getOrNull()
        if (!sql.isNullOrBlank()) return sql
      }
      return trimmed
    }
    if (query.isNotBlank()) {
      val param =
        query.split('&').firstOrNull { it.startsWith("sql=") }?.substringAfter("sql=")
      if (!param.isNullOrBlank()) return Uri.decode(param)
    }
    return null
  }

  private fun jsonError(code: Int, message: String): VirtualHttpResponse {
    val body =
      JSONObject().apply {
        put("ok", false)
        put("status", code)
        put("error", message)
      }.toString(2)
    return VirtualHttpResponse(code, "application/json", body.toByteArray(StandardCharsets.UTF_8))
  }

  companion object {
    fun mimeForFileName(name: String): String =
      when (name.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "application/javascript"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "wasm" -> "application/wasm"
        "xml" -> "application/xml"
        "py", "sql", "sh", "txt", "md" -> "text/plain"
        else -> "text/plain"
      }
  }
}

/**
 * Offline-only WebViewClient serving BlueServer projects locally OR remotely over Bluetooth RFCOMM.
 */
class BlueServerPreviewWebViewClient(
  private val port: Int,
  private val remoteNodeId: String?,
  private val localRouter: VirtualHttpRouter,
  private val remoteFetcher: suspend (nodeId: String, port: Int, path: String) -> VirtualHttpResponse,
  private val directProject: ServerProjectEntity? = null,
) : WebViewClient() {

  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val uri = request?.url ?: return true
    val host = uri.host?.lowercase() ?: return true
    return host != "blueserver.local"
  }

  override fun shouldInterceptRequest(
    view: WebView?,
    request: WebResourceRequest?,
  ): WebResourceResponse {
    val uri = request?.url
    val host = uri?.host?.lowercase()
    if (host != "blueserver.local") {
      return WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Offline Only",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream("Blocked: BlueServer Preview is strictly offline.".toByteArray()),
      )
    }

    val rawPath =
      buildString {
        append(uri.path?.ifBlank { "/" } ?: "/")
        if (!uri.query.isNullOrBlank()) append("?${uri.query}")
      }

    val res = runBlocking {
      val req = VirtualHttpRequest(method = request.method ?: "GET", port = port, path = rawPath)
      when {
        !remoteNodeId.isNullOrBlank() -> remoteFetcher(remoteNodeId, port, rawPath)
        directProject != null -> localRouter.handleDirectProjectRequest(directProject, req)
        else -> localRouter.handleRequest(req)
      }
    }

    return WebResourceResponse(
      res.contentType,
      "UTF-8",
      res.statusCode,
      if (res.statusCode in 200..299) "OK" else "Error",
      mapOf("Cache-Control" to "no-store"),
      ByteArrayInputStream(res.bodyBytes),
    )
  }
}
