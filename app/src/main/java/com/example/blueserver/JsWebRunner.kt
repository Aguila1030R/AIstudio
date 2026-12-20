package com.example.blueserver

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class BlueServerJsBridge(
  private val projectDirProvider: () -> File,
  private val sandboxManager: ProjectSandboxManager,
  private val sqliteManager: ProjectSqliteManager,
  private val localNodeId: String,
  private val onLog: (String) -> Unit,
  private val onApiCall: (method: String, path: String, body: String) -> String = { _, _, _ ->
    """{"ok":true}"""
  },
  private val onSendBlueChat: (peerOrEmpty: String, text: String) -> Boolean = { _, _ -> false },
) {
  @JavascriptInterface
  fun sqlite(sql: String): String =
    sqliteManager.executeSql(projectDirProvider(), sql).toJsonString()

  @JavascriptInterface
  fun readFile(path: String): String =
    runCatching { sandboxManager.readTextFile(projectDirProvider(), path) }.getOrElse { "" }

  @JavascriptInterface
  fun writeFile(path: String, content: String): Boolean =
    runCatching {
      sandboxManager.writeTextFile(projectDirProvider(), path, content)
      true
    }
      .getOrDefault(false)

  @JavascriptInterface
  fun listFiles(): String =
    JSONArray(sandboxManager.listAllRelativeFiles(projectDirProvider())).toString()

  @JavascriptInterface fun nodeId(): String = localNodeId

  @JavascriptInterface
  fun api(method: String, path: String, body: String): String = onApiCall(method, path, body)

  @JavascriptInterface
  fun sendMessage(peer: String, text: String): Boolean = onSendBlueChat(peer, text)

  @JavascriptInterface
  fun log(msg: String) {
    onLog(msg)
  }
}

class JsWebRunner(private val context: Context) {

  @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
  suspend fun evaluateScript(
    code: String,
    projectDir: File,
    sandboxManager: ProjectSandboxManager,
    sqliteManager: ProjectSqliteManager,
    localNodeId: String,
    requestJson: String? = null,
    onApiCall: (method: String, path: String, body: String) -> String = { _, _, _ ->
      """{"ok":true}"""
    },
    onSendBlueChat: (String, String) -> Boolean = { _, _ -> false },
  ): ScriptExecutionResult {
    val start = System.currentTimeMillis()
    val consoleLogs = StringBuilder()
    val consoleErrors = StringBuilder()

    return try {
      val resultValue =
        withTimeoutOrNull(4_500L) {
          withContext(Dispatchers.Main) {
            val done = CompletableDeferred<String>()
            val webView = WebView(context.applicationContext)
            try {
              webView.settings.javaScriptEnabled = true
              webView.settings.allowFileAccess = false
              webView.settings.allowContentAccess = false
              webView.settings.blockNetworkLoads = true
              webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
              val bridge =
                BlueServerJsBridge(
                  projectDirProvider = { projectDir },
                  sandboxManager = sandboxManager,
                  sqliteManager = sqliteManager,
                  localNodeId = localNodeId,
                  onLog = { consoleLogs.appendLine(it) },
                  onApiCall = onApiCall,
                  onSendBlueChat = onSendBlueChat,
                )
              webView.addJavascriptInterface(bridge, "BlueServer")
              webView.webChromeClient =
                object : WebChromeClient() {
                  override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                    if (cm != null) {
                      if (cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        consoleErrors.appendLine("[JS Error L${cm.lineNumber()}] ${cm.message()}")
                      } else {
                        consoleLogs.appendLine(cm.message())
                      }
                    }
                    return true
                  }
                }

              val reqDecl =
                if (!requestJson.isNullOrBlank()) "var request = $requestJson;" else ""
              val wrapped =
                """
                (function() {
                  $reqDecl
                  var console = {
                    log: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) {
                        parts.push(typeof arguments[i] === 'object' ? JSON.stringify(arguments[i]) : String(arguments[i]));
                      }
                      BlueServer.log(parts.join(' '));
                    },
                    error: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) parts.push(String(arguments[i]));
                      BlueServer.log('ERROR: ' + parts.join(' '));
                    }
                  };
                  try {
                    var __res = eval(${JSONObject.quote(code)});
                    return __res === undefined ? '' : (typeof __res === 'object' ? JSON.stringify(__res, null, 2) : String(__res));
                  } catch (e) {
                    BlueServer.log('ERROR: ' + e.message);
                    return '__ERR__:' + e.message;
                  }
                })();
                """.trimIndent()

              var executed = false
              webView.webViewClient =
                object : android.webkit.WebViewClient() {
                  override fun onPageFinished(view: WebView?, url: String?) {
                    if (executed) return
                    executed = true
                    webView.evaluateJavascript(wrapped) { raw ->
                      if (!done.isCompleted) done.complete(unquoteJsString(raw))
                    }
                  }
                }
              webView.loadDataWithBaseURL(
                "https://blueserver.local/",
                "<!DOCTYPE html><html><head><meta charset='utf-8'></head><body></body></html>",
                "text/html",
                "UTF-8",
                null,
              )
              done.await()
            } finally {
              webView.destroy()
            }
          }
        } ?: "__ERR__:Tiempo de espera agotado (4.5s)"

      val isErr = resultValue.startsWith("__ERR__:") || consoleErrors.isNotEmpty()
      val errText =
        buildString {
          if (resultValue.startsWith("__ERR__:")) appendLine(resultValue.removePrefix("__ERR__:"))
          if (consoleErrors.isNotEmpty()) append(consoleErrors.toString())
        }.trim()

      ScriptExecutionResult(
        success = !isErr,
        stdout = consoleLogs.toString().trimEnd(),
        stderr = errText,
        returnValue = if (resultValue.startsWith("__ERR__:")) "" else resultValue,
        durationMs = System.currentTimeMillis() - start,
      )
    } catch (t: Throwable) {
      ScriptExecutionResult(
        success = false,
        stdout = consoleLogs.toString().trimEnd(),
        stderr = t.message ?: "Motor WebView JS no disponible en este entorno",
        durationMs = System.currentTimeMillis() - start,
      )
    }
  }

  private fun unquoteJsString(raw: String?): String {
    if (raw == null || raw == "null") return ""
    return runCatching { JSONArray("[$raw]").optString(0, "") }.getOrDefault(raw)
  }
}
