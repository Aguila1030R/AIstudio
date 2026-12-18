package com.example.security

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter

data class BlueNetPairingPayload(
  val nodeId: String,
  val displayName: String,
  val publicKeyBase64: String,
  val bluetoothAddress: String,
  val isCryptographicallyValid: Boolean,
)

object QrCodeHelper {

  fun buildPairingUri(
    nodeId: String,
    displayName: String,
    publicKeyBase64: String,
    bluetoothAddress: String,
  ): String {
    return Uri.Builder()
      .scheme("bluenet")
      .authority("pair")
      .appendQueryParameter("n", nodeId)
      .appendQueryParameter("name", displayName.take(32))
      .appendQueryParameter("pk", publicKeyBase64)
      .appendQueryParameter("mac", bluetoothAddress)
      .build()
      .toString()
  }

  fun parsePairingUri(raw: String): BlueNetPairingPayload? {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("bluenet://pair")) return null
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
    val nodeId = uri.getQueryParameter("n")?.trim().orEmpty()
    val displayName = uri.getQueryParameter("name")?.trim().orEmpty()
    val publicKey = uri.getQueryParameter("pk")?.trim().orEmpty()
    val mac = uri.getQueryParameter("mac")?.trim().orEmpty()
    if (nodeId.isBlank() || publicKey.isBlank()) return null

    val derivedNodeId =
      runCatching { NodeIdentityManager.deriveNodeIdFromPublicKeyBase64(publicKey).orEmpty() }
        .getOrDefault("")
    val valid = derivedNodeId.isNotBlank() && derivedNodeId == nodeId

    return BlueNetPairingPayload(
      nodeId = nodeId,
      displayName = displayName.ifBlank { "Nodo ${nodeId.take(6)}" },
      publicKeyBase64 = publicKey,
      bluetoothAddress = mac,
      isCryptographicallyValid = valid,
    )
  }

  fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
      val offset = y * width
      for (x in 0 until width) {
        pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
      }
    }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, width, 0, 0, width, height)
    }
  }

  fun generateQrImageBitmap(content: String, sizePx: Int = 512): ImageBitmap =
    generateQrBitmap(content, sizePx).asImageBitmap()

  fun decodeQrFromBitmap(bitmap: Bitmap): String? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val source = RGBLuminanceSource(width, height, pixels)
    val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
    return decodeBinaryBitmap(binaryBitmap)
  }

  fun decodeQrFromLuminance(
    yBytes: ByteArray,
    width: Int,
    height: Int,
  ): String? {
    if (width <= 0 || height <= 0 || yBytes.isEmpty()) return null
    val source =
      PlanarYUVLuminanceSource(
        yBytes,
        width,
        height,
        0,
        0,
        width,
        height,
        false,
      )
    val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
    return decodeBinaryBitmap(binaryBitmap)
  }

  private fun decodeBinaryBitmap(binaryBitmap: BinaryBitmap): String? {
    val reader =
      MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
      }
    return runCatching { reader.decodeWithState(binaryBitmap).text }.getOrNull()
  }
}
