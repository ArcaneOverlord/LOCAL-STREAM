package com.arcane.localstream.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object KeyCrypto {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "local_stream_master_key_v1"
    private const val PREFS_NAME = "local_stream_keystore_prefs"
    private const val PREF_ENC_MASTER = "enc_master_key"
    private const val GCM_TAG_BITS = 128

    private val rng = SecureRandom()

    fun generateToken(byteLength: Int = 24): String {
        val bytes = ByteArray(byteLength)
        rng.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun generateSaltHex(byteLength: Int = 16): String {
        val salt = ByteArray(byteLength)
        rng.nextBytes(salt)
        return salt.toHex()
    }

    fun hashToken(token: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltHex.hexToBytes())
        digest.update(token.toByteArray(StandardCharsets.UTF_8))
        return digest.digest().toHex()
    }

    /**
     * Constant-time comparison to prevent timing side-channels.
     */
    fun constantTimeEqualsHex(expectedHex: String, candidateHex: String): Boolean {
        val a = expectedHex.lowercase().toByteArray(StandardCharsets.US_ASCII)
        val b = candidateHex.lowercase().toByteArray(StandardCharsets.US_ASCII)
        return MessageDigest.isEqual(a, b)
    }

    fun verifyToken(token: String?, saltHex: String, expectedHashHex: String): Boolean {
        if (token.isNullOrBlank()) return false
        return runCatching {
            val candidateHash = hashToken(token.trim(), saltHex)
            constantTimeEqualsHex(expectedHashHex, candidateHash)
        }.getOrDefault(false)
    }

    /**
     * Retrieves or creates the master API key encrypted inside Android Keystore.
     * Returns null only if Keystore cipher operations fail.
     */
    fun getOrCreateMasterKey(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(PREF_ENC_MASTER, null)
        if (existing != null) {
            return decryptFromKeystore(existing)
        }
        val freshKey = "ls_master_" + generateToken(24)
        val encrypted = encryptWithKeystore(freshKey) ?: return null
        prefs.edit().putString(PREF_ENC_MASTER, encrypted).apply()
        return freshKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encryptWithKeystore(plaintext: String): String? {
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(ct, Base64.NO_WRAP)
            "$ivB64:$ctB64"
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptFromKeystore(payload: String): String? {
        return try {
            val parts = payload.split(':')
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        val clean = trim()
        return ByteArray(clean.length / 2) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }
}
