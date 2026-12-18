package com.example.blueserver

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class LocalLlmModelOption(
  val id: String,
  val displayName: String,
  val fileName: String,
  val downloadUrl: String,
  val approxSizeLabel: String,
  val minValidBytes: Long,
  val description: String,
)

data class InstalledLocalModel(
  val fileName: String,
  val filePath: String,
  val sizeBytes: Long,
)

data class LocalLlmUiState(
  val selectedModelId: String = "qwen3_0_6b",
  val preferGpu: Boolean = false,
  val installedModels: List<InstalledLocalModel> = emptyList(),
  val activeModelPath: String? = null,
  val activeModelName: String? = null,
  val activeBackendLabel: String = "CPU",
  val isLoadingModel: Boolean = false,
  val isModelReady: Boolean = false,
  val isGenerating: Boolean = false,
  val isDownloading: Boolean = false,
  val downloadProgress: Float = 0f,
  val downloadedMb: Long = 0L,
  val totalMb: Long = 0L,
  val statusMessage: String = "Sin modelo neuronal cargado (usando modo híbrido liviano).",
  val errorMessage: String? = null,
)

/**
 * Real on-device LLM runtime + downloader + ReAct tool-calling ("manos") built on LiteRT-LM.
 * Follows Google Android LiteRT-LM mandates:
 * - Never bundles .litertlm inside assets/ or APK.
 * - Single-thread ExecutorService + Mutex owns Engine & Conversation lifecycle.
 * - Closes Conversation first, then Engine, each exactly once.
 */
class LiteRtLocalLlmAgent(context: Context) {

