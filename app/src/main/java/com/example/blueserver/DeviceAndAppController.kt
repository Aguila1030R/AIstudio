package com.example.blueserver

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.R
import com.example.bluetooth.BlueChatNotifications
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppControlHooks(
  val getAppStatusSummary: suspend () -> String,
  val navigateToTarget: (target: String) -> String,
  val bluetoothCommand: suspend (action: String, arg: String?) -> String,
  val sendChatMessage: suspend (target: String, message: String) -> String,
  val listContacts: suspend () -> String,
  val addContact: suspend (address: String, name: String) -> String,
  val publishBlueNetPost: suspend (title: String, body: String, isSos: Boolean) -> String,
  val syncAllNow: suspend () -> String,
  val openBlueWebDomain: (domain: String) -> String,
)

class DeviceAndAppController(context: Context) {
  private val appContext = context.applicationContext

  @Volatile private var torchEnabled = false
  @Volatile private var ttsEngine: TextToSpeech? = null
  @Volatile private var ttsReady = false
  @Volatile private var appHooks: AppControlHooks? = null

  fun attachAppHooks(hooks: AppControlHooks) {
    appHooks = hooks
  }

  suspend fun handleDeviceOrAppCommand(
    cmd: String,
    args: List<String>,
  ): Pair<Int, String>? {
    return when (cmd) {
      "sysinfo", "phoneinfo" -> 0 to buildSysInfoReport()
      "battery" -> 0 to readBatteryReport()
      "storage" -> 0 to readStorageReport()
      "vibrate" -> handleVibrate(args.firstOrNull())
      "volume" -> handleVolume(args)
      "flashlight", "torch" -> handleFlashlight(args.firstOrNull())
      "clipboard" -> withContext(Dispatchers.Main) { handleClipboard(args) }
      "tts", "speak" -> handleTts(args.joinToString(" "))
      "notify" -> handleNotify(args)
      "open-settings" -> handleOpenSettings(args.firstOrNull())
      "app" -> handleAppCommand(args)
      else -> null
    }
  }

  fun readBatteryPair(): Pair<Int, Boolean> {
    return runCatching {
      val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
      val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 80
      val charging =
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
          status == BatteryManager.BATTERY_STATUS_FULL
      pct to charging
    }.getOrDefault(80 to false)
  }

  private fun readBatteryReport(): String {
    val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val (pct, charging) = readBatteryPair()
    val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    val voltMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
    return "Batería: $pct% (${if (charging) "Cargando" else "En descarga"}) | Temp=${tempC}°C | Voltaje=${voltMv}mV"
  }

  private fun readStorageReport(): String {
    val stat = StatFs(appContext.filesDir.absolutePath)
    val freeMb = stat.availableBytes / (1024L * 1024L)
    val totalMb = stat.totalBytes / (1024L * 1024L)
    val serversBytes = dirSize(File(appContext.filesDir, "servers"))
    val transfersBytes = dirSize(File(appContext.filesDir, "transfers"))
    return buildString {
      appendLine("Almacenamiento interno libre: $freeMb MB / $totalMb MB")
      appendLine("• Sandbox BlueServer: ${serversBytes / 1024L} KB")
      append("• Transferencias Bluetooth: ${transfersBytes / 1024L} KB")
    }
  }

  private fun buildSysInfoReport(): String {
    val (pct, charging) = readBatteryPair()
    val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val mi = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(mi)
    val availRamMb = mi.availMem / (1024L * 1024L)
    val totalRamMb = (mi.totalMem / (1024L * 1024L)).coerceAtLeast(availRamMb)
    val stat = StatFs(appContext.filesDir.absolutePath)
    val freeDiskMb = stat.availableBytes / (1024L * 1024L)
    val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val curVol = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
    val maxVol = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15

    return buildString {
      appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
      appendLine("Batería: $pct% (${if (charging) "Cargando" else "Batería"})")
      appendLine("RAM disponible: $availRamMb MB / $totalRamMb MB")
      appendLine("Almacenamiento libre: $freeDiskMb MB")
      appendLine("Volumen multimedia: $curVol / $maxVol")
      append("Linterna: ${if (torchEnabled) "ENCENDIDA" else "APAGADA"}")
    }
  }

