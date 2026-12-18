package com.example.remotecontrol

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Size
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class CameraCaptureResult(
  val success: Boolean,
  val availableCameras: List<String>,
  val activeLens: String,
  val width: Int = 0,
  val height: Int = 0,
  val jpegBytes: ByteArray = ByteArray(0),
  val savedFileName: String = "",
  val errorMessage: String = "",
)

/**
 * Authorized foreground-only Camera2 controller.
 * Respects Android camera privacy restrictions: never operates hidden or in background.
 */
class RemoteCameraController(private val context: Context) {

  @Volatile private var activeCameraDevice: CameraDevice? = null
  @Volatile private var activeSession: CameraCaptureSession? = null
  @Volatile private var activeImageReader: ImageReader? = null
  @Volatile private var cameraThread: HandlerThread? = null
  @Volatile var isAppInForeground: Boolean = true

  fun hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
      PackageManager.PERMISSION_GRANTED

  fun listAvailableLenses(): List<String> {
    val cm = context.getSystemService(CameraManager::class.java) ?: return emptyList()
    return runCatching {
        cm.cameraIdList
          .mapNotNull { id ->
            val facing =
              cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            when (facing) {
              CameraCharacteristics.LENS_FACING_BACK -> "BACK"
              CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
              else -> null
            }
          }
          .distinct()
      }
      .getOrDefault(emptyList())
  }

  private fun findCameraId(lens: String): Pair<String, Size>? {
    val cm = context.getSystemService(CameraManager::class.java) ?: return null
    val desiredFacing =
      if (lens.equals("FRONT", ignoreCase = true)) CameraCharacteristics.LENS_FACING_FRONT
      else CameraCharacteristics.LENS_FACING_BACK

    for (id in cm.cameraIdList) {
      val chars = cm.getCameraCharacteristics(id)
      val facing = chars.get(CameraCharacteristics.LENS_FACING)
      if (facing == desiredFacing) {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        val chosen =
          sizes
            .filter { it.width <= 1280 && it.height <= 960 }
            .maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(640, 480)
        return id to chosen
      }
    }
    return null
  }

