package com.example.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Generates and persists a 256-bit SQLCipher database key wrapped with an Android Keystore AES-GCM key.
 * Falls back cleanly in Robolectric JVM tests where AndroidKeyStore hardware/keystore provider is absent.
 */
object DbKeyManager {
    private const val TAG = "DbKeyManager"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "masaken_db_key_v1"
    private const val PREFS_NAME = "masaken_db_keystore"
    private const val PREF_WRAPPED_KEY = "wrapped_db_key_v1"
    private const val PREF_ROBOLECTRIC_FALLBACK = "robolectric_dev_key_v1"
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_LEN_BYTES = 32

    @Volatile
    private var cachedPassphrase: ByteArray? = null

    @Volatile
    private var lastKeyWasRegenerated: Boolean = false

    fun isRobolectricRuntime(): Boolean =
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    fun getOrCreateDatabasePassphrase(context: Context): ByteArray {
        cachedPassphrase?.let { return it.copyOf() }
        synchronized(this) {
            cachedPassphrase?.let { return it.copyOf() }
            val resolved = if (isRobolectricRuntime()) {
                loadOrCreateJvmFallbackKey(context.applicationContext)
            } else {
                try {
                    loadOrCreateKeystoreWrappedKey(context.applicationContext)
                } catch (e: Exception) {
                    Log.e(TAG, "AndroidKeyStore unavailable; refusing plaintext DB key storage", e)
                    throw IllegalStateException("Hardware/KeyStore key protection is unavailable on this device.", e)
                }
            }
            cachedPassphrase = resolved.copyOf()
            return resolved
        }
    }

    internal fun consumeKeyRegeneratedFlag(): Boolean {
        val flag = lastKeyWasRegenerated
        lastKeyWasRegenerated = false
        return flag
    }

    internal fun clearCachedPassphraseForTest() {
        cachedPassphrase = null
        lastKeyWasRegenerated = false
    }

    private fun loadOrCreateKeystoreWrappedKey(context: Context): ByteArray {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(PREF_ROBOLECTRIC_FALLBACK)) {
            prefs.edit().remove(PREF_ROBOLECTRIC_FALLBACK).apply()
        }
        val existingB64 = prefs.getString(PREF_WRAPPED_KEY, null)
        var hadStoredKey = false
        if (!existingB64.isNullOrBlank()) {
            hadStoredKey = true
            try {
                val blob = Base64.decode(existingB64, Base64.NO_WRAP)
                if (blob.size > GCM_IV_LEN) {
                    val iv = blob.copyOfRange(0, GCM_IV_LEN)
                    val cipherText = blob.copyOfRange(GCM_IV_LEN, blob.size)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrappingKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                    return cipher.doFinal(cipherText)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to unwrap stored DB key; regenerating wrapper", e)
            }
        }

        if (hadStoredKey) {
            lastKeyWasRegenerated = true
        }
        val rawKey = ByteArray(KEY_LEN_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrappingKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(rawKey)
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        prefs.edit()
            .putString(PREF_WRAPPED_KEY, Base64.encodeToString(combined, Base64.NO_WRAP))
            .commit()
        return rawKey
    }

    private fun getOrCreateWrappingKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun loadOrCreateJvmFallbackKey(context: Context): ByteArray {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(PREF_ROBOLECTRIC_FALLBACK, null)
        if (!existing.isNullOrBlank()) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val raw = ByteArray(KEY_LEN_BYTES).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(PREF_ROBOLECTRIC_FALLBACK, Base64.encodeToString(raw, Base64.NO_WRAP))
            .commit()
        return raw
    }
}