  private fun handleVibrate(rawMs: String?): Pair<Int, String> {
    val ms = (rawMs?.toLongOrNull() ?: 250L).coerceIn(50L, 2_000L)
    return runCatching {
      val vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
          vm?.defaultVibrator
        } else {
          @Suppress("DEPRECATION")
          appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
      if (vibrator == null || !vibrator.hasVibrator()) {
        return 1 to "Este dispositivo/emulador no reporta motor de vibración disponible."
      }
      vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
      0 to "Vibración ejecutada durante ${ms}ms."
    }.getOrElse { 1 to "No se pudo activar la vibración: ${it.message}" }
  }

  private fun handleVolume(args: List<String>): Pair<Int, String> {
    val audio =
      appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        ?: return 1 to "AudioManager no disponible."
    val stream = AudioManager.STREAM_MUSIC
    val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
    val sub = args.firstOrNull()?.lowercase() ?: "get"
    return runCatching {
      when (sub) {
        "get", "status" -> {
          val cur = audio.getStreamVolume(stream)
          0 to "Volumen multimedia actual: $cur / $max"
        }
        "up", "subir" -> {
          audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
          0 to "Volumen subido a ${audio.getStreamVolume(stream)} / $max"
        }
        "down", "bajar" -> {
          audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
          0 to "Volumen bajado a ${audio.getStreamVolume(stream)} / $max"
        }
        "mute", "silenciar" -> {
          audio.setStreamVolume(stream, 0, 0)
          0 to "Volumen multimedia silenciado (0 / $max)."
        }
        "media", "set" -> {
          val target = args.getOrNull(1)?.toIntOrNull()?.coerceIn(0, max)
            ?: return 1 to "Uso: volume media <0-$max>"
          audio.setStreamVolume(stream, target, 0)
          0 to "Volumen multimedia fijado en $target / $max."
        }
        else -> {
          val num = sub.toIntOrNull()
          if (num != null) {
            val clamped = num.coerceIn(0, max)
            audio.setStreamVolume(stream, clamped, 0)
            0 to "Volumen multimedia fijado en $clamped / $max."
          } else {
            1 to "Uso: volume [get|up|down|mute|media <0-$max>]"
          }
        }
      }
    }.getOrElse { 1 to "No se pudo ajustar el volumen: ${it.message}" }
  }

  private fun handleFlashlight(action: String?): Pair<Int, String> {
    val cm =
      appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        ?: return 1 to "CameraManager no disponible."
    val cameraId =
      runCatching {
        cm.cameraIdList.firstOrNull { id ->
          val chars = cm.getCameraCharacteristics(id)
          val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
          val facing = chars.get(CameraCharacteristics.LENS_FACING)
          hasFlash && (facing == CameraCharacteristics.LENS_FACING_BACK || facing == null)
        }
      }.getOrNull()
        ?: return 1 to "No se encontró linterna LED disponible en este dispositivo."

    val targetState =
      when (action?.lowercase()) {
        "on", "encender", "1", "true" -> true
        "off", "apagar", "0", "false" -> false
        else -> !torchEnabled
      }
    return runCatching {
      cm.setTorchMode(cameraId, targetState)
      torchEnabled = targetState
      0 to "Linterna ${if (targetState) "ENCENDIDA" else "APAGADA"}."
    }.getOrElse { 1 to "Error al controlar linterna: ${it.message}" }
  }

  private fun handleClipboard(args: List<String>): Pair<Int, String> {
    val cm =
      appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return 1 to "Portapapeles no disponible."
    val sub = args.firstOrNull()?.lowercase() ?: "read"
    return if (sub == "copy" || sub == "set") {
      val text = args.drop(1).joinToString(" ")
      if (text.isBlank()) return 1 to "Uso: clipboard copy <texto>"
      cm.setPrimaryClip(ClipData.newPlainText("BlueServer", text))
      0 to "Texto copiado al portapapeles (${text.length} caracteres)."
    } else {
      val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(appContext)?.toString().orEmpty()
      if (clip.isBlank()) 0 to "(Portapapeles vacío)"
      else 0 to "Portapapeles: $clip"
    }
  }

