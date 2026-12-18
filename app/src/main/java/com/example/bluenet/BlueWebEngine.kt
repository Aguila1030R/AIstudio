package com.example.bluenet

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.local.WebPageEntity
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking

object BlueWebEngine {

  val STARTER_TEMPLATES: List<Triple<String, String, String>> =
    listOf(
      Triple(
        "Personal",
        "Mi página personal",
        """
        <div class="card">
          <span class="badge">SITIO PERSONAL</span>
          <h1>Hola, soy un nodo BlueNet</h1>
          <p>Comparte tu estado, enlaces a otras páginas <code>*.bluenet</code> o notas locales sin depender de internet.</p>
          <p><a class="btn" href="https://inicio.bluenet">Ir a inicio.bluenet</a></p>
        </div>
        """.trimIndent(),
      ),
      Triple(
        "Noticias",
        "Boletín informativo",
        """
        <div class="card">
          <span class="badge">BOLETÍN LOCAL</span>
          <h1>Avisos recientes</h1>
          <ul>
            <li><strong>Punto de encuentro:</strong> Plaza central, 18:00 h.</li>
            <li><strong>Estado de red:</strong> Retransmisión Mesh activa por Bluetooth.</li>
          </ul>
        </div>
        """.trimIndent(),
      ),
      Triple(
        "Comunidad",
        "Comunidad vecinal",
        """
        <div class="card">
          <span class="badge">COMUNIDAD</span>
          <h1>Grupo Local BlueNet</h1>
          <p>Espacio abierto para coordinar recursos, documentos y mensajes sin conexión a internet.</p>
          <div class="actions">
            <a class="btn" href="https://comunidad.bluenet">Ver comunidad</a>
          </div>
        </div>
        """.trimIndent(),
      ),
    )

  fun buildDocumentHtml(page: WebPageEntity): String {
    val safeTitle = escapeHtml(page.title)
    val safeDomain = escapeHtml(page.domain)
    val safeAuthor = escapeHtml(page.authorName)
    val customCss = page.cssContent.trim()
    val customJs = page.jsContent.trim()

    return """
      <!DOCTYPE html>
      <html lang="es">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
        <meta http-equiv="Content-Security-Policy" content="default-src 'self' 'unsafe-inline' data: https://*.bluenet http://*.bluenet; connect-src 'none'; img-src 'self' data:;" />
        <title>$safeTitle — $safeDomain</title>
        <style>
          :root {
            color-scheme: dark;
            --bg: #080d18;
            --surface: #0e1626;
            --surface-high: #152136;
            --outline: #263a5c;
            --blue: #3b82f6;
            --cyan: #38bdf8;
            --text: #f1f5f9;
            --muted: #94a3b8;
          }
          * { box-sizing: border-box; }
          body {
            margin: 0;
            padding: 16px;
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            background: var(--bg);
            color: var(--text);
            line-height: 1.55;
          }
          .meta-bar {
            display: flex;
            justify-content: space-between;
            align-items: center;
            font-size: 12px;
            color: var(--muted);
            padding-bottom: 12px;
            margin-bottom: 14px;
            border-bottom: 1px solid var(--outline);
          }
          .hero, .card {
            background: var(--surface);
            border: 1px solid var(--outline);
            border-radius: 16px;
            padding: 18px;
            margin-bottom: 14px;
          }
          .grid {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
            gap: 12px;
          }
          .badge {
            display: inline-block;
            background: #132d5e;
            color: var(--cyan);
            border: 1px solid rgba(56, 189, 248, 0.35);
            border-radius: 999px;
            padding: 3px 10px;
            font-size: 11px;
            font-weight: 700;
            letter-spacing: 0.4px;
            margin-bottom: 10px;
          }
          h1, h2, h3 { margin: 4px 0 10px; color: #ffffff; }
          p, li { color: var(--muted); }
          strong { color: var(--text); }
          code {
            background: var(--surface-high);
            color: var(--cyan);
            padding: 2px 6px;
            border-radius: 6px;
            font-family: monospace;
          }
          .actions {
            display: flex;
            flex-wrap: wrap;
            gap: 10px;
            margin-top: 14px;
          }
          a.btn {
            display: inline-block;
            background: var(--blue);
            color: #ffffff;
            text-decoration: none;
            padding: 10px 16px;
            border-radius: 12px;
            font-weight: 600;
            font-size: 14px;
          }
          a.btn.secondary {
            background: var(--surface-high);
            border: 1px solid var(--outline);
            color: var(--cyan);
          }
          $customCss
        </style>
      </head>
      <body>
        <div class="meta-bar">
          <span><strong>$safeDomain</strong> • v${page.version}</span>
          <span>Por $safeAuthor • ${if (page.hopCount == 0) "Local" else "${page.hopCount} salto(s)"}</span>
        </div>
        ${page.htmlContent}
        ${if (customJs.isNotBlank()) "<script>$customJs</script>" else ""}
      </body>
      </html>
    """.trimIndent()
  }

