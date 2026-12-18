package com.example.security

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class SessionCipher {

  private val ephemeralKeyPair: KeyPair by lazy {
    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"))
    generator.generateKeyPair()
  }

  private val random = SecureRandom()
  @Volatile private var aesKey: SecretKey? = null

  val localEcdhPublicKeyBase64: String by lazy {
    Base64.encodeToString(ephemeralKeyPair.public.encoded, Base64.NO_WRAP)
  }

  val isReady: Boolean
    get() = aesKey != null

  fun deriveSessionKey(
    remoteEcdhPublicKeyBase64: String,
    localNodeId: String,
    remoteNodeId: String,
  ): Boolean {
    if (remoteEcdhPublicKeyBase64.isBlank()) return false
    return runCatching {
        val remoteKeyBytes = Base64.decode(remoteEcdhPublicKeyBase64, Base64.NO_WRAP)
        val remotePublic =
          KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(remoteKeyBytes))
        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(ephemeralKeyPair.private)
        keyAgreement.doPhase(remotePublic, true)
        val sharedSecret = keyAgreement.generateSecret()

        // Sort NodeIDs lexicographically so both peers derive the exact same 256-bit key
        val orderedIds =
          if (localNodeId <= remoteNodeId) "$localNodeId|$remoteNodeId"
          else "$remoteNodeId|$localNodeId"
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(sharedSecret)
        digest.update(orderedIds.toByteArray(StandardCharsets.UTF_8))
        aesKey = SecretKeySpec(digest.digest(), "AES")
        true
      }
      .getOrDefault(false)
  }

  fun encrypt(plaintext: ByteArray): EncryptedPayload {
    val key = aesKey ?: throw IllegalStateException("Clave de sesión AES-GCM no establecida")
    val iv = ByteArray(GCM_IV_BYTES)
    random.nextBytes(iv)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val ciphertext = cipher.doFinal(plaintext)
    return EncryptedPayload(
      ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
      ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
    )
  }

  fun decrypt(ivBase64: String, ciphertextBase64: String): ByteArray {
    val key = aesKey ?: throw IllegalStateException("Clave de sesión AES-GCM no establecida")
    val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
    val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    return cipher.doFinal(ciphertext)
  }

  data class EncryptedPayload(val ivBase64: String, val ciphertextBase64: String)

  companion object {
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
  }
}