  private suspend fun handleTts(text: String): Pair<Int, String> {
    val clean = text.trim()
    if (clean.isEmpty()) return 1 to "Uso: tts \"Texto a leer en voz alta\""
    return withContext(Dispatchers.Main) {
      runCatching {
        if (ttsEngine == null) {
          ttsEngine =
            TextToSpeech(appContext) { status ->
              ttsReady = status == TextToSpeech.SUCCESS
              if (ttsReady) {
                ttsEngine?.language = Locale("es", "ES")
                ttsEngine?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "blueserver_tts")
              }
            }
          0 to "Motor de voz offline inicializado; leyendo: \"$clean\""
        } else {
          if (ttsReady) {
            ttsEngine?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "blueserver_tts")
          }
          0 to "Leyendo en voz alta: \"$clean\""
        }
      }.getOrElse { 1 to "No se pudo usar síntesis de voz: ${it.message}" }
    }
  }

  private fun handleNotify(args: List<String>): Pair<Int, String> {
    if (args.isEmpty()) return 1 to "Uso: notify \"Título\" \"Mensaje\""
    val title = if (args.size >= 2) args[0] else "BlueChat Terminal"
    val body = if (args.size >= 2) args.drop(1).joinToString(" ") else args[0]
    if (!BlueChatNotifications.canPostNotifications(appContext)) {
      return 1 to "Permiso POST_NOTIFICATIONS no concedido todavía."
    }
    BlueChatNotifications.ensureChannels(appContext)
    val notif =
      NotificationCompat.Builder(appContext, BlueChatNotifications.CHANNEL_MESSAGES)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(title)
        .setContentText(body)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .build()
    @Suppress("MissingPermission")
    NotificationManagerCompat.from(appContext)
      .notify((System.currentTimeMillis() and 0xFFFF).toInt(), notif)
    return 0 to "Notificación local enviada: '$title'"
  }

  private fun handleOpenSettings(target: String?): Pair<Int, String> {
    val action =
      when (target?.lowercase()) {
        "wifi" -> Settings.ACTION_WIFI_SETTINGS
        "bt", "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        else -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
      }
    val intent =
      Intent(action).apply {
        if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
          data = Uri.fromParts("package", appContext.packageName, null)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return runCatching {
      appContext.startActivity(intent)
      0 to "Abriendo configuración del sistema ($action)."
    }.getOrElse { 1 to "No se pudo abrir la pantalla de ajustes: ${it.message}" }
  }

  private suspend fun handleAppCommand(args: List<String>): Pair<Int, String> {
    val hooks =
      appHooks
        ?: return 1 to "Controlador de interfaz no vinculado todavía (abre la app principal)."
    val sub = args.firstOrNull()?.lowercase() ?: "status"
    val rest = args.drop(1)
    return when (sub) {
      "status" -> 0 to hooks.getAppStatusSummary()
      "nav", "open", "go" -> {
        val dest = rest.firstOrNull()
          ?: return 1 to "Uso: app nav <inicio|mapa|llamar|walkie|todo|puente|quickshare|remoto|bluenet|servidor|contactos|perfil|ajustes|servidores|terminal|ejecutor|preview|cluster|ia>"
        0 to hooks.navigateToTarget(dest)
      }
      "bt" -> {
        val btAction = rest.firstOrNull()
          ?: return 1 to "Uso: app bt <scan|stop-scan|wait|stop-wait|disconnect|connect <dispositivo>>"
        val arg = rest.drop(1).joinToString(" ").ifBlank { null }
        0 to hooks.bluetoothCommand(btAction, arg)
      }
      "chat", "msg", "send" -> {
        if (rest.size < 2) {
          return 1 to "Uso: app chat <nombre_o_mac> \"mensaje\""
        }
        val target = rest[0]
        val msg = rest.drop(1).joinToString(" ")
        0 to hooks.sendChatMessage(target, msg)
      }
      "contacts" -> 0 to hooks.listContacts()
      "contact" -> {
        if (rest.firstOrNull()?.lowercase() == "add" && rest.size >= 3) {
          0 to hooks.addContact(rest[1], rest.drop(2).joinToString(" "))
        } else {
          1 to "Uso: app contact add <MAC> <Nombre>"
        }
      }
      "post" -> {
        if (rest.size < 2) return 1 to "Uso: app post \"Título\" \"Cuerpo\""
        0 to hooks.publishBlueNetPost(rest[0], rest.drop(1).joinToString(" "), false)
      }
      "sos" -> {
        val msg = rest.joinToString(" ")
        if (msg.isBlank()) return 1 to "Uso: app sos \"Mensaje de emergencia\""
        0 to hooks.publishBlueNetPost("ALERTA SOS", msg, true)
      }
      "sync" -> 0 to hooks.syncAllNow()
      "web" -> {
        val domain = rest.firstOrNull() ?: "inicio.bluenet"
        0 to hooks.openBlueWebDomain(domain)
      }
      else -> 1 to "Subcomando 'app $sub' desconocido. Usa: status, nav, bt, chat, contacts, post, sos, sync, web."
    }
  }

  private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }
}