  fun buildNotFoundHtml(domain: String): String {
    val safe = escapeHtml(domain)
    return """
      <!DOCTYPE html>
      <html lang="es">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
        <style>
          body { margin:0; padding:24px; background:#080d18; color:#f1f5f9; font-family:sans-serif; }
          .box { background:#0e1626; border:1px solid #263a5c; border-radius:16px; padding:20px; }
          h2 { margin-top:0; color:#60a5fa; }
          p { color:#94a3b8; line-height:1.5; }
          a { display:inline-block; margin-top:12px; background:#3b82f6; color:#fff; padding:10px 16px; border-radius:12px; text-decoration:none; font-weight:600; }
        </style>
      </head>
      <body>
        <div class="box">
          <h2>Página no sincronizada aún</h2>
          <p>No encontramos <strong>$safe</strong> en la caché local de este teléfono.</p>
          <p>Conéctate a un nodo cercano que la tenga para sincronizarla por Bluetooth, o créala tú mismo con <strong>+ Publicar</strong>.</p>
          <a href="https://inicio.bluenet">Volver a inicio.bluenet</a>
        </div>
      </body>
      </html>
    """.trimIndent()
  }

  fun isBlueNetUri(uri: Uri?): Boolean {
    val host = uri?.host?.lowercase() ?: return false
    return host.endsWith(".bluenet")
  }

  fun toInternalUrl(domain: String): String =
    "https://${BlueNetMeshRepository.normalizeBlueNetDomain(domain)}"

  private fun escapeHtml(input: String): String =
    input
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
}

class OfflineBlueWebClient(
  private val meshRepository: BlueNetMeshRepository,
  private val onDomainNavigated: (String) -> Unit,
) : WebViewClient() {

  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
    val uri = request?.url ?: return true
    if (BlueWebEngine.isBlueNetUri(uri)) {
      val domain = BlueNetMeshRepository.normalizeBlueNetDomain(uri.host.orEmpty())
      onDomainNavigated(domain)
      return false
    }
    // Block all external internet links strictly
    return true
  }

  override fun shouldInterceptRequest(
    view: WebView?,
    request: WebResourceRequest?,
  ): WebResourceResponse? {
    val uri = request?.url ?: return emptyForbiddenResponse()
    if (!BlueWebEngine.isBlueNetUri(uri)) {
      return emptyForbiddenResponse()
    }
    val domain = BlueNetMeshRepository.normalizeBlueNetDomain(uri.host.orEmpty())
    val html = runBlocking {
      val page = meshRepository.getWebPage(domain)
      if (page != null) BlueWebEngine.buildDocumentHtml(page)
      else BlueWebEngine.buildNotFoundHtml(domain)
    }
    return WebResourceResponse(
      "text/html",
      "UTF-8",
      ByteArrayInputStream(html.toByteArray(StandardCharsets.UTF_8)),
    )
  }

  private fun emptyForbiddenResponse(): WebResourceResponse {
    val body = "Blocked: BlueWeb operates offline only for *.bluenet."
    return WebResourceResponse(
      "text/plain",
      "UTF-8",
      403,
      "Offline Only",
      mapOf("Cache-Control" to "no-store"),
      ByteArrayInputStream(body.toByteArray(StandardCharsets.UTF_8)),
    )
  }
}