  private val appContext = context.applicationContext
  private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }

  private val executor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "BlueAI-LiteRT").apply { isDaemon = true }
  }
  private val runtimeScope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
  private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val runtimeMutex = Mutex()

  private var engine: Engine? = null
  private var conversation: Conversation? = null
  private var activeDownloadJob: Job? = null

  private val _uiState = MutableStateFlow(LocalLlmUiState())
  val uiState: StateFlow<LocalLlmUiState> = _uiState.asStateFlow()

  init {
    refreshInstalledModels()
  }

  fun selectModelOption(modelId: String) {
    if (MODEL_CATALOG.any { it.id == modelId }) {
      _uiState.update { it.copy(selectedModelId = modelId, errorMessage = null) }
    }
  }

  fun setPreferGpu(preferGpu: Boolean) {
    _uiState.update { it.copy(preferGpu = preferGpu) }
  }

  fun refreshInstalledModels() {
    val found =
      modelsDir
        .listFiles { f -> f.isFile && f.name.endsWith(".litertlm", ignoreCase = true) && f.length() > 1_000_000L }
        ?.sortedByDescending { it.lastModified() }
        ?.map { f ->
          InstalledLocalModel(
            fileName = f.name,
            filePath = f.absolutePath,
            sizeBytes = f.length(),
          )
        }
        ?: emptyList()
    _uiState.update { it.copy(installedModels = found) }
  }

  fun startDownloadSelectedModel() {
    val option = MODEL_CATALOG.firstOrNull { it.id == _uiState.value.selectedModelId } ?: MODEL_CATALOG.first()
    if (_uiState.value.isDownloading) return

    activeDownloadJob?.cancel()
    activeDownloadJob =
      downloadScope.launch {
        _uiState.update {
          it.copy(
            isDownloading = true,
            downloadProgress = 0f,
            downloadedMb = 0L,
            totalMb = 0L,
            errorMessage = null,
            statusMessage = "Conectando para descargar ${option.displayName}...",
          )
        }

        val destFile = File(modelsDir, option.fileName)
        val partFile = File(modelsDir, "${option.fileName}.part")
        try {
          val bytesWritten = downloadWithRedirects(option.downloadUrl, partFile) { readBytes, totalBytes ->
            val pct = if (totalBytes > 0L) (readBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
            _uiState.update {
              it.copy(
                downloadProgress = pct,
                downloadedMb = readBytes / (1024L * 1024L),
                totalMb = totalBytes / (1024L * 1024L),
                statusMessage =
                  if (totalBytes > 0L) {
                    "Descargando ${option.displayName}: ${readBytes / (1024L * 1024L)} / ${totalBytes / (1024L * 1024L)} MB"
                  } else {
                    "Descargando ${option.displayName}: ${readBytes / (1024L * 1024L)} MB..."
                  },
              )
            }
          }

          if (bytesWritten < option.minValidBytes) {
            partFile.delete()
            throw IllegalStateException(
              "Archivo incompleto (${bytesWritten / (1024L * 1024L)} MB). Verifica tu conexión y reintenta."
            )
          }

          if (destFile.exists()) destFile.delete()
          if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
          }
          refreshInstalledModels()
          _uiState.update {
            it.copy(
              isDownloading = false,
              downloadProgress = 1f,
              statusMessage = "${option.displayName} descargado (${destFile.length() / (1024L * 1024L)} MB). Pulsa 'Cargar en RAM'.",
            )
          }
        } catch (ce: CancellationException) {
          partFile.delete()
          _uiState.update {
            it.copy(
              isDownloading = false,
              downloadProgress = 0f,
              statusMessage = "Descarga cancelada.",
            )
          }
          throw ce
        } catch (t: Throwable) {
          partFile.delete()
          _uiState.update {
            it.copy(
              isDownloading = false,
              downloadProgress = 0f,
              errorMessage = t.message ?: "Error descargando modelo local.",
              statusMessage = "Error al descargar ${option.displayName}.",
            )
          }
        }
      }
  }

  fun cancelDownload() {
    activeDownloadJob?.cancel()
    activeDownloadJob = null
  }

  suspend fun importModelFromUri(uri: Uri): Result<InstalledLocalModel> =
    withContext(Dispatchers.IO) {
      runCatching {
        val resolver = appContext.contentResolver
        var rawName: String? = null
        resolver.query(uri, null, null, null, null)?.use { cursor ->
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0 && cursor.moveToFirst()) rawName = cursor.getString(idx)
        }
        val cleanName =
          (rawName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "modelo_local.litertlm")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let { if (it.endsWith(".litertlm", ignoreCase = true)) it else "$it.litertlm" }

        val dest = File(modelsDir, cleanName)
        val tmp = File(modelsDir, "$cleanName.import.part")
        var total = 0L
        resolver.openInputStream(uri)?.use { input ->
          FileOutputStream(tmp).use { output ->
            val buf = ByteArray(64 * 1024)
            while (true) {
              val n = input.read(buf)
              if (n <= 0) break
              output.write(buf, 0, n)
              total += n
            }
          }
        } ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")

        if (total < 1_000_000L) {
          tmp.delete()
          throw IllegalArgumentException("El archivo no parece un modelo .litertlm válido.")
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
          tmp.copyTo(dest, overwrite = true)
          tmp.delete()
        }
        refreshInstalledModels()
        val imported = InstalledLocalModel(dest.name, dest.absolutePath, dest.length())
        _uiState.update {
          it.copy(
            errorMessage = null,
            statusMessage = "Modelo '${dest.name}' importado (${dest.length() / (1024L * 1024L)} MB).",
          )
        }
        imported
      }
    }

  fun deleteInstalledModel(filePath: String) {
    runtimeScope.launch {
      runtimeMutex.withLock {
        if (_uiState.value.activeModelPath == filePath) {
          releaseLocked()
        }
        runCatching { File(filePath).delete() }
        refreshInstalledModels()
        _uiState.update { it.copy(statusMessage = "Archivo de modelo eliminado.") }
      }
    }
  }

  fun loadModel(modelPath: String, context: AiLiveContext) {
    val file = File(modelPath)
    if (!file.exists() || file.length() < 1_000_000L) {
      _uiState.update {
        it.copy(errorMessage = "Archivo .litertlm no encontrado o inválido.")
      }
      return
    }
    runtimeScope.launch {
      runtimeMutex.withLock {
        if (engine?.engineConfig?.modelPath == modelPath && _uiState.value.isModelReady) {
          return@withLock
        }
        releaseLocked()
        _uiState.update {
          it.copy(
            isLoadingModel = true,
            errorMessage = null,
            statusMessage = "Cargando ${file.name} en memoria...",
          )
        }

        val tryGpu = _uiState.value.preferGpu
        val (loadedEngine, usedBackendLabel) =
          try {
            if (tryGpu) {
              try {
                val cfgGpu =
                  EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    cacheDir = appContext.cacheDir.path,
                  )
                Engine(cfgGpu).also { it.initialize() } to "GPU"
              } catch (_: Throwable) {
                val cfgCpu =
                  EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU(),
                    cacheDir = appContext.cacheDir.path,
                  )
                Engine(cfgCpu).also { it.initialize() } to "CPU (fallback)"
              }
            } else {
              val cfgCpu =
                EngineConfig(
                  modelPath = modelPath,
                  backend = Backend.CPU(),
                  cacheDir = appContext.cacheDir.path,
                )
              Engine(cfgCpu).also { it.initialize() } to "CPU"
            }
          } catch (t: Throwable) {
            releaseLocked()
            _uiState.update {
              it.copy(
                isLoadingModel = false,
                isModelReady = false,
                errorMessage = t.message ?: "No se pudo inicializar LiteRT-LM",
                statusMessage = "Error al cargar ${file.name}.",
              )
            }
            return@withLock
          }

        try {
          val conv =
            loadedEngine.createConversation(
              ConversationConfig(
                systemInstruction = Contents.of(buildTrainedSystemPrompt(context)),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.90, temperature = 0.4),
              )
            )
          engine = loadedEngine
          conversation = conv
          _uiState.update {
            it.copy(
              isLoadingModel = false,
              isModelReady = true,
              activeModelPath = modelPath,
              activeModelName = file.name,
              activeBackendLabel = usedBackendLabel,
              errorMessage = null,
              statusMessage = "${file.name} listo en $usedBackendLabel (100% offline con manos).",
            )
          }
        } catch (t: Throwable) {
          runCatching { loadedEngine.close() }
          engine = null
          conversation = null
          _uiState.update {
            it.copy(
              isLoadingModel = false,
              isModelReady = false,
              errorMessage = t.message ?: "Error creando conversación LiteRT-LM",
              statusMessage = "No se pudo iniciar la sesión neuronal.",
            )
          }
        }
      }
    }
  }

  fun unloadModel() {
    runtimeScope.launch {
      runtimeMutex.withLock {
        releaseLocked()
        _uiState.update {
          it.copy(statusMessage = "Modelo neuronal liberado de RAM (modo híbrido activo).")
        }
      }
    }
  }

  fun resetSession(context: AiLiveContext) {
    runtimeScope.launch {
      runtimeMutex.withLock {
        val activeEng = engine ?: return@withLock
        while (_uiState.value.isGenerating) {
          runCatching { conversation?.cancelProcess() }
          delay(100)
        }
        runCatching { conversation?.close() }
        conversation =
          runCatching {
            activeEng.createConversation(
              ConversationConfig(
                systemInstruction = Contents.of(buildTrainedSystemPrompt(context)),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.90, temperature = 0.4),
              )
            )
          }.getOrNull()
      }
    }
  }

  /**
   * Executes one full agent turn on the loaded local neural LLM, injecting live app context and
   * intercepting [[CMD: ...]] tool calls ("manos") to control Terminal, App, and Device hardware.
   */
  suspend fun runNeuralTurnWithHands(
    userPrompt: String,
    context: AiLiveContext,
    autoExecuteTerminal: Boolean,
    terminalExecutor: suspend (String) -> TerminalCommandOutput,
  ): AiChatMessage? {
    if (!_uiState.value.isModelReady || conversation == null) return null

    val resultDeferred = CompletableDeferred<AiChatMessage?>()
    runtimeScope.launch {
      runtimeMutex.withLock {
        val conv = conversation
        if (conv == null || !_uiState.value.isModelReady) {
          resultDeferred.complete(null)
          return@withLock
        }
        _uiState.update { it.copy(isGenerating = true, errorMessage = null) }
        try {
          val liveContextHeader = buildLiveTurnContextHeader(context)
          val rawReply = collectModelReply(conv, "$liveContextHeader\nUsuario: $userPrompt")
          val cleanedReply = stripThinkTags(rawReply)
          val commands = extractToolCommands(cleanedReply)
          val textBeforeTools = stripToolMarkup(cleanedReply)

          val executed = mutableListOf<TerminalCommandOutput>()
          val suggested = mutableListOf<String>()
          var finalText = textBeforeTools

          if (commands.isNotEmpty()) {
            if (autoExecuteTerminal) {
              for (cmd in commands.take(4)) {
                executed.add(terminalExecutor(cmd))
              }
              val observationPrompt = buildToolObservationPrompt(executed)
              val followUpRaw = collectModelReply(conv, observationPrompt)
              val followUpClean = stripToolMarkup(stripThinkTags(followUpRaw))
              if (followUpClean.isNotBlank()) {
                finalText =
                  if (textBeforeTools.isNotBlank()) "$textBeforeTools\n\n$followUpClean"
                  else followUpClean
              } else if (finalText.isBlank()) {
                finalText = "Acción ejecutada en la Terminal:"
              }
            } else {
              suggested.addAll(commands)
              if (finalText.isBlank()) {
                finalText = "Propongo ejecutar los siguientes comandos:"
              }
            }
          }

          resultDeferred.complete(
            AiChatMessage(
              id = UUID.randomUUID().toString(),
              isFromUser = false,
              text = finalText.ifBlank { "(El modelo no devolvió texto)" },
              executedCommands = executed,
              suggestedCommands = suggested,
            )
          )
        } catch (ce: CancellationException) {
          resultDeferred.complete(null)
          throw ce
        } catch (t: Throwable) {
          _uiState.update { it.copy(errorMessage = t.message ?: "Error en inferencia local") }
          resultDeferred.complete(null)
        } finally {
          _uiState.update { it.copy(isGenerating = false) }
        }
      }
    }
    return resultDeferred.await()
  }

  private suspend fun collectModelReply(conv: Conversation, prompt: String): String {
    val sb = StringBuilder()
    conv.sendMessageAsync(prompt).collect { chunk ->
      sb.append(chunk.toString())
    }
    return sb.toString().trim()
  }

  private suspend fun releaseLocked() {
    _uiState.update { it.copy(isModelReady = false, isLoadingModel = false) }
    while (_uiState.value.isGenerating) {
      runCatching { conversation?.cancelProcess() }
      delay(100)
    }
    runCatching { conversation?.close() }
    conversation = null
    runCatching { engine?.close() }
    engine = null
    _uiState.update {
      it.copy(
        activeModelPath = null,
        activeModelName = null,
        isModelReady = false,
        isGenerating = false,
      )
    }
  }

  fun shutdown() {
    activeDownloadJob?.cancel()
    downloadScope.cancel()
    runtimeScope
      .launch {
        runtimeMutex.withLock { releaseLocked() }
        executor.shutdown()
      }
      .invokeOnCompletion { runtimeScope.cancel() }
  }

  private fun downloadWithRedirects(
    rawUrl: String,
    destFile: File,
    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
  ): Long {
    var currentUrl = rawUrl
    var conn: HttpURLConnection? = null
    for (hop in 0 until 6) {
      val opened = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 20_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "BlueChat-LiteRT/1.0")
      }
      val code = opened.responseCode
      if (code in 300..399) {
        val next = opened.getHeaderField("Location")
        opened.disconnect()
        if (next.isNullOrBlank()) throw IllegalStateException("Redirección HTTP inválida ($code)")
        currentUrl = URL(URL(currentUrl), next).toString()
        continue
      }
      conn = opened
      break
    }

    val activeConn = conn ?: throw IllegalStateException("Demasiadas redirecciones al descargar modelo.")
    return try {
      if (activeConn.responseCode !in 200..299) {
        throw IllegalStateException("Error HTTP ${activeConn.responseCode} descargando modelo.")
      }
      val contentType = activeConn.contentType.orEmpty().lowercase()
      if (contentType.contains("text/html")) {
        throw IllegalStateException("El servidor devolvió HTML en lugar del archivo .litertlm.")
      }
      val totalBytes = activeConn.contentLengthLong
      var written = 0L
      var lastReportAt = 0L
      activeConn.inputStream.use { input ->
        FileOutputStream(destFile).use { output ->
          val buffer = ByteArray(64 * 1024)
          while (true) {
            if (!downloadScope.coroutineContext[Job]!!.isActive) {
              throw CancellationException("Download cancelled")
            }
            val n = input.read(buffer)
            if (n <= 0) break
            output.write(buffer, 0, n)
            written += n
            if (written - lastReportAt >= 256 * 1024 || (totalBytes > 0L && written == totalBytes)) {
              lastReportAt = written
              onProgress(written, totalBytes)
            }
          }
        }
      }
      written
    } finally {
      activeConn.disconnect()
    }
  }

  companion object {
    val MODEL_CATALOG =
      listOf(
        LocalLlmModelOption(
          id = "qwen3_0_6b",
          displayName = "Qwen3 0.6B (Liviana)",
          fileName = "Qwen3-0.6B.litertlm",
          downloadUrl =
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
          approxSizeLabel = "~614 MB",
          minValidBytes = 150L * 1024L * 1024L,
          description = "Gratis (Apache 2.0) • Rápida en CPU/GPU • Ideal para teléfonos estándar",
        ),
        LocalLlmModelOption(
          id = "gemma4_e2b",
          displayName = "Gemma 4 E2B (Avanzada)",
          fileName = "gemma-4-E2B-it.litertlm",
          downloadUrl =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
          approxSizeLabel = "~2.6 GB",
          minValidBytes = 500L * 1024L * 1024L,
          description = "Mayor calidad de diálogo • Recomendada para teléfonos con 6+ GB de RAM",
        ),
      )

    fun extractToolCommands(replyText: String): List<String> {
      val matches = Regex("\\[\\[CMD:\\s*([^\\]\\r\\n]+)\\]\\]").findAll(replyText)
      return matches.map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.distinct().toList()
    }

    fun stripThinkTags(text: String): String =
      text.replace(Regex("(?is)<think>.*?</think>"), "").trim()

    fun stripToolMarkup(text: String): String =
      text
        .replace(Regex("\\[\\[CMD:\\s*[^\\]\\r\\n]+\\]\\]"), "")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    fun buildLiveTurnContextHeader(ctx: AiLiveContext): String {
      val runningPorts =
        ctx.servers
          .filter { it.status == com.example.data.local.VirtualServerStatus.RUNNING.name }
          .joinToString { ":${it.virtualPort}" }
          .ifBlank { "ninguno" }
      return "[Estado app: usuario=${ctx.userName}, bt=${ctx.bluetoothAvailability}, enlaces=${ctx.activePeers.size}, proyecto=${ctx.activeProject?.slug ?: "ninguno"}, puertosActivos=$runningPorts, lider=${ctx.clusterOverview.leaderName}]"
    }

    fun buildToolObservationPrompt(outputs: List<TerminalCommandOutput>): String {
      val details =
        outputs.joinToString("\n") { out ->
          val body = listOf(out.stdout, out.stderr).filter { it.isNotBlank() }.joinToString(" | ").take(600)
          "$ ${out.command} (exit=${out.exitCode}): ${body.ifBlank { "OK" }}"
        }
      return "Resultado real ejecutado en el teléfono/app:\n$details\nResponde brevemente al usuario en español explicando el resultado sin emitir [[CMD:]]."
    }

    fun buildTrainedSystemPrompt(ctx: AiLiveContext): String =
      """
      Eres BlueAI, un asistente neuronal local dentro de BlueChat/BlueNet/BlueServer en Android.
      Responde siempre en español claro y conciso.

      SOBRE LA APP:
      - Inicio: Chat Bluetooth P2P cifrado AES-GCM, Radar BLE, notas de voz, fotos y archivos.
      - BlueNet: Red Mesh offline (#general, #sos), sitios locales *.bluenet y BlueSearch.
      - Servidor (BlueServer): Servidores virtuales por puerto (:8080), Terminal, Ejecutor (Python, JS, SQLite, ZIP, Bots) y Clúster Distribuido con elección automática de líder por batería/RAM y relevo al desconectarse.
      - Perfil & Ajustes: QR ECDSA y respaldos JSON SHA-256.

      TUS MANOS (HERRAMIENTAS REALES):
      Cuando el usuario pida una acción o datos en vivo del teléfono/app/servidores, emite uno o más comandos en líneas separadas usando EXACTAMENTE:
      [[CMD: <comando>]]

      Comandos disponibles:
      - Teléfono: sysinfo | battery | storage | vibrate 300 | volume up|down|mute|get|media 8 | flashlight on|off|toggle | clipboard read|copy "TXT" | tts "TXT" | notify "Título" "Mensaje" | open-settings bt|wifi|app
      - App/Bluetooth: app status | app nav inicio|bluenet|web|servidores|terminal|ejecutor|preview|cluster|ia|contactos|perfil|ajustes | app bt scan|wait|connect NOMBRE|disconnect | app chat CONTACTO "MSG" | app contacts | app sos "MSG" | app sync
      - Terminal/Servidores: ls | cat ARCHIVO | write ARCHIVO "CONTENIDO" | python ARCHIVO.py | js ARCHIVO.js | sqlite "SQL" | tables | servers | start 8080 | stop 8080 | curl :8080/api/status | bots | peers | cluster | elect | remote NODO CMD

      Ejemplos:
      Usuario: "¿Cuánta batería y RAM tengo?"
      Asistente: Voy a consultarlo ahora.
      [[CMD: sysinfo]]

      Usuario: "Prende la linterna y ve a Vista Previa"
      Asistente:
      [[CMD: flashlight on]]
      [[CMD: app nav preview]]

      Si el usuario solo pide una explicación o guía de cómo usar la app, NO emitas [[CMD:]]; explica paso a paso.
      Usuario actual: ${ctx.userName}. Contactos: ${ctx.contactsCount}. Paquetes Mesh: ${ctx.meshPacketsCount}.
      """.trimIndent()
  }
}