  @SuppressLint("MissingPermission")
  suspend fun capturePhoto(preferredLens: String): CameraCaptureResult {
    val available = listAvailableLenses()
    if (!hasCameraPermission()) {
      return CameraCaptureResult(
        success = false,
        availableCameras = available,
        activeLens = preferredLens,
        errorMessage = "El dispositivo remoto no ha concedido el permiso CAMERA.",
      )
    }
    if (!isAppInForeground) {
      return CameraCaptureResult(
        success = false,
        availableCameras = available,
        activeLens = preferredLens,
        errorMessage = "Android impide abrir la cámara en segundo plano. Mantén la app visible en el dispositivo remoto.",
      )
    }

    val chosen = findCameraId(preferredLens)
      ?: findCameraId(available.firstOrNull() ?: "BACK")
      ?: return CameraCaptureResult(
        success = false,
        availableCameras = available,
        activeLens = preferredLens,
        errorMessage = "No hay ninguna cámara física disponible en este dispositivo.",
      )

    val (cameraId, outputSize) = chosen
    val cm = context.getSystemService(CameraManager::class.java)
      ?: return CameraCaptureResult(
        success = false,
        availableCameras = available,
        activeLens = preferredLens,
        errorMessage = "CameraManager no disponible.",
      )

    closeCamera()

    val thread = HandlerThread("BlueRemoteCamera2").apply { start() }
    cameraThread = thread
    val handler = Handler(thread.looper)

    val result =
      withTimeoutOrNull(8_500L) {
        suspendCancellableCoroutine<CameraCaptureResult> { cont ->
          cont.invokeOnCancellation { closeCamera() }
          try {
            val reader =
              ImageReader.newInstance(outputSize.width, outputSize.height, ImageFormat.JPEG, 2)
            activeImageReader = reader

            reader.setOnImageAvailableListener(
              { r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                  val buf = img.planes[0].buffer
                  val rawBytes = ByteArray(buf.remaining())
                  buf.get(rawBytes)
                  val compactBytes = downscaleForBluetooth(rawBytes)
                  val savedName = saveCaptureLocally(compactBytes)
                  val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                  BitmapFactory.decodeByteArray(compactBytes, 0, compactBytes.size, opts)
                  if (cont.isActive) {
                    cont.resume(
                      CameraCaptureResult(
                        success = true,
                        availableCameras = available,
                        activeLens = preferredLens,
                        width = opts.outWidth.takeIf { it > 0 } ?: outputSize.width,
                        height = opts.outHeight.takeIf { it > 0 } ?: outputSize.height,
                        jpegBytes = compactBytes,
                        savedFileName = savedName,
                      )
                    )
                  }
                } catch (e: Throwable) {
                  if (cont.isActive) {
                    cont.resume(
                      CameraCaptureResult(
                        success = false,
                        availableCameras = available,
                        activeLens = preferredLens,
                        errorMessage = e.message ?: "Error leyendo captura de cámara.",
                      )
                    )
                  }
                } finally {
                  img.close()
                  closeCamera()
                }
              },
              handler,
            )

            cm.openCamera(
              cameraId,
              object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                  activeCameraDevice = camera
                  try {
                    @Suppress("DEPRECATION")
                    camera.createCaptureSession(
                      listOf(reader.surface),
                      object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                          activeSession = session
                          try {
                            val req =
                              camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(reader.surface)
                                set(
                                  CaptureRequest.CONTROL_AF_MODE,
                                  CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                                )
                              }
                            session.capture(req.build(), null, handler)
                          } catch (e: Throwable) {
                            closeCamera()
                            if (cont.isActive) {
                              cont.resume(
                                CameraCaptureResult(
                                  success = false,
                                  availableCameras = available,
                                  activeLens = preferredLens,
                                  errorMessage = e.message ?: "Error disparando captura.",
                                )
                              )
                            }
                          }
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {
                          closeCamera()
                          if (cont.isActive) {
                            cont.resume(
                              CameraCaptureResult(
                                success = false,
                                availableCameras = available,
                                activeLens = preferredLens,
                                errorMessage = "No se pudo configurar la sesión de Camera2.",
                              )
                            )
                          }
                        }
                      },
                      handler,
                    )
                  } catch (e: Throwable) {
                    closeCamera()
                    if (cont.isActive) {
                      cont.resume(
                        CameraCaptureResult(
                          success = false,
                          availableCameras = available,
                          activeLens = preferredLens,
                          errorMessage = e.message ?: "Error creando sesión de cámara.",
                        )
                      )
                    }
                  }
                }

                override fun onDisconnected(camera: CameraDevice) {
                  closeCamera()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                  closeCamera()
                  if (cont.isActive) {
                    cont.resume(
                      CameraCaptureResult(
                        success = false,
                        availableCameras = available,
                        activeLens = preferredLens,
                        errorMessage = "Camera2 devolvió error $error.",
                      )
                    )
                  }
                }
              },
              handler,
            )
          } catch (e: Throwable) {
            closeCamera()
            if (cont.isActive) {
              cont.resume(
                CameraCaptureResult(
                  success = false,
                  availableCameras = available,
                  activeLens = preferredLens,
                  errorMessage = e.message ?: "Fallo al abrir cámara.",
                )
              )
            }
          }
        }
      }

    closeCamera()
    return result
      ?: CameraCaptureResult(
        success = false,
        availableCameras = available,
        activeLens = preferredLens,
        errorMessage = "Tiempo agotado al capturar con Camera2.",
      )
  }

  private fun downscaleForBluetooth(rawJpeg: ByteArray): ByteArray {
    val decoded = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return rawJpeg
    val maxSide = 720
    val longest = maxOf(decoded.width, decoded.height)
    val scaled =
      if (longest > maxSide) {
        val ratio = maxSide.toFloat() / longest.toFloat()
        Bitmap.createScaledBitmap(
          decoded,
          (decoded.width * ratio).toInt().coerceAtLeast(160),
          (decoded.height * ratio).toInt().coerceAtLeast(160),
          true,
        ).also { decoded.recycle() }
      } else {
        decoded
      }
    val out = ByteArrayOutputStream()
    var q = 76
    scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
    while (out.size() > 110_000 && q > 30) {
      out.reset()
      q -= 12
      scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
    }
    scaled.recycle()
    return out.toByteArray()
  }

  private fun saveCaptureLocally(bytes: ByteArray): String {
    val dir = File(context.applicationContext.filesDir, "remote_camera").apply { mkdirs() }
    val fileName = "cam_remota_${System.currentTimeMillis() / 1000L}.jpg"
    val file = File(dir, fileName)
    FileOutputStream(file).use { it.write(bytes) }
    return file.name
  }

  fun closeCamera() {
    runCatching { activeSession?.close() }
    activeSession = null
    runCatching { activeCameraDevice?.close() }
    activeCameraDevice = null
    runCatching { activeImageReader?.close() }
    activeImageReader = null
    cameraThread?.quitSafely()
    cameraThread = null
  }

  companion object {
    fun encodeBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    fun decodeBase64(b64: String): ByteArray? =
      if (b64.isBlank()) null else runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
  }
}
