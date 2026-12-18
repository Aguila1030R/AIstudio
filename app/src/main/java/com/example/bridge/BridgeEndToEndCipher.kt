package com.example.bridge

import android.util.Base64
import com.example.security.NodeIdentityManager
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-end encryption for multi-hop Bluetooth Puente packets.
 *
 * Uses an ephemeral EC P-256 keypair combined with the recipient's permanent EC P-256 public key
 * via ECDH + SHA-256 KDF + AES-256-GCM. Intermediate relays can only inspect routing headers
 * (sender/recipient nodeIds, messageId, expiry, routePath, visitedNodeIds) and cannot decrypt
 * the payload or alter signed fields.
 */
object BridgeEndToEndCipher {

  private const val GCM_IV_BYTES = 12
  private const val GCM_TAG_BITS = 128
  private val secureRandom = SecureRandom()

  data class SealedPayload(
    val ephemeralPubKeyBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val signatureBase64: String,
  )

  fun buildProtectedStatement(
    messageId: String,
    senderNodeId: String,
    recipientNodeId: String,
    ephemeralPubKeyBase64: String,
    ivBase64: String,
    ciphertextBase64: String,
    createdAt: Long,
    expiresAt: Long,
    isAck: Boolean,
    ackForMessageId: String,
  ): String =
    "BR_E2E_V1|$messageId|$senderNodeId|$recipientNodeId|$ephemeralPubKeyBase64|$ivBase64|$ciphertextBase64|$createdAt|$expiresAt|$isAck|$ackForMessageId"

  fun sealPayload(
    messageId: String,
    senderNodeId: String,
    recipientNodeId: String,
    recipientPublicKeyBase64: String,
    plaintext: String,
    createdAt: Long,
    expiresAt: Long,
    isAck: Boolean = false,
    ackForMessageId: String = "",
    signBytes: (ByteArray) -> String,
  ): SealedPayload {
    require(recipientPublicKeyBase64.isNotBlank()) {
      "No se conoce la clave pública del destinatario."
    }

    val recipientPubBytes = Base64.decode(recipientPublicKeyBase64, Base64.NO_WRAP)
    val recipientPubKey =
      KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(recipientPubBytes))

    val ephGenerator = KeyPairGenerator.getInstance("EC")
    ephGenerator.initialize(ECGenParameterSpec("secp256r1"))
    val ephPair = ephGenerator.generateKeyPair()
    val ephPubB64 = Base64.encodeToString(ephPair.public.encoded, Base64.NO_WRAP)

    val agreement = KeyAgreement.getInstance("ECDH")
    agreement.init(ephPair.private)
    agreement.doPhase(recipientPubKey, true)
    val sharedSecret = agreement.generateSecret()

    val aesKey = deriveAesKey(sharedSecret, messageId, senderNodeId, recipientNodeId)
    val iv = ByteArray(GCM_IV_BYTES)
    secureRandom.nextBytes(iv)
    val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)

    val aad =
      buildAad(messageId, senderNodeId, recipientNodeId, createdAt, expiresAt, isAck, ackForMessageId)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(aad)
    val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
    val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)

    val statement =
      buildProtectedStatement(
        messageId = messageId,
        senderNodeId = senderNodeId,
        recipientNodeId = recipientNodeId,
        ephemeralPubKeyBase64 = ephPubB64,
        ivBase64 = ivB64,
        ciphertextBase64 = ctB64,
        createdAt = createdAt,
        expiresAt = expiresAt,
        isAck = isAck,
        ackForMessageId = ackForMessageId,
      )
    val signature = signBytes(statement.toByteArray(StandardCharsets.UTF_8))

    return SealedPayload(
      ephemeralPubKeyBase64 = ephPubB64,
      ivBase64 = ivB64,
      ciphertextBase64 = ctB64,
      signatureBase64 = signature,
    )
  }

  fun verifyProtectedFields(
    messageId: String,
    senderNodeId: String,
    senderPublicKeyBase64: String,
    recipientNodeId: String,
    ephemeralPubKeyBase64: String,
    ivBase64: String,
    ciphertextBase64: String,
    createdAt: Long,
    expiresAt: Long,
    isAck: Boolean,
    ackForMessageId: String,
    signatureBase64: String,
  ): Boolean {
    val derivedId =
      NodeIdentityManager.deriveNodeIdFromPublicKeyBase64(senderPublicKeyBase64) ?: return false
    if (!derivedId.equals(senderNodeId, ignoreCase = true)) return false
    val statement =
      buildProtectedStatement(
        messageId = messageId,
        senderNodeId = senderNodeId,
        recipientNodeId = recipientNodeId,
        ephemeralPubKeyBase64 = ephemeralPubKeyBase64,
        ivBase64 = ivBase64,
        ciphertextBase64 = ciphertextBase64,
        createdAt = createdAt,
        expiresAt = expiresAt,
        isAck = isAck,
        ackForMessageId = ackForMessageId,
      )
    return NodeIdentityManager.verifySignature(
      publicKeyBase64 = senderPublicKeyBase64,
      payload = statement.toByteArray(StandardCharsets.UTF_8),
      signatureBase64 = signatureBase64,
    )
  }

  fun openPayload(
    messageId: String,
    senderNodeId: String,
    senderPublicKeyBase64: String,
    recipientNodeId: String,
    ephemeralPubKeyBase64: String,
    ivBase64: String,
    ciphertextBase64: String,
    createdAt: Long,
    expiresAt: Long,
    isAck: Boolean,
    ackForMessageId: String,
    signatureBase64: String,
    deriveSharedSecret: (ephemeralPubKeyBase64: String) -> ByteArray,
  ): Result<String> = runCatching {
    val validSig =
      verifyProtectedFields(
        messageId = messageId,
        senderNodeId = senderNodeId,
        senderPublicKeyBase64 = senderPublicKeyBase64,
        recipientNodeId = recipientNodeId,
        ephemeralPubKeyBase64 = ephemeralPubKeyBase64,
        ivBase64 = ivBase64,
        ciphertextBase64 = ciphertextBase64,
        createdAt = createdAt,
        expiresAt = expiresAt,
        isAck = isAck,
        ackForMessageId = ackForMessageId,
        signatureBase64 = signatureBase64,
      )
    if (!validSig) {
      throw SecurityException("Firma criptográfica inválida o contenido alterado.")
    }
    val sharedSecret = deriveSharedSecret(ephemeralPubKeyBase64)
    val aesKey = deriveAesKey(sharedSecret, messageId, senderNodeId, recipientNodeId)
    val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
    val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
    val aad =
      buildAad(messageId, senderNodeId, recipientNodeId, createdAt, expiresAt, isAck, ackForMessageId)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(aad)
    String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
  }

  private fun deriveAesKey(
    sharedSecret: ByteArray,
    messageId: String,
    senderNodeId: String,
    recipientNodeId: String,
  ): SecretKeySpec {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(sharedSecret)
    digest.update("BR_KDF|$messageId|$senderNodeId|$recipientNodeId".toByteArray(StandardCharsets.UTF_8))
    return SecretKeySpec(digest.digest(), "AES")
  }

  private fun buildAad(
    messageId: String,
    senderNodeId: String,
    recipientNodeId: String,
    createdAt: Long,
    expiresAt: Long,
    isAck: Boolean,
    ackForMessageId: String,
  ): ByteArray =
    "$messageId|$senderNodeId|$recipientNodeId|$createdAt|$expiresAt|$isAck|$ackForMessageId"
      .toByteArray(StandardCharsets.UTF_8)
}
