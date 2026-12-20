package com.example.blueserver

import com.example.data.local.ServerProjectEntity
import java.io.File

enum class PreviewKind {
  WEB,
  CONSOLE,
}

data class ResolvedProjectPreview(
  val kind: PreviewKind,
  val entryFile: String,
  val htmlEntryPath: String?,
  val scriptEntryPath: String?,
)

/**
 * Determines whether a project should render as an interactive WebView preview
 * (for HTML/HTM/SVG web projects) or as an execution Console (for script-only
 * projects such as Python, JS console scripts, SQL, or shell scripts).
 */
object ProjectPreviewResolver {

  private val WEB_EXTENSIONS = setOf("html", "htm", "svg")
  private val SCRIPT_EXTENSIONS = setOf("py", "js", "mjs", "sql", "sh")

  fun isWebFile(path: String): Boolean {
    val ext = path.substringAfterLast('.', "").lowercase()
    return ext in WEB_EXTENSIONS
  }

  fun isScriptFile(path: String): Boolean {
    val ext = path.substringAfterLast('.', "").lowercase()
    return ext in SCRIPT_EXTENSIONS
  }

  fun resolve(
    project: ServerProjectEntity?,
    projectDir: File?,
    sandboxManager: ProjectSandboxManager,
  ): ResolvedProjectPreview {
    if (project == null || projectDir == null || !projectDir.exists()) {
      return ResolvedProjectPreview(PreviewKind.CONSOLE, "", null, null)
    }
    val allFiles = sandboxManager.listAllRelativeFiles(projectDir)
    val entry = project.entryFile.trim().trimStart('/')

    val webEntry =
      when {
        entry.isNotBlank() && isWebFile(entry) && allFiles.any { it.equals(entry, ignoreCase = true) } ->
          allFiles.first { it.equals(entry, ignoreCase = true) }
        allFiles.any { it.equals("index.html", ignoreCase = true) } ->
          allFiles.first { it.equals("index.html", ignoreCase = true) }
        allFiles.any { it.equals("index.htm", ignoreCase = true) } ->
          allFiles.first { it.equals("index.htm", ignoreCase = true) }
        allFiles.any { it.endsWith("/index.html", ignoreCase = true) } ->
          allFiles.filter { it.endsWith("/index.html", ignoreCase = true) }.minByOrNull { it.length }
        else -> allFiles.firstOrNull { isWebFile(it) }
      }

    val scriptEntry =
      when {
        entry.isNotBlank() && isScriptFile(entry) && allFiles.any { it.equals(entry, ignoreCase = true) } ->
          allFiles.first { it.equals(entry, ignoreCase = true) }
        else ->
          listOf("main.py", "bot.py", "api.py", "server.js", "app.js", "main.sh", "schema.sql")
            .firstNotNullOfOrNull { candidate -> allFiles.firstOrNull { it.equals(candidate, ignoreCase = true) } }
            ?: allFiles.firstOrNull { isScriptFile(it) }
      }

    return if (webEntry != null) {
      ResolvedProjectPreview(
        kind = PreviewKind.WEB,
        entryFile = webEntry,
        htmlEntryPath = webEntry,
        scriptEntryPath = scriptEntry,
      )
    } else {
      ResolvedProjectPreview(
        kind = PreviewKind.CONSOLE,
        entryFile = scriptEntry ?: entry,
        htmlEntryPath = null,
        scriptEntryPath = scriptEntry ?: entry.takeIf { it.isNotBlank() },
      )
    }
  }
}
