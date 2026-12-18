package com.example.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.bluetooth.BluetoothPermissions
import com.example.security.BlueNetPairingPayload
import com.example.security.QrCodeHelper
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MidnightBackground
import com.example.ui.theme.MidnightOutline
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.MidnightSurfaceHigh
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusDisconnected
import com.example.ui.theme.TextSecondary
import java.util.concurrent.Executors

@Composable
fun QrPairingScannerDialog(
  hasCameraPermission: Boolean,
  onRequestCameraPermission: () -> Unit,
  onPickQrImageFromGallery: () -> Unit,
  onDecodeUri: (rawUri: String, connectImmediately: Boolean) -> Result<BlueNetPairingPayload>,
  onDismiss: () -> Unit,
) {
  var manualCode by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }
  var scannedPayload by remember { mutableStateOf<BlueNetPairingPayload?>(null) }
  var cameraEnabled by remember(hasCameraPermission) { mutableStateOf(hasCameraPermission) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MidnightSurfaceHigh,
    title = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = CyanAccent)
        Text("Verificar nodo por QR")
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        val detected = scannedPayload
        if (detected != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MidnightSurface,
            border = BorderStroke(1.dp, StatusConnected.copy(alpha = 0.6f)),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  Icons.Rounded.VerifiedUser,
                  contentDescription = null,
                  tint = StatusConnected,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = "Identidad criptográfica verificada",
                  style = MaterialTheme.typography.labelLarge,
                  color = StatusConnected,
                )
              }
              Text(detected.displayName, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "NodeID: ${detected.nodeId.take(16)}…",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
              if (detected.bluetoothAddress.isNotBlank()) {
                Text(
                  text = "Dirección BT: ${detected.bluetoothAddress}",
                  style = MaterialTheme.typography.labelSmall,
                  color = ElectricBlueBright,
                )
              }
            }
          }
        } else {
          if (cameraEnabled && BluetoothPermissions.hasCameraPermission(LocalContext.current)) {
            Surface(
              modifier = Modifier.fillMaxWidth().height(210.dp),
              shape = RoundedCornerShape(16.dp),
              color = MidnightBackground,
              border = BorderStroke(1.dp, MidnightOutline),
            ) {
              CameraQrPreview(
                onCodeDetected = { raw ->
                  if (scannedPayload == null) {
                    val parsed = QrCodeHelper.parsePairingUri(raw)
                    if (parsed != null && parsed.isCryptographicallyValid) {
                      scannedPayload = parsed
                      errorText = null
                    } else if (raw.startsWith("bluenet://")) {
                      errorText = "El código QR escaneado tiene firma NodeID inválida."
                    }
                  }
                }
              )
            }
          } else {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(14.dp),
              color = MidnightSurface,
              border = BorderStroke(1.dp, MidnightOutline),
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = "Apunta con la cámara al QR del otro teléfono o elige una captura desde tu galería.",
                  style = MaterialTheme.typography.bodySmall,
                  color = TextSecondary,
                )
                Button(
                  onClick = {
                    cameraEnabled = true
                    onRequestCameraPermission()
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.fillMaxWidth().testTag("qr_request_camera_button"),
                ) {
                  Icon(
                    Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Activar escáner de cámara")
                }
              }
            }
          }

          OutlinedButton(
            onClick = onPickQrImageFromGallery,
            border = BorderStroke(1.dp, ElectricBlueBright),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("qr_pick_gallery_button"),
          ) {
            Icon(
              Icons.Rounded.PhotoLibrary,
              contentDescription = null,
              tint = ElectricBlueBright,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Leer QR desde imagen de galería", color = ElectricBlueBright)
          }

          OutlinedTextField(
            value = manualCode,
            onValueChange = {
              manualCode = it
              errorText = null
            },
            label = { Text("O pegar enlace bluenet://pair…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("qr_manual_uri_input"),
          )

          if (!errorText.isNullOrBlank()) {
            Text(
              text = errorText.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = StatusDisconnected,
            )
          }
        }
      }
    },
    confirmButton = {
      val detected = scannedPayload
      if (detected != null) {
        val rawUri =
          QrCodeHelper.buildPairingUri(
            nodeId = detected.nodeId,
            displayName = detected.displayName,
            publicKeyBase64 = detected.publicKeyBase64,
            bluetoothAddress = detected.bluetoothAddress,
          )
        Button(
          onClick = {
            onDecodeUri(rawUri, detected.bluetoothAddress.isNotBlank())
              .onSuccess { onDismiss() }
              .onFailure { errorText = it.message }
          },
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          modifier = Modifier.testTag("qr_confirm_add_button"),
        ) {
          Text(
            text =
              if (detected.bluetoothAddress.isNotBlank()) "Guardar y conectar"
              else "Guardar nodo",
            color = Color.White,
          )
        }
      } else {
        Button(
          onClick = {
            onDecodeUri(manualCode, false)
              .onSuccess { onDismiss() }
              .onFailure { errorText = it.message ?: "Código inválido" }
          },
          enabled = manualCode.isNotBlank(),
          colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
          modifier = Modifier.testTag("qr_import_manual_button"),
        ) {
          Text("Verificar código", color = Color.White)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cerrar", color = TextSecondary) }
    },
  )
}

@Composable
private fun CameraQrPreview(onCodeDetected: (String) -> Unit) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
  val previewView = remember { PreviewView(context) }

  DisposableEffect(lifecycleOwner) {
    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
    val mainExecutor = ContextCompat.getMainExecutor(context)
    cameraProviderFuture.addListener(
      {
        val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
        val preview =
          Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val analysis =
          ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { imageAnalysis ->
              imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                try {
                  val plane = imageProxy.planes.firstOrNull()
                  if (plane != null) {
                    val buffer = plane.buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    val decoded =
                      QrCodeHelper.decodeQrFromLuminance(
                        yBytes = bytes,
                        width = imageProxy.width,
                        height = imageProxy.height,
                      )
                    if (!decoded.isNullOrBlank()) {
                      mainExecutor.execute { onCodeDetected(decoded) }
                    }
                  }
                } finally {
                  imageProxy.close()
                }
              }
            }
        runCatching {
          cameraProvider.unbindAll()
          cameraProvider.bindToLifecycle(
            lifecycleOwner,
            CameraSelector.DEFAULT_BACK_CAMERA,
            preview,
            analysis,
          )
        }
      },
      mainExecutor,
    )

    onDispose {
      runCatching { cameraProviderFuture.get().unbindAll() }
      analysisExecutor.shutdown()
    }
  }

  Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))) {
    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
  }
}
