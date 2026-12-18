package com.example.remotecontrol

enum class RemoteCapability(val wireName: String, val label: String, val description: String) {
  SCREEN(
    wireName = "SCREEN",
    label = "Pantalla en vivo",
    description = "Transmitir la pantalla mediante MediaProjection con escala adaptativa",
  ),
  INPUT(
    wireName = "INPUT",
    label = "Control in-app",
    description = "Puntero visual, navegación interna, terminal y acciones compatibles sin AccessibilityService",
  ),
  FILES(
    wireName = "FILES",
    label = "Archivos SAF",
    description = "Explorar carpeta autorizada y transferir archivos con verificación SHA-256",
  ),
  CAMERA(
    wireName = "CAMERA",
    label = "Cámara remota",
    description = "Capturar fotografías bajo autorización con aviso visible en primer plano",
  ),
  DEVICE_INFO(
    wireName = "DEVICE_INFO",
    label = "Info del dispositivo",
    description = "Compartir batería, carga, modelo, Android y estado de conexión",
  );

  companion object {
    fun fromWire(value: String): RemoteCapability? =
      entries.firstOrNull { it.wireName.equals(value.trim(), ignoreCase = true) }
  }
}

enum class RemoteRole(val label: String) {
  NONE("Sin sesión remota"),
  CONTROLLER("Controlador"),
  CONTROLLED("Dispositivo compartido"),
  BIDIRECTIONAL("Bidireccional"),
}

enum class RemoteSubTab(val label: String) {
  SESSION("Sesión"),
  SCREEN_CONTROL("Pantalla"),
  FILES("Archivos"),
  CAMERA("Cámara"),
  DEVICE_INFO("Equipo"),
}

enum class RemoteSafDuplicatePolicy(val wireName: String, val label: String) {
  RENAME("RENAME", "Renombrar (1)"),
  OVERWRITE("OVERWRITE", "Sobrescribir"),
  SKIP("SKIP", "Omitir duplicado"),
}

data class AdaptiveQualityProfile(
  val maxShortSidePx: Int,
  val jpegQuality: Int,
  val targetFps: Int,
  val modeLabel: String,
) {
  companion object {
    val HIGH = AdaptiveQualityProfile(maxShortSidePx = 480, jpegQuality = 60, targetFps = 6, modeLabel = "Fluido (480p)")
    val BALANCED = AdaptiveQualityProfile(maxShortSidePx = 360, jpegQuality = 48, targetFps = 4, modeLabel = "Equilibrado (360p)")
    val LOW_BANDWIDTH = AdaptiveQualityProfile(maxShortSidePx = 240, jpegQuality = 35, targetFps = 2, modeLabel = "Ahorro Bluetooth (240p)")
    val ULTRA_CONSERVATIVE = AdaptiveQualityProfile(maxShortSidePx = 180, jpegQuality = 28, targetFps = 1, modeLabel = "Mínimo latencia (180p)")

    fun selectForChannel(rttMs: Long?, pendingLowFrames: Int): AdaptiveQualityProfile {
      val latency = rttMs ?: 90L
      return when {
        pendingLowFrames >= 2 || latency > 320L -> ULTRA_CONSERVATIVE
        pendingLowFrames == 1 || latency > 170L -> LOW_BANDWIDTH
        latency > 85L -> BALANCED
        else -> HIGH
      }
    }
  }
}

data class RemoteDeviceInfoFieldPolicy(
  val shareBattery: Boolean = true,
  val shareHardwareModel: Boolean = true,
  val shareAndroidVersion: Boolean = true,
  val shareBluetoothDetails: Boolean = true,
  val shareDeviceName: Boolean = true,
  val shareSessionStatus: Boolean = true,
)

