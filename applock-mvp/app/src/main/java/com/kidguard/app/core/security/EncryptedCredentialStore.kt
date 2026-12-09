package com.kidguard.app.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.inject.Inject
import javax.inject.Singleton

interface CredentialKeyValueStore {
    fun getString(key: String): String?
    fun getInt(key: String, defaultValue: Int): Int
    fun putSaltedHash(prefix: String, saltedHash: SaltedHash, extraIntKey: String? = null, extraIntValue: Int? = null)
    fun readSaltedHash(prefix: String): SaltedHash?
    fun putString(key: String, value: String)
    fun containsHash(prefix: String): Boolean
}

/**
 * Hardware Keystore-backed EncryptedSharedPreferences wrapper (AES256-SIV keys + AES256-GCM values).
 * Only salted PBKDF2 hashes are persisted here — NEVER plaintext PINs, patterns, or recovery keys.
 */
@Singleton
class KeystoreEncryptedCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context
) : CredentialKeyValueStore {

    private val prefs: SharedPreferences by lazy { createOrRecoverEncryptedPrefs() }

    private fun createOrRecoverEncryptedPrefs(): SharedPreferences {
        return try {
            buildEncryptedPrefs()
        } catch (_: GeneralSecurityException) {
            // Recover safely from OEM Keystore corruption without ever falling back to plaintext
            runCatching {
                context.deleteSharedPreferences(PREFS_FILE_NAME)
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                    keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                }
            }
            buildEncryptedPrefs()
        }
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)

    override fun putSaltedHash(
        prefix: String,
        saltedHash: SaltedHash,
        extraIntKey: String?,
        extraIntValue: Int?
    ) {
        val editor = prefs.edit()
            .putString("${prefix}_hash", saltedHash.hashBase64)
            .putString("${prefix}_salt", saltedHash.saltBase64)
            .putInt("${prefix}_iter", saltedHash.iterations)
        if (extraIntKey != null && extraIntValue != null) {
            editor.putInt(extraIntKey, extraIntValue)
        }
        editor.apply()
    }

    override fun readSaltedHash(prefix: String): SaltedHash? {
        val hash = prefs.getString("${prefix}_hash", null) ?: return null
        val salt = prefs.getString("${prefix}_salt", null) ?: return null
        val iter = prefs.getInt("${prefix}_iter", PasswordHasher.DEFAULT_ITERATIONS)
        return SaltedHash(hashBase64 = hash, saltBase64 = salt, iterations = iter)
    }

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun containsHash(prefix: String): Boolean {
        return !prefs.getString("${prefix}_hash", null).isNullOrBlank() &&
            !prefs.getString("${prefix}_salt", null).isNullOrBlank()
    }

    companion object {
        private const val PREFS_FILE_NAME = "vaultguard_encrypted_credentials"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
