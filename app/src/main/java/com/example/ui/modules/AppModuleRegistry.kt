package com.example.ui.modules

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusWaiting
import com.example.ui.theme.TextSecondary

/**
 * High-level groups for organizing current and future BlueChat tools so adding
 * new features never crowds HomeScreen or the bottom navigation bar.
 */
enum class AppModuleCategory(val labelEs: String, val shortLabel: String) {
  CONNECTIVITY("Conectividad", "Enlaces"),
  OFFLINE_NET("Red Offline", "Red"),
  LAB("Laboratorio", "Lab"),
  SYSTEM("Sistema", "Sistema"),
}

enum class AppModuleId {
  REMOTE_CONTROL,
  BRIDGE,
  BLUENET,
  BLUEWEB,
  SERVER,
  TERMINAL,
  LOCAL_AI,
  CONTACTS,
  PROFILE,
  SETTINGS,
  BLE_RADAR,
}

data class AppModuleSpec(
  val id: AppModuleId,
  val title: String,
  val shortSubtitle: String,
  val category: AppModuleCategory,
  val icon: ImageVector,
  val accentColor: Color,
  val testTag: String,
  val badgeText: String? = null,
  val isActive: Boolean = false,
  val defaultPinned: Boolean = false,
  val canPinToHome: Boolean = true,
  val keywords: List<String> = emptyList(),
)

data class AppModuleSnapshot(
  val activePeerCount: Int = 0,
  val remoteControlActive: Boolean = false,
  val remotePeerName: String = "",
  val bridgeModeLabel: String = "Apagado",
  val bridgePendingRequestsCount: Int = 0,
  val bridgeActiveNodesCount: Int = 0,
  val bleRadarActive: Boolean = false,
  val bleRadarNodesCount: Int = 0,
  val serversCount: Int = 0,
  val contactsCount: Int = 0,
  val meshPostsCount: Int = 0,
  val localAiLoaded: Boolean = false,
)

/**
 * Central extensible registry of BlueChat features.
 * To add a new future tool without saturating the UI:
 *   1. Add an entry in [AppModuleId]
 *   2. Register its [AppModuleSpec] here
 *   3. Wire its click handler in MainActivity
 * It automatically appears in [com.example.ui.screens.ModulesHubScreen] with
 * search, category filtering, live status badges, and optional pinning to Home.
 */
object AppModuleRegistry {

  val defaultPinnedIds: Set<AppModuleId> =
    setOf(AppModuleId.REMOTE_CONTROL, AppModuleId.BRIDGE)

