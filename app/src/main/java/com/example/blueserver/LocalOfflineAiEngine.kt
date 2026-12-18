package com.example.blueserver

import com.example.bluetooth.ActivePeerUi
import com.example.bluetooth.BluetoothAvailability
import com.example.data.local.ServerProjectEntity
import com.example.data.local.VirtualServerEntity
import com.example.data.local.VirtualServerStatus
import java.text.Normalizer
import java.util.UUID

data class AiLiveContext(
  val userName: String,
  val bluetoothAvailability: BluetoothAvailability,
  val activePeers: List<ActivePeerUi>,
  val activeProject: ServerProjectEntity?,
  val servers: List<VirtualServerEntity>,
  val clusterOverview: ClusterOverviewUi,
  val contactsCount: Int,
  val meshPacketsCount: Int,
)

data class AiChatMessage(
  val id: String = UUID.randomUUID().toString(),
  val isFromUser: Boolean,
  val text: String,
  val executedCommands: List<TerminalCommandOutput> = emptyList(),
  val suggestedCommands: List<String> = emptyList(),
  val quickPrompts: List<String> = emptyList(),
  val timestamp: Long = System.currentTimeMillis(),
)

private data class AiPlan(
  val replyText: String,
  val terminalCommands: List<String> = emptyList(),
  val topicId: String? = null,
  val quickPrompts: List<String> = emptyList(),
)

/**
 * 100% offline local AI assistant & natural-language-to-terminal agent.
 * Uses zero internet permissions or cloud endpoints: intent scoring, entity extraction,
 * multi-turn context, trained BlueChat/BlueServer knowledge base, and direct Terminal control.
 */
class LocalOfflineAiEngine {

  private var lastTopicId: String? = null
  private var lastGeneratedFile: String? = null

  fun buildWelcomeMessage(): AiChatMessage =
    AiChatMessage(
      isFromUser = false,
      text =
        "Hola, soy BlueAI (100% local y sin internet). Puedo enseñarte a usar toda la app paso a paso o controlar directamente la Terminal, tus servidores, el teléfono y la aplicación por ti.\n\nPrueba pedirme algo con tus palabras:",
      quickPrompts =
        listOf(
          "¿Cómo conecto dos teléfonos sin internet?",
          "Muestra batería, RAM y espacio del teléfono",
          "Crea un script Python hola.py y ejecútalo",
          "Estado de la app y servidores",
        ),
    )

  suspend fun processUserMessage(
    rawInput: String,
    context: AiLiveContext,
    autoExecuteTerminal: Boolean,
    terminalExecutor: suspend (String) -> TerminalCommandOutput,
  ): AiChatMessage {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) {
      return AiChatMessage(
        isFromUser = false,
        text = "Escribe una pregunta sobre BlueChat o una orden para la Terminal.",
      )
    }

    val plan = planResponse(trimmed, context)
    if (plan.topicId != null) lastTopicId = plan.topicId

    val executed = mutableListOf<TerminalCommandOutput>()
    val pendingSuggestions = mutableListOf<String>()

    if (plan.terminalCommands.isNotEmpty()) {
      if (autoExecuteTerminal) {
        for (cmd in plan.terminalCommands) {
          executed.add(terminalExecutor(cmd))
        }
      } else {
        pendingSuggestions.addAll(plan.terminalCommands)
      }
    }

