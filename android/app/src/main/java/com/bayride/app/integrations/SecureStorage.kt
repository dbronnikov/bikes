package com.bayride.app.integrations

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore AES-256-GCM encrypted key-value storage backed by SharedPreferences.
 * Equivalent to iOS `KeychainHelper.swift`. Handles Keystore errors gracefully without crashing.
 */
class SecureStorage(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    fun set(key: String, value: String) {
        try {
            val secretKey = getOrCreateKey() ?: return
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val encoded = "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            }"
            prefs.edit().putString(key, encoded).apply()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to encrypt value for key=$key", t)
        }
    }

    fun get(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        val sep = raw.indexOf(':')
        if (sep <= 0 || sep >= raw.lastIndex) {
            delete(key)
            return null
        }
        return try {
            val secretKey = getOrCreateKey() ?: return null
            val iv = Base64.decode(raw.substring(0, sep), Base64.NO_WRAP)
            val ciphertext = Base64.decode(raw.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to decrypt value for key=$key; clearing corrupted entry", t)
            delete(key)
            null
        }
    }

    fun delete(key: String) {
        try {
            prefs.edit().remove(key).apply()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to delete key=$key", t)
        }
    }

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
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
            keyGen.generateKey()
        } catch (t: Throwable) {
            Log.w(TAG, "Android Keystore unavailable", t)
            null
        }
    }

    companion object {
        private const val TAG = "SecureStorage"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "com.bayride.app.secure_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val DEFAULT_PREFS_NAME = "bayride_secure_prefs"
    }
}