data class RemoteDeviceInfoSnapshot(
  val deviceName: String = "",
  val batteryPercent: Int? = null,
  val isCharging: Boolean? = null,
  val manufacturer: String? = null,
  val model: String? = null,
  val androidVersion: String? = null,
  val sdkInt: Int? = null,
  val bluetoothState: String? = null,
  val sessionStatus: String? = null,
  val updatedAtMs: Long = 0L,
)

data class RemoteSafEntry(
  val name: String,
  val relativePath: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val mimeType: String,
  val lastModifiedMs: Long,
)

data class RemoteCameraState(
  val availableCameras: List<String> = emptyList(),
  val selectedLens: String = "BACK",
  val isSharingLocally: Boolean = false,
  val lastPhotoBase64: String? = null,
  val lastPhotoSavedName: String = "",
  val lastCaptureWidth: Int = 0,
  val lastCaptureHeight: Int = 0,
  val lastError: String? = null,
  val isForegroundVisible: Boolean = true,
)

data class RemotePointerVisual(
  val xNorm: Float,
  val yNorm: Float,
  val actionType: String,
  val label: String,
  val timestampMs: Long,
)

data class PendingIncomingRemoteRequest(
  val requestId: String,
  val sessionId: String,
  val peerAddress: String,
  val peerName: String,
  val desiredRemoteRole: RemoteRole,
  val requestedCapabilities: Set<RemoteCapability>,
)

data class RemoteAuditEntry(
  val timestampMs: Long,
  val category: String,
  val message: String,
  val isError: Boolean = false,
)

data class RemoteControlUiState(
  val selectedSubTab: RemoteSubTab = RemoteSubTab.SESSION,
  val sessionId: String? = null,
  val targetPeerAddress: String? = null,
  val targetPeerName: String = "",
  val localRole: RemoteRole = RemoteRole.NONE,
  val isPeerConnected: Boolean = false,
  val isLinkEncrypted: Boolean = false,
  val linkRttMs: Long? = null,
  val linkRssi: Int? = null,
  val requestedCapabilities: Set<RemoteCapability> = setOf(
    RemoteCapability.SCREEN,
    RemoteCapability.INPUT,
    RemoteCapability.DEVICE_INFO,
  ),
  val grantedByRemote: Set<RemoteCapability> = emptySet(),
  val grantedToRemote: Set<RemoteCapability> = emptySet(),
  val pendingIncomingRequest: PendingIncomingRemoteRequest? = null,
  val isRequestPending: Boolean = false,
  val statusMessage: String = "Selecciona un teléfono conectado por Bluetooth para iniciar Control Remoto.",
  val isSharingLocalScreen: Boolean = false,
  val isViewingRemoteScreen: Boolean = false,
  val remoteScreenJpegBytes: ByteArray? = null,
  val remoteScreenWidth: Int = 0,
  val remoteScreenHeight: Int = 0,
  val remoteScreenFps: Int = 0,
  val remoteScreenQuality: Int = 0,
  val remoteScreenCodec: String = "MediaProjection + JPEG adaptativo",
  val localStreamProfile: AdaptiveQualityProfile = AdaptiveQualityProfile.BALANCED,
  val droppedScreenFrames: Int = 0,
  val lastInputFeedback: String? = null,
  val localPointerVisual: RemotePointerVisual? = null,
  val localAuthorizedSafName: String? = null,
  val localSafEntries: List<RemoteSafEntry> = emptyList(),
  val remoteSafRootName: String? = null,
  val remoteSafPath: String = "",
  val remoteSafEntries: List<RemoteSafEntry> = emptyList(),
  val safDuplicatePolicy: RemoteSafDuplicatePolicy = RemoteSafDuplicatePolicy.RENAME,
  val safError: String? = null,
  val cameraState: RemoteCameraState = RemoteCameraState(),
  val deviceInfoPolicy: RemoteDeviceInfoFieldPolicy = RemoteDeviceInfoFieldPolicy(),
  val remoteDeviceInfo: RemoteDeviceInfoSnapshot? = null,
  val auditLog: List<RemoteAuditEntry> = emptyList(),
)
