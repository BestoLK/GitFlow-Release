package com.example.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CredentialVault {
  fun saveSecret(key: String, secret: String)

  fun getSecret(key: String): String?

  fun deleteSecret(key: String)

  fun clearAll()
}

/**
 * Encrypts sensitive tokens and API keys using an AES-256-GCM key held inside the Android Keystore
 * hardware/TEE-backed vault, storing only IV + ciphertext in private app SharedPreferences.
 */
class KeystoreCredentialVault(context: Context) : CredentialVault {
  private val prefs =
    context.getSharedPreferences("gitflow_encrypted_vault", Context.MODE_PRIVATE)

  override fun saveSecret(key: String, secret: String) {
    require(key.isNotBlank()) { "Secret key cannot be blank" }
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    val iv = cipher.iv
    val encrypted = cipher.doFinal(secret.toByteArray(StandardCharsets.UTF_8))
    val payload =
      Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
        Base64.encodeToString(encrypted, Base64.NO_WRAP)
    prefs.edit().putString(key, payload).apply()
  }

  override fun getSecret(key: String): String? {
    val payload = prefs.getString(key, null) ?: return null
    val parts = payload.split(":", limit = 2)
    if (parts.size != 2) return null
    return runCatching {
      val iv = Base64.decode(parts[0], Base64.NO_WRAP)
      val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
    }.getOrNull()
  }

  override fun deleteSecret(key: String) {
    prefs.edit().remove(key).apply()
  }

  override fun clearAll() {
    prefs.edit().clear().apply()
  }

  private fun getOrCreateSecretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec =
      KeyGenParameterSpec.Builder(
          KEY_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
    generator.init(spec)
    return generator.generateKey()
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "gitflow_master_aes256_gcm"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    fun redact(value: String?): String {
      if (value.isNullOrBlank()) return "<empty>"
      return if (value.length <= 8) "****" else "${value.take(4)}****${value.takeLast(2)}"
    }
  }
}