  fun buildModules(snapshot: AppModuleSnapshot): List<AppModuleSpec> {
    val bridgeIsOn = !snapshot.bridgeModeLabel.equals("Apagado", ignoreCase = true)
    val bridgeHasPending = snapshot.bridgePendingRequestsCount > 0
    val bridgeAccent =
      when {
        bridgeHasPending -> StatusWaiting
        bridgeIsOn -> StatusConnected
        else -> CyanAccent
      }

    return listOf(
      AppModuleSpec(
        id = AppModuleId.REMOTE_CONTROL,
        title = "Control Remoto",
        shortSubtitle =
          if (snapshot.remoteControlActive && snapshot.remotePeerName.isNotBlank())
            "Activo • ${snapshot.remotePeerName}"
          else "Pantalla, archivos SAF y cámara",
        category = AppModuleCategory.CONNECTIVITY,
        icon = Icons.Rounded.ScreenShare,
        accentColor = CyanAccent,
        testTag = "home_remote_control_card",
        badgeText = if (snapshot.remoteControlActive) "Activo" else "Abrir",
        isActive = snapshot.remoteControlActive,
        defaultPinned = true,
        keywords = listOf("pantalla", "camara", "saf", "remoto", "bluetooth", "touch"),
      ),
      AppModuleSpec(
        id = AppModuleId.BRIDGE,
        title = "Bluetooth Puente",
        shortSubtitle =
          when {
            bridgeHasPending -> "${snapshot.bridgePendingRequestsCount} solicitud(es)"
            bridgeIsOn -> "${snapshot.bridgeActiveNodesCount} nodo(s) visibles"
            else -> "Red multisalto cifrada E2E"
          },
        category = AppModuleCategory.CONNECTIVITY,
        icon = Icons.Rounded.Hub,
        accentColor = bridgeAccent,
        testTag = "home_bridge_card",
        badgeText = snapshot.bridgeModeLabel,
        isActive = bridgeIsOn || bridgeHasPending,
        defaultPinned = true,
        keywords = listOf("puente", "relay", "multisalto", "mesh", "cifrado", "ecdh"),
      ),
      AppModuleSpec(
        id = AppModuleId.BLE_RADAR,
        title = "Radar BLE",
        shortSubtitle =
          when {
            snapshot.bleRadarNodesCount > 0 -> "${snapshot.bleRadarNodesCount} nodo(s) cerca"
            snapshot.bleRadarActive -> "Escaneando bajo consumo"
            else -> "Proximidad de bajo consumo"
          },
        category = AppModuleCategory.CONNECTIVITY,
        icon = Icons.Rounded.Radar,
        accentColor = CyanAccent,
        testTag = "module_ble_radar",
        badgeText =
          when {
            snapshot.bleRadarNodesCount > 0 -> "${snapshot.bleRadarNodesCount}"
            snapshot.bleRadarActive -> "ON"
            else -> null
          },
        isActive = snapshot.bleRadarActive || snapshot.bleRadarNodesCount > 0,
        keywords = listOf("radar", "ble", "rssi", "proximidad", "cercanos"),
      ),
      AppModuleSpec(
        id = AppModuleId.BLUENET,
        title = "BlueNet Mesh",
        shortSubtitle =
          if (snapshot.activePeerCount > 0) "${snapshot.activePeerCount}/3 enlace(s) • Muro & SOS"
          else "Muro local, salas y SOS",
        category = AppModuleCategory.OFFLINE_NET,
        icon = Icons.Rounded.Hub,
        accentColor = ElectricBlueBright,
        testTag = "module_bluenet",
        badgeText = if (snapshot.meshPostsCount > 0) "${snapshot.meshPostsCount}" else null,
        isActive = snapshot.activePeerCount > 0,
        keywords = listOf("muro", "publicaciones", "sos", "mesh", "nodos", "salas"),
      ),
      AppModuleSpec(
        id = AppModuleId.BLUEWEB,
        title = "BlueWeb",
        shortSubtitle = "Páginas HTML y buscador offline",
        category = AppModuleCategory.OFFLINE_NET,
        icon = Icons.Rounded.Language,
        accentColor = CyanAccent,
        testTag = "module_blueweb",
        keywords = listOf("web", "html", "navegador", "buscador", "offline", "dominios"),
      ),
      AppModuleSpec(
        id = AppModuleId.SERVER,
        title = "BlueServer",
        shortSubtitle =
          if (snapshot.serversCount > 0) "${snapshot.serversCount} servidor(es) local(es)"
          else "APIs locales, ZIP y clúster",
        category = AppModuleCategory.LAB,
        icon = Icons.Rounded.Dns,
        accentColor = ElectricBlueBright,
        testTag = "module_server",
        badgeText = if (snapshot.serversCount > 0) "${snapshot.serversCount}" else null,
        isActive = snapshot.serversCount > 0,
        keywords = listOf("servidor", "api", "cluster", "zip", "proyectos", "bots"),
      ),
      AppModuleSpec(
        id = AppModuleId.TERMINAL,
        title = "Terminal",
        shortSubtitle = "Comandos, Python, JS y SQLite",
        category = AppModuleCategory.LAB,
        icon = Icons.Rounded.Terminal,
        accentColor = StatusConnected,
        testTag = "module_terminal",
        keywords = listOf("terminal", "consola", "python", "js", "sqlite", "shell"),
      ),
      AppModuleSpec(
        id = AppModuleId.LOCAL_AI,
        title = "IA Local",
        shortSubtitle =
          if (snapshot.localAiLoaded) "Modelo local cargado en dispositivo"
          else "Asistente offline y guía de la app",
        category = AppModuleCategory.LAB,
        icon = Icons.Rounded.AutoAwesome,
        accentColor = CyanAccent,
        testTag = "module_local_ai",
        badgeText = if (snapshot.localAiLoaded) "LLM" else "Offline",
        isActive = snapshot.localAiLoaded,
        keywords = listOf("ia", "ai", "asistente", "llm", "guia", "modelo"),
      ),
      AppModuleSpec(
        id = AppModuleId.CONTACTS,
        title = "Contactos & QR",
        shortSubtitle =
          if (snapshot.contactsCount > 0) "${snapshot.contactsCount} guardado(s)"
          else "Libreta y emparejamiento QR",
        category = AppModuleCategory.SYSTEM,
        icon = Icons.Rounded.Contacts,
        accentColor = TextSecondary,
        testTag = "module_contacts",
        keywords = listOf("contactos", "qr", "emparejar", "escanear"),
      ),
      AppModuleSpec(
        id = AppModuleId.PROFILE,
        title = "Perfil",
        shortSubtitle = "Identidad, avatar y clave pública",
        category = AppModuleCategory.SYSTEM,
        icon = Icons.Rounded.Person,
        accentColor = TextSecondary,
        testTag = "module_profile",
        keywords = listOf("perfil", "nombre", "avatar", "clave", "identidad"),
      ),
      AppModuleSpec(
        id = AppModuleId.SETTINGS,
        title = "Ajustes",
        shortSubtitle = "Reconexión, mesh, radar y respaldo",
        category = AppModuleCategory.SYSTEM,
        icon = Icons.Rounded.Settings,
        accentColor = TextSecondary,
        testTag = "module_settings",
        keywords = listOf("ajustes", "configuracion", "respaldo", "backup", "cifrado"),
      ),
    )
  }

  fun filterModules(
    modules: List<AppModuleSpec>,
    category: AppModuleCategory?,
    query: String,
  ): List<AppModuleSpec> {
    val normalized = query.trim().lowercase()
    return modules.filter { spec ->
      val matchesCat = category == null || spec.category == category
      val matchesQuery =
        normalized.isEmpty() ||
          spec.title.lowercase().contains(normalized) ||
          spec.shortSubtitle.lowercase().contains(normalized) ||
          spec.category.labelEs.lowercase().contains(normalized) ||
          spec.keywords.any { it.contains(normalized) }
      matchesCat && matchesQuery
    }
  }
}