    return AiChatMessage(
      isFromUser = false,
      text = plan.replyText,
      executedCommands = executed,
      suggestedCommands = pendingSuggestions,
      quickPrompts = plan.quickPrompts,
    )
  }

  private fun planResponse(raw: String, ctx: AiLiveContext): AiPlan {
    val norm = normalize(raw)

    // 1) Explicit shell prefix: "cmd: ..." or "/sh ..." or "ejecuta <comando>"
    if (raw.startsWith("cmd:", ignoreCase = true) || raw.startsWith("$ ")) {
      val cmd = raw.removePrefix("cmd:").removePrefix("CMD:").removePrefix("$ ").trim()
      if (cmd.isNotEmpty()) {
        return AiPlan(
          replyText = "Ejecutando comando directo en la Terminal:",
          terminalCommands = listOf(cmd),
        )
      }
    }

    // 2) Multi-turn follow-ups ("ejecutalo", "muestramelo", "mas detalle")
    if (norm in setOf("ejecutalo", "correlo", "pruebalo", "hazlo") && lastGeneratedFile != null) {
      val f = lastGeneratedFile!!
      val cmd = if (f.endsWith(".js")) "js $f" else if (f.endsWith(".sql")) "cat $f" else "python $f"
      return AiPlan(
        replyText = "Ejecutando `$cmd` desde la Terminal:",
        terminalCommands = listOf(cmd),
      )
    }
    if ((norm.contains("muestra") || norm.contains("ver archivo") || norm.contains("cat")) &&
      norm.contains("ese archivo") &&
      lastGeneratedFile != null
    ) {
      return AiPlan(
        replyText = "Leyendo `${lastGeneratedFile}`:",
        terminalCommands = listOf("cat ${lastGeneratedFile}"),
      )
    }

    // 3) Phone Hardware & Device Control intents
    checkPhoneControlIntent(raw, norm)?.let { return it }

    // 4) Live App & Bluetooth Control intents
    checkAppControlIntent(raw, norm, ctx)?.let { return it }

    // 5) Terminal / Code / SQLite / Server / Cluster actions
    checkServerTerminalActionIntent(raw, norm, ctx)?.let { return it }

    // 6) Trained Knowledge Base Q&A (how-to guides tailored to live app state)
    matchKnowledgeTopic(norm, ctx)?.let { return it }

    // 7) Fallback helpful response with quick prompts
    return AiPlan(
      replyText =
        "No estoy seguro de qué acción exacta buscas, pero puedo ayudarte con guías o ejecutar comandos por ti.\n\n" +
          "• Pregúntame cómo hacer algo (ej: \"¿Cómo creo un bot?\", \"¿Cómo envío archivos?\", \"¿Cómo funciona el clúster?\").\n" +
          "• O dame una orden (ej: \"Haz vibrar el teléfono\", \"Lista los archivos\", \"Busca dispositivos Bluetooth\", \"Crea servidor o prueba Python\").",
      quickPrompts =
        listOf(
          "Enséñame a usar toda la app",
          "Estado de la app y servidores",
          "Muestra batería y RAM",
          "Lista archivos del proyecto",
        ),
    )
  }

  private fun checkPhoneControlIntent(raw: String, norm: String): AiPlan? {
    // System info / battery / RAM / storage
    if (
      hasAny(norm, "bateria", "ram", "memoria", "espacio", "almacenamiento", "sysinfo", "info del telefono", "recursos del telefono") &&
        !norm.contains("como ") &&
        !norm.contains("explica") &&
        !norm.contains("lider")
    ) {
      val cmd =
        when {
          norm.contains("bateria") && !norm.contains("ram") && !norm.contains("espacio") -> "battery"
          norm.contains("almacenamiento") || norm.contains("espacio") && !norm.contains("ram") -> "storage"
          else -> "sysinfo"
        }
      return AiPlan(
        replyText = "Consultando telemetría real del dispositivo mediante la Terminal:",
        terminalCommands = listOf(cmd),
        quickPrompts = listOf("Haz vibrar el teléfono", "Consulta el volumen actual"),
      )
    }

    // Vibrate
    if (hasAny(norm, "vibra", "vibracion", "vibrar", "vibrate")) {
      val ms = Regex("\\b(\\d{2,4})\\b").find(norm)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(80, 2000) ?: 300
      return AiPlan(
        replyText = "Activando vibración del teléfono (${ms}ms) desde la Terminal:",
        terminalCommands = listOf("vibrate $ms"),
      )
    }

    // Flashlight / torch
    if (hasAny(norm, "linterna", "flash", "torch")) {
      val mode =
        when {
          hasAny(norm, "apaga", "desactiva", "off") -> "off"
          hasAny(norm, "enciende", "prende", "activa", "on") -> "on"
          else -> "toggle"
        }
      return AiPlan(
        replyText = "Controlando la linterna LED del dispositivo:",
        terminalCommands = listOf("flashlight $mode"),
      )
    }

    // Volume
    if (hasAny(norm, "volumen", "volume", "silencia", "mute")) {
      val num = Regex("\\b(\\d{1,2})\\b").find(norm)?.groupValues?.get(1)
      val cmd =
        when {
          hasAny(norm, "silencia", "mute", "cero") -> "volume mute"
          hasAny(norm, "sube", "aumenta", "mas alto", "arriba") -> "volume up"
          hasAny(norm, "baja", "disminuye", "menos", "abajo") -> "volume down"
          num != null -> "volume media $num"
          else -> "volume get"
        }
      return AiPlan(
        replyText = "Ajustando volumen multimedia desde la Terminal:",
        terminalCommands = listOf(cmd),
      )
    }

    // TTS / Speak
    if (hasAny(norm, "lee en voz alta", "di en voz alta", "habla:", "speak ", "tts ")) {
      val spoken =
        raw.replace(Regex("(?i)^(lee en voz alta|di en voz alta|habla:?|speak|tts)\\s*"), "")
          .trim()
          .ifBlank { "Hola, soy BlueAI operando sin internet." }
      return AiPlan(
        replyText = "Enviando texto al motor de voz offline del teléfono:",
        terminalCommands = listOf("tts \"${escapeQuotes(spoken)}\""),
      )
    }

    // Notification
    if (hasAny(norm, "manda una notificacion", "envia una notificacion", "crea una notificacion", "notificacion de prueba")) {
      val msg =
        raw.substringAfter("diciendo", "").ifBlank {
          raw.substringAfter(":", "").ifBlank { "Aviso local desde BlueAI" }
        }.trim()
      return AiPlan(
        replyText = "Enviando notificación local en este teléfono:",
        terminalCommands = listOf("notify \"BlueAI\" \"${escapeQuotes(msg)}\""),
      )
    }

    // Clipboard
    if (hasAny(norm, "portapapeles", "clipboard")) {
      val toCopy = Regex("(?i)copia\\s+(.+?)\\s+(?:al|en el)\\s+portapapeles").find(raw)?.groupValues?.get(1)
      val cmd =
        if (!toCopy.isNullOrBlank()) "clipboard copy \"${escapeQuotes(toCopy)}\""
        else "clipboard read"
      return AiPlan(
        replyText = "Accediendo al portapapeles del dispositivo:",
        terminalCommands = listOf(cmd),
      )
    }

    // Open Android system settings
    if (hasAny(norm, "ajustes de bluetooth del sistema", "configuracion de bluetooth del telefono", "abre ajustes del sistema")) {
      val target = if (norm.contains("wifi")) "wifi" else if (norm.contains("bluetooth")) "bluetooth" else "app"
      return AiPlan(
        replyText = "Abriendo configuración del sistema Android:",
        terminalCommands = listOf("open-settings $target"),
      )
    }

    return null
  }

  private fun checkAppControlIntent(raw: String, norm: String, ctx: AiLiveContext): AiPlan? {
    // App status
    if (hasAny(norm, "estado de la app", "resumen de la app", "diagnostico", "como esta la app", "app status")) {
      return AiPlan(
        replyText = "Obteniendo estado en vivo de BlueChat, Bluetooth, BlueNet y servidores:",
        terminalCommands = listOf("app status"),
      )
    }

    // Bluetooth discovery / waiting / disconnect / connect
    if (hasAny(norm, "busca dispositivos", "escanea bluetooth", "escanear dispositivos", "buscar bluetooth")) {
      return AiPlan(
        replyText = "Iniciando búsqueda de dispositivos Bluetooth cercanos desde la app:",
        terminalCommands = listOf("app bt scan"),
      )
    }
    if (hasAny(norm, "espera conexion", "esperar conexiones", "modo escucha", "hacer visible")) {
      return AiPlan(
        replyText = "Activando servidor de escucha BlueChat para recibir conexiones entrantes:",
        terminalCommands = listOf("app bt wait"),
      )
    }
    if (hasAny(norm, "desconecta bluetooth", "desconectar bluetooth", "cerrar conexiones")) {
      return AiPlan(
        replyText = "Cerrando conexiones Bluetooth activas:",
        terminalCommands = listOf("app bt disconnect"),
      )
    }
    val connectMatch = Regex("(?i)conect(?:ate|ar(?:me)?)\\s+(?:a|con)\\s+([A-Za-z0-9:_ .-]+)").find(raw)
    if (connectMatch != null && !norm.contains("como ")) {
      val target = connectMatch.groupValues[1].trim()
      return AiPlan(
        replyText = "Intentando conectar por Bluetooth con '$target':",
        terminalCommands = listOf("app bt connect \"${escapeQuotes(target)}\""),
      )
    }

    // Send BlueChat message
    val chatMatch =
      Regex("(?i)(?:envia|manda)(?:le)?\\s+(?:un\\s+)?mensaje\\s+a\\s+([^\\s]+)\\s+(?:diciendo|que\\s+diga|:)\\s*(.+)")
        .find(raw)
    if (chatMatch != null) {
      val target = chatMatch.groupValues[1].trim()
      val msg = chatMatch.groupValues[2].trim().trim('"')
      return AiPlan(
        replyText = "Enviando mensaje cifrado en BlueChat a '$target':",
        terminalCommands = listOf("app chat \"${escapeQuotes(target)}\" \"${escapeQuotes(msg)}\""),
      )
    }

    // Publish SOS or BlueNet post
    if (hasAny(norm, "alerta sos", "envia sos", "manda sos", "publica sos") && !norm.contains("como ")) {
      val body =
        raw.replace(Regex("(?i)^.*?(alerta sos|envia sos|manda sos|publica sos)\\s*(diciendo|con|:)?\\s*"), "")
          .trim()
          .ifBlank { "Solicitud de ayuda enviada desde BlueAI" }
      return AiPlan(
        replyText = "Publicando alerta prioritaria #sos en BlueNet Mesh:",
        terminalCommands = listOf("app sos \"${escapeQuotes(body)}\""),
      )
    }

    if (hasAny(norm, "sincroniza", "sync") && !norm.contains("como ")) {
      return AiPlan(
        replyText = "Sincronizando publicaciones BlueNet Mesh y proyectos del clúster por Bluetooth:",
        terminalCommands = listOf("app sync"),
      )
    }

    // App Navigation
    if (hasAny(norm, "ve a ", "ir a ", "abre la pestana", "abre ", "muevete a ", "muestra el ", "muestra la ") &&
      !norm.contains("archivo")
    ) {
      val dest =
        when {
          hasAny(norm, "inicio", "home", "chats") -> "inicio"
          hasAny(norm, "vista previa", "preview", "navegador del servidor") -> "preview"
          hasAny(norm, "terminal") -> "terminal"
          hasAny(norm, "ejecutor", "editor", "bots") -> "ejecutor"
          hasAny(norm, "cluster", "jerarquia", "lider") -> "cluster"
          hasAny(norm, "servidores") -> "servidores"
          hasAny(norm, "blueweb", "web offline") -> "web"
          hasAny(norm, "bluenet", "malla") -> "bluenet"
          hasAny(norm, "contactos") -> "contactos"
          hasAny(norm, "perfil", "mi qr") -> "perfil"
          hasAny(norm, "ajustes", "configuracion") -> "ajustes"
          else -> null
        }
      if (dest != null) {
        return AiPlan(
          replyText = "Navegando a '$dest' en la aplicación:",
          terminalCommands = listOf("app nav $dest"),
          quickPrompts = listOf("¿Qué puedo hacer aquí?", "Estado de la app"),
        )
      }
    }

    if (norm.contains("contactos") && hasAny(norm, "lista", "muestra", "ver", "quienes")) {
      return AiPlan(
        replyText = "Listando contactos guardados en BlueChat (${ctx.contactsCount}):",
        terminalCommands = listOf("app contacts"),
      )
    }

    return null
  }

  private fun checkServerTerminalActionIntent(raw: String, norm: String, ctx: AiLiveContext): AiPlan? {
    // List files
    if (hasAny(norm, "lista archivos", "lista los archivos", "ver archivos", "que archivos hay", "ls")) {
      return AiPlan(
        replyText = "Listando archivos del proyecto '${ctx.activeProject?.name ?: "actual"}':",
        terminalCommands = listOf("ls"),
        quickPrompts = listOf("Muestra las tablas SQLite", "Crea un script Python de prueba"),
      )
    }

    // Read file
    val readMatch = Regex("(?i)(?:lee|muestra|abre|cat)\\s+(?:el\\s+archivo\\s+)?([A-Za-z0-9_./-]+\\.[a-z0-9]+)").find(raw)
    if (readMatch != null) {
      val file = readMatch.groupValues[1]
      return AiPlan(
        replyText = "Mostrando contenido de `$file`:",
        terminalCommands = listOf("cat $file"),
      )
    }

    // Create & run Python script
    if (hasAny(norm, "crea", "escribe", "genera", "prueba") && hasAny(norm, "python", ".py")) {
      val fileMatch = Regex("([A-Za-z0-9_-]+\\.py)").find(raw)
      val fileName = fileMatch?.groupValues?.get(1) ?: "ia_demo.py"
      val sampleCode =
        when {
          norm.contains("sqlite") || norm.contains("tabla") ->
            "import sqlite3\\nsqlite3.exec(\"CREATE TABLE IF NOT EXISTS registro(id INTEGER PRIMARY KEY, nota TEXT); INSERT INTO registro(nota) VALUES('Creado por BlueAI');\")\\nprint('Filas:', sqlite3.query(\"SELECT * FROM registro;\"))"
          norm.contains("fibonacci") || norm.contains("calcul") ->
            "a, b = 0, 1\\nseq = []\\nfor i in range(8):\\n    seq.append(a)\\n    a, b = b, a + b\\nprint('Fibonacci:', seq)"
          else ->
            "import math\\nprint('Hola desde BlueAI sin internet!')\\nprint('Raiz de 2025 =', round(math.sqrt(2025), 2))"
        }
      lastGeneratedFile = fileName
      return AiPlan(
        replyText = "Creando `$fileName` en el sandbox del proyecto y ejecutándolo con el intérprete Python offline:",
        terminalCommands = listOf("write $fileName \"$sampleCode\"", "python $fileName"),
        quickPrompts = listOf("Lee ese archivo", "Lista los archivos"),
      )
    }

    // Run an existing .py or .js file
    val runPyMatch = Regex("(?i)(?:ejecuta|corre|run)\\s+([A-Za-z0-9_./-]+\\.py)").find(raw)
    if (runPyMatch != null) {
      val file = runPyMatch.groupValues[1]
      return AiPlan(
        replyText = "Ejecutando `$file` en Python:",
        terminalCommands = listOf("python $file"),
      )
    }
    val runJsMatch = Regex("(?i)(?:ejecuta|corre|run)\\s+([A-Za-z0-9_./-]+\\.js)").find(raw)
    if (runJsMatch != null) {
      val file = runJsMatch.groupValues[1]
      return AiPlan(
        replyText = "Ejecutando `$file` en JavaScript:",
        terminalCommands = listOf("js $file"),
      )
    }

    // SQLite actions
    if (hasAny(norm, "muestra las tablas", "ver tablas", "tablas sqlite", "que tablas hay")) {
      return AiPlan(
        replyText = "Consultando tablas de SQLite (`data.db`) en el proyecto activo:",
        terminalCommands = listOf("tables"),
      )
    }
    if (hasAny(norm, "select ", "create table", "insert into", "ejecuta sql")) {
      val sql =
        raw.replace(Regex("(?i)^.*?(ejecuta sql:?|sql:?)\\s*"), "").trim().trim('"')
      if (sql.contains("SELECT", ignoreCase = true) ||
        sql.contains("CREATE", ignoreCase = true) ||
        sql.contains("INSERT", ignoreCase = true)
      ) {
        return AiPlan(
          replyText = "Ejecutando consulta real en SQLite del proyecto:",
          terminalCommands = listOf("sqlite \"${escapeQuotes(sql)}\""),
        )
      }
    }

    // Virtual servers start / stop / status / curl
    if (hasAny(norm, "lista servidores", "lista los servidores", "servidores activos", "ver servidores", "puertos activos") &&
      !norm.contains("como ")
    ) {
      return AiPlan(
        replyText = "Consultando servidores virtuales registrados:",
        terminalCommands = listOf("servers"),
      )
    }
    val startPort = Regex("(?i)(?:inicia|enciende|arranca)\\s+(?:el\\s+)?servidor\\s*:?(\\d{4,5})").find(raw)
    if (startPort != null) {
      val p = startPort.groupValues[1]
      return AiPlan(
        replyText = "Iniciando servidor virtual en el puerto :$p:",
        terminalCommands = listOf("start $p"),
      )
    }
    val stopPort = Regex("(?i)(?:deten|apaga|para)\\s+(?:el\\s+)?servidor\\s*:?(\\d{4,5})").find(raw)
    if (stopPort != null) {
      val p = stopPort.groupValues[1]
      return AiPlan(
        replyText = "Deteniendo servidor virtual :$p:",
        terminalCommands = listOf("stop $p"),
      )
    }
    if (hasAny(norm, "curl", "consulta la api", "prueba la api", "ping servidor")) {
      val port = Regex(":?(\\d{4,5})").find(raw)?.groupValues?.get(1) ?: "8080"
      return AiPlan(
        replyText = "Consultando `/api/status` en el puerto virtual :$port:",
        terminalCommands = listOf("curl :$port/api/status"),
      )
    }

    // Cluster commands
    if (hasAny(norm, "re-elige lider", "elige lider", "nueva eleccion")) {
      return AiPlan(
        replyText = "Recalculando elección automática de líder en el clúster Bluetooth:",
        terminalCommands = listOf("elect"),
      )
    }
    if (hasAny(norm, "estado del cluster", "quien es el lider", "muestra el cluster", "nodos del cluster") &&
      !norm.contains("como ")
    ) {
      return AiPlan(
        replyText = "Consultando jerarquía y recursos del clúster distribuido:",
        terminalCommands = listOf("cluster"),
      )
    }
    if (hasAny(norm, "nodos bluetooth conectados", "quien esta conectado", "lista pares")) {
      return AiPlan(
        replyText = "Listando enlaces Bluetooth activos:",
        terminalCommands = listOf("peers"),
      )
    }

    // Bots
    if (hasAny(norm, "lista los bots", "ver bots", "muestra los bots")) {
      return AiPlan(
        replyText = "Mostrando bots automatizados configurados:",
        terminalCommands = listOf("bots"),
      )
    }

    return null
  }

  private fun matchKnowledgeTopic(norm: String, ctx: AiLiveContext): AiPlan? {
    val activeRunning = ctx.servers.count { it.status == VirtualServerStatus.RUNNING.name }
    val peersCount = ctx.activePeers.size
    val btReady = ctx.bluetoothAvailability == BluetoothAvailability.READY

    // Overview / full tutorial
    if (hasAny(norm, "ensename a usar", "guia completa", "como funciona la app", "que puedo hacer", "ayuda general", "tutorial")) {
      return AiPlan(
        topicId = "overview",
        replyText =
          buildString {
            appendLine("Guía rápida de BlueChat + BlueNet + BlueServer (100% sin internet):")
            appendLine("1. **Inicio (Chat P2P)**: Busca o espera dispositivos Bluetooth, conecta con cifrado AES-GCM y envía mensajes, notas de voz, fotos o archivos.")
            appendLine("2. **BlueNet (Malla)**: Publica avisos en salas (#general, #sos), navega sitios locales `*.bluenet` y usa BlueSearch.")
            appendLine("3. **Servidor (Clúster & Motores)**: Aloja servidores virtuales por puerto (`:8080`), ejecuta Python/JS/SQLite/ZIP/Bots, usa la Terminal o chatea conmigo (BlueAI).")
            appendLine("4. **Control de la app y teléfono**: Desde la Terminal o aquí puedes controlar vibración, volumen, linterna, Bluetooth, navegación y mensajes.")
            append("\nEstado actual: Bluetooth ${if (btReady) "listo" else "inactivo"}, $peersCount enlace(s), $activeRunning servidor(es) activos.")
          },
        quickPrompts =
          listOf(
            "¿Cómo conecto dos teléfonos sin internet?",
            "¿Cómo creo un servidor virtual?",
            "¿Cómo funciona el servidor distribuido?",
            "¿Qué comandos tiene la Terminal?",
          ),
      )
    }

    // Topic: Connecting two phones over Bluetooth / QR / BLE Radar
    if (hasAny(norm, "conecto", "conectar", "emparejar", "radar", "qr", "bluetooth", "sin internet")) {
      return AiPlan(
        topicId = "connect_bt",
        replyText =
          buildString {
            appendLine("Cómo conectar dos teléfonos por Bluetooth paso a paso:")
            appendLine("1. En ambos teléfonos abre la pestaña **Inicio** y concede los permisos Bluetooth.")
            appendLine("2. **Teléfono A**: Pulsa **Esperar conexión** (lo hace visible 180s en RFCOMM + Radar BLE).")
            appendLine("3. **Teléfono B**: Pulsa **Buscar dispositivos** (o usa **Conectar al más cercano** en el Radar BLE) y toca el nombre del Teléfono A.")
            appendLine("4. **Atajo rápido**: En **Perfil** puedes mostrar tu **Código QR** para que el otro teléfono lo escanee y verifique tu identidad ECDSA automáticamente.")
            append("\nTip: ¿Quieres que inicie la búsqueda o espera ahora mismo?")
          },
        quickPrompts =
          listOf(
            "Busca dispositivos Bluetooth",
            "Espera conexiones Bluetooth",
            "Ve a Perfil",
          ),
      )
    }

    // Topic: Virtual Servers & Preview
    if (hasAny(norm, "servidor virtual", "alojar", "puerto", "vista previa", "pagina web", "api", "html")) {
      return AiPlan(
        topicId = "servers",
        replyText =
          buildString {
            appendLine("Cómo crear y ver servidores virtuales sin internet:")
            appendLine("1. Ve a **Servidor → Servidores** y pulsa **Nuevo proyecto** (Web HTML/JS, Python, JS API, SQLite o Bot) o **Importar .ZIP**.")
            appendLine("2. Pulsa **Nuevo servidor**, asigna un puerto virtual (ej. `:8081`) y deja activado **Acceso remoto por Bluetooth** si otros teléfonos deben consultarlo.")
            appendLine("3. Pulsa **Ver** para abrir **Vista Previa** (puedes probar la web en vivo, hacer peticiones `GET/POST` a `/api/status` o `/api/sqlite`, o consultar el servidor de otro nodo conectado por Bluetooth).")
            append("\nActualmente tienes $activeRunning servidor(es) corriendo.")
          },
        quickPrompts =
          listOf(
            "Lista los servidores",
            "Consulta la API del servidor 8080",
            "Ve a Vista Previa",
          ),
      )
    }

    // Topic: Terminal & Device/App control
    if (hasAny(norm, "terminal", "comandos", "controlar el telefono", "controlar la app")) {
      return AiPlan(
        topicId = "terminal",
        replyText =
          buildString {
            appendLine("Guía de comandos de la Terminal (también puedo ejecutarlos por ti):")
            appendLine("• **Archivos**: `ls`, `cd`, `pwd`, `mkdir`, `touch`, `cat`, `write`, `rm`, `cp`, `mv`, `grep`, `zip`, `unzip`.")
            appendLine("• **Motores**: `python archivo.py`, `js archivo.js`, `sqlite \"SELECT ...\"`, `tables`.")
            appendLine("• **Servidores y Clúster**: `servers`, `start 8080`, `stop 8080`, `curl :8080/api/status`, `bots`, `peers`, `cluster`, `elect`, `remote <nodo> <cmd>`.")
            appendLine("• **Teléfono**: `sysinfo`, `battery`, `storage`, `vibrate 300`, `volume up|down|mute|media 8`, `flashlight on|off`, `clipboard read|copy`, `tts \"texto\"`, `notify \"Título\" \"Msg\"`.")
            append("• **Control de la App**: `app status`, `app nav <pestaña>`, `app bt scan|wait|connect|disconnect`, `app chat <contacto> \"hola\"`, `app sos \"msg\"`, `app sync`.")
          },
        quickPrompts =
          listOf(
            "Estado de la app y servidores",
            "Muestra batería, RAM y espacio del teléfono",
            "Ve a Terminal",
          ),
      )
    }

    // Topic: Runner, Python, JS, SQLite, ZIP, Bots
    if (hasAny(norm, "bot", "bots", "python", "javascript", "sqlite", "zip", "ejecutor")) {
      return AiPlan(
        topicId = "runner_bots",
        replyText =
          buildString {
            appendLine("Cómo usar el Ejecutor y los Bots automatizados:")
            appendLine("1. Abre **Servidor → Ejecutor** y selecciona un proyecto arriba.")
            appendLine("2. Toca un archivo (o **+ Archivo**) para editar código Python, JS o SQL y pulsa **Guardar y ejecutar**.")
            appendLine("   • En Python tienes `math`, `json`, `sqlite3`, `fs` y `bluenet` (`bluenet.reply(...)`).")
            appendLine("   • En JS tienes `BlueServer.sqlite(sql)`, `BlueServer.api(...)`, `BlueServer.readFile(...)` y `BlueServer.sendMessage(...)`.")
            appendLine("3. Para automatizar respuestas o tareas, pulsa **Nuevo Bot** y elige disparador: *Al recibir chat Bluetooth*, *Al recibir petición API* o *Cada N segundos*.")
          },
        quickPrompts =
          listOf(
            "Crea un script Python hola.py y ejecútalo",
            "Lista los bots",
            "Muestra las tablas SQLite",
          ),
      )
    }

    // Topic: Distributed Cluster & Leader Failover
    if (hasAny(norm, "cluster", "distribuido", "lider", "jerarquia", "relevo", "desconecta", "coordinador")) {
      return AiPlan(
        topicId = "cluster",
        replyText =
          buildString {
            appendLine("Cómo funciona el Servidor Principal Distribuido:")
            appendLine("• Ningún teléfono es indispensable ni permanente: todos envían su estado real cada pocos segundos por Bluetooth (batería, cargador, RAM libre, almacenamiento, puertos activos y latencia RTT).")
            appendLine("• El clúster calcula un puntaje y elige automáticamente al **Coordinador lógico** más capaz; los demás participan como **Servidores** o **Participantes**.")
            appendLine("• Si el coordinador actual se apaga o se desconecta, el siguiente nodo toma el relevo automáticamente.")
            appendLine("• En **Servidor → Clúster** puedes ver los recursos de todos los nodos, transferir el liderazgo manualmente (**Hacer líder**), replicar proyectos ZIP o delegar cálculos Python/JS/SQL al mejor teléfono.")
            append("\nLíder actual: ${ctx.clusterOverview.leaderName.ifBlank { "Este dispositivo" }} (término #${ctx.clusterOverview.leaderTerm}).")
          },
        quickPrompts =
          listOf(
            "Estado del clúster",
            "Re-elige líder",
            "Ve a Clúster",
          ),
      )
    }

    // Topic: BlueNet Mesh, SOS & BlueWeb
    if (hasAny(norm, "bluenet", "malla", "mesh", "sos", "blueweb", "bluesearch", "salas")) {
      return AiPlan(
        topicId = "bluenet",
        replyText =
          "Cómo usar BlueNet (Red Mesh offline):\n" +
            "1. **Publicaciones y Salas**: Publica mensajes que saltan entre teléfonos cercanos por Store-and-Forward sin internet. Usa el botón **SOS** para alertas prioritarias en `#sos` con notificación inmediata.\n" +
            "2. **BlueWeb (`*.bluenet`)**: Crea mini-sitios HTML/CSS/JS offline (puedes incrustar fotos compactas desde galería) visibles en el navegador local.\n" +
            "3. **BlueSearch**: Busca publicaciones, páginas `*.bluenet`, archivos y nodos aunque estén almacenados en otro teléfono conectado.\n" +
            "Actualmente tienes ${ctx.meshPacketsCount} paquetes sincronizados en la malla.",
        quickPrompts =
          listOf(
            "Ve a BlueNet",
            "Sincroniza BlueNet",
          ),
      )
    }

    // Topic: Security, Encryption & Backups
    if (hasAny(norm, "seguridad", "cifrado", "respaldo", "backup", "copia", "sha", "aes", "privacidad")) {
      return AiPlan(
        topicId = "security",
        replyText =
          "Seguridad y Respaldos en BlueChat:\n" +
            "• Cada dispositivo tiene una identidad criptográfica **ECDSA P-256** (`NodeID`) y negocia llaves efímeras **ECDH** + cifrado **AES-256-GCM** con compresión GZIP en cada enlace RFCOMM.\n" +
            "• La app no solicita permiso de `INTERNET`, garantizando aislamiento total de red externa.\n" +
            "• En **Perfil → ⚙️ Ajustes** puedes exportar e importar **Copias de seguridad locales JSON** protegidas con firma **SHA-256** para cambiar de teléfono sin perder contactos ni chats.",
        quickPrompts =
          listOf(
            "Ve a Ajustes",
            "Ve a Perfil",
          ),
      )
    }

    // Topic: Follow-up "explicame mas" / "que sigue"
    if (hasAny(norm, "mas detalle", "explicame mas", "siguiente paso", "como empiezo")) {
      return when (lastTopicId) {
        "servers" ->
          AiPlan(
            replyText = "Siguiente paso recomendado: abre **Ejecutor**, elige el proyecto **Portal Local** y edita `app.js` o `index.html`, luego pulsa **Ver** en **Servidores** para probar los cambios al instante.",
            quickPrompts = listOf("Ve a Ejecutor", "Ve a Vista Previa"),
          )
        "connect_bt" ->
          AiPlan(
            replyText = "Una vez conectados en **Inicio**, prueba abrir **Servidor → Clúster** en ambos teléfonos: verás aparecer el puntaje de batería y RAM de cada dispositivo automáticamente.",
            quickPrompts = listOf("Ve a Clúster", "Estado del clúster"),
          )
        else ->
          AiPlan(
            replyText = "Puedes pedirme que realice acciones directas (como crear y correr scripts, abrir pantallas o comprobar el teléfono) o preguntarme sobre cualquier pestaña: Inicio, BlueNet, Servidor, Contactos o Perfil.",
            quickPrompts = listOf("Estado de la app y servidores", "Crea un script Python hola.py y ejecútalo"),
          )
      }
    }

    return null
  }

  private fun normalize(text: String): String {
    val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
  }

  private fun hasAny(norm: String, vararg phrases: String): Boolean =
    phrases.any { norm.contains(it) }

  private fun escapeQuotes(text: String): String = text.replace("\"", "\\\"")
}
