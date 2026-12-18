package com.example.security

import android.content.Context
import android.util.Base64
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

class NodeIdentityManager(context: Context) {

  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val keyPair: KeyPair by lazy { loadOrGenerateIdentityKeyPair() }

  val publicKeyBase64: String by lazy {
    Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)
  }

  val nodeId: String by lazy { deriveNodeIdFromPublicKeyBytes(keyPair.public.encoded) }

  val shortFingerprint: String by lazy { formatShortNodeId(nodeId) }

  fun signBytes(payload: ByteArray): String {
    val signature = Signature.getInstance("SHA256withECDSA")
    signature.initSign(keyPair.private)
    signature.update(payload)
    return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
  }

  fun signText(payload: String): String = signBytes(payload.toByteArray(StandardCharsets.UTF_8))

  fun buildHandshakeStatement(
    ecdhPublicKeyBase64: String,
    userName: String,
  ): String = "BLUENET_HELLO|$nodeId|$ecdhPublicKeyBase64|$userName"

  /**
   * Computes an ECDH P-256 shared secret with a remote X.509-encoded EC public key
   * without exposing the device's private key outside NodeIdentityManager.
   */
  fun deriveEcdhSharedSecret(remotePublicKeyBase64: String): ByteArray {
    val remoteBytes = Base64.decode(remotePublicKeyBase64, Base64.NO_WRAP)
    val remotePub =
      KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(remoteBytes))
    val agreement = javax.crypto.KeyAgreement.getInstance("ECDH")
    agreement.init(keyPair.private)
    agreement.doPhase(remotePub, true)
    return agreement.generateSecret()
  }

  private fun loadOrGenerateIdentityKeyPair(): KeyPair {
    val privB64 = prefs.getString(KEY_PRIVATE, null)
    val pubB64 = prefs.getString(KEY_PUBLIC, null)
    if (!privB64.isNullOrBlank() && !pubB64.isNullOrBlank()) {
      val parsed =
        runCatching {
            val kf = KeyFactory.getInstance("EC")
            val priv: PrivateKey =
              kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)))
            val pub: PublicKey =
              kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)))
            KeyPair(pub, priv)
          }
          .getOrNull()
      if (parsed != null) return parsed
    }

    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"))
    val generated = generator.generateKeyPair()
    prefs
      .edit()
      .putString(KEY_PRIVATE, Base64.encodeToString(generated.private.encoded, Base64.NO_WRAP))
      .putString(KEY_PUBLIC, Base64.encodeToString(generated.public.encoded, Base64.NO_WRAP))
      .apply()
    return generated
  }

  companion object {
    private const val PREFS_NAME = "bluenet_identity_prefs"
    private const val KEY_PRIVATE = "ec_identity_private_pkcs8"
    private const val KEY_PUBLIC = "ec_identity_public_x509"

    fun sha256Hex(bytes: ByteArray): String {
      val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
      return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(input: InputStream): String {
      val digest = MessageDigest.getInstance("SHA-256")
      val buffer = ByteArray(16 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
      }
      return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun deriveNodeIdFromPublicKeyBytes(publicKeyBytes: ByteArray): String =
      sha256Hex(publicKeyBytes).take(24)

    fun deriveNodeIdFromPublicKeyBase64(publicKeyBase64: String): String? =
      runCatching {
          val bytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
          deriveNodeIdFromPublicKeyBytes(bytes)
        }
        .getOrNull()

    fun formatShortNodeId(nodeId: String): String {
      val clean = nodeId.uppercase().take(12)
      return if (clean.length >= 12) {
        "BN-${clean.substring(0, 4)}-${clean.substring(4, 8)}-${clean.substring(8, 12)}"
      } else {
        "BN-$clean"
      }
    }

    fun verifySignature(
      publicKeyBase64: String,
      payload: ByteArray,
      signatureBase64: String,
    ): Boolean {
      if (publicKeyBase64.isBlank() || signatureBase64.isBlank()) return false
      return runCatching {
          val pubBytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
          val sigBytes = Base64.decode(signatureBase64, Base64.NO_WRAP)
          val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
          val verifier = Signature.getInstance("SHA256withECDSA")
          verifier.initVerify(pubKey)
          verifier.update(payload)
          verifier.verify(sigBytes)
        }
        .getOrDefault(false)
    }

    fun verifyHandshake(
      claimedNodeId: String,
      identityPublicKeyBase64: String,
      ecdhPublicKeyBase64: String,
      userName: String,
      signatureBase64: String,
    ): Boolean {
      val derived = deriveNodeIdFromPublicKeyBase64(identityPublicKeyBase64) ?: return false
      if (!derived.equals(claimedNodeId, ignoreCase = true)) return false
      val statement = "BLUENET_HELLO|$claimedNodeId|$ecdhPublicKeyBase64|$userName"
      return verifySignature(
        publicKeyBase64 = identityPublicKeyBase64,
        payload = statement.toByteArray(StandardCharsets.UTF_8),
        signatureBase64 = signatureBase64,
      )
    }
  }
}
