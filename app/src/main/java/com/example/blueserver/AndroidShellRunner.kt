package com.example.blueserver

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Executes real POSIX/Android shell commands using `/system/bin/sh -c` strictly
 * inside the app's sandboxed project directory. No root, no dynamic native code
 * loading, bounded timeout, and bounded output buffers.
 */
object AndroidShellRunner {

  private const val DEFAULT_TIMEOUT_MS = 10_000L
  private const val MAX_OUTPUT_BYTES = 64 * 1024

  suspend fun runCommand(
    command: String,
    projectDir: File,
    workingDir: File = projectDir,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
  ): ScriptExecutionResult =
    withContext(Dispatchers.IO) {
      val startedAt = System.currentTimeMillis()
      val safeProjectDir = projectDir.apply { mkdirs() }.canonicalFile
      val safeWorkDir =
        runCatching { workingDir.canonicalFile }
          .getOrNull()
          ?.takeIf {
            it.exists() &&
              it.isDirectory &&
              (it == safeProjectDir || it.path.startsWith(safeProjectDir.path + File.separator))
          } ?: safeProjectDir

      val shellPath =
        listOf("/system/bin/sh", "/bin/sh").firstOrNull { File(it).canExecute() } ?: "sh"

      val tmpDir = File(safeProjectDir, ".tmp").apply { mkdirs() }
      var process: Process? = null
      try {
        val pb =
          ProcessBuilder(shellPath, "-c", command).apply {
            directory(safeWorkDir)
            val env = environment()
            env["HOME"] = safeProjectDir.absolutePath
            env["TMPDIR"] = tmpDir.absolutePath
            env["PWD"] = safeWorkDir.absolutePath
            env["BLUESERVER_ROOT"] = safeProjectDir.absolutePath
            val currentPath = env["PATH"].orEmpty()
            if (currentPath.isBlank()) {
              env["PATH"] = "/system/bin:/system/xbin:/usr/bin:/bin"
            }
          }
        process = pb.start()

        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        val stdoutThread =
          Thread { readCapped(process.inputStream, stdoutBuf, MAX_OUTPUT_BYTES) }.apply {
            isDaemon = true
            start()
          }
        val stderrThread =
          Thread { readCapped(process.errorStream, stderrBuf, MAX_OUTPUT_BYTES) }.apply {
            isDaemon = true
            start()
          }

        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
          process.destroyForcibly()
          stdoutThread.join(500L)
          stderrThread.join(500L)
          return@withContext ScriptExecutionResult(
            success = false,
            stdout = String(stdoutBuf.toByteArray(), StandardCharsets.UTF_8).trimEnd(),
            stderr = "Tiempo de espera agotado (${timeoutMs / 1000}s).",
            durationMs = System.currentTimeMillis() - startedAt,
          )
        }

        stdoutThread.join(1_000L)
        stderrThread.join(1_000L)
        val exitCode = process.exitValue()
        val outText = String(stdoutBuf.toByteArray(), StandardCharsets.UTF_8).trimEnd()
        val errText = String(stderrBuf.toByteArray(), StandardCharsets.UTF_8).trimEnd()

        ScriptExecutionResult(
          success = exitCode == 0,
          stdout = outText,
          stderr =
            if (exitCode != 0 && errText.isBlank()) "Código de salida: $exitCode" else errText,
          returnValue = if (exitCode == 0) "" else "exit=$exitCode",
          durationMs = System.currentTimeMillis() - startedAt,
        )
      } catch (t: Throwable) {
        ScriptExecutionResult(
          success = false,
          stdout = "",
          stderr = t.message ?: "No se pudo ejecutar shell ($shellPath)",
          durationMs = System.currentTimeMillis() - startedAt,
        )
      } finally {
        process?.destroy()
      }
    }

  private fun readCapped(input: InputStream, target: ByteArrayOutputStream, maxBytes: Int) {
    val buffer = ByteArray(4096)
    var total = 0
    var truncated = false
    try {
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        if (total < maxBytes) {
          val toWrite = minOf(read, maxBytes - total)
          target.write(buffer, 0, toWrite)
          total += toWrite
          if (read > toWrite) truncated = true
        } else {
          truncated = true
        }
      }
      if (truncated) {
        target.write("\n… (salida truncada a ${maxBytes / 1024} KB)".toByteArray(StandardCharsets.UTF_8))
      }
    } catch (_: Throwable) {
      // Stream closed during teardown
    }
  }
}
