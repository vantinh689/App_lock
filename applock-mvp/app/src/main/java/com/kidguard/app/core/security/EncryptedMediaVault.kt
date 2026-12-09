package com.kidguard.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts and decrypts sensitive binary artifacts (Intruder Selfies) using a hardware-backed
 * Android Keystore AES-256-GCM key inside app-private storage (`filesDir/intruder_vault`).
 *
 * - Files never touch external storage or Android MediaStore.
 * - Associated Authenticated Data (AAD) binds each ciphertext to its target package name.
 */
@Singleton
class EncryptedMediaVault @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val vaultDir: File by lazy {
        File(context.filesDir, VAULT_DIR_NAME).apply {
            if (!exists()) mkdirs()
            val noMedia = File(this, ".nomedia")
            if (!noMedia.exists()) {
                runCatching { noMedia.createNewFile() }
            }
        }
    }

    fun encryptAndSavePhoto(
        rawJpegBytes: ByteArray,
        associatedPackageName: String
    ): File {
        require(rawJpegBytes.isNotEmpty()) { "Photo buffer is empty" }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            cipher.updateAAD(associatedPackageName.toByteArray(Charsets.UTF_8))

            val iv = cipher.iv
            val ciphertext = cipher.doFinal(rawJpegBytes)

            val outFile = File(vaultDir, "intruder_${UUID.randomUUID()}.enc")
            ensureInsideVault(outFile)

            FileOutputStream(outFile).use { fos ->
                fos.write(iv.size)
                fos.write(iv)
                fos.write(ciphertext)
                fos.fd.sync()
            }
            return outFile
        } finally {
            Arrays.fill(rawJpegBytes, 0.toByte())
        }
    }

    fun decryptPhoto(encryptedFilePath: String, associatedPackageName: String): ByteArray {
        val file = File(encryptedFilePath)
        ensureInsideVault(file)
        require(file.exists() && file.isFile) { "Encrypted photo does not exist" }

        val payload = file.readBytes()
        require(payload.size > 1 + GCM_IV_BYTES + (GCM_TAG_BITS / 8)) { "Corrupted encrypted photo" }

        val ivLength = payload[0].toInt() and 0xFF
        require(ivLength in 12..16 && payload.size > 1 + ivLength) { "Invalid GCM IV length" }

        val iv = payload.copyOfRange(1, 1 + ivLength)
        val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(associatedPackageName.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }

    fun deleteEncryptedPhoto(encryptedFilePath: String) {
        val file = File(encryptedFilePath)
        if (isInsideVault(file) && file.exists()) {
            file.delete()
        }
    }

    fun clearVault() {
        vaultDir.listFiles()?.forEach { file ->
            if (file.name != ".nomedia") {
                file.delete()
            }
        }
    }

    private fun ensureInsideVault(file: File) {
        require(isInsideVault(file)) { "Security violation: file path escapes intruder_vault" }
    }

    private fun isInsideVault(file: File): Boolean {
        val vaultCanonical = vaultDir.canonicalPath
        val targetCanonical = file.canonicalPath
        return targetCanonical.startsWith("$vaultCanonical${File.separator}")
    }

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            return existing.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "vaultguard_intruder_media_aes256_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val VAULT_DIR_NAME = "intruder_vault"
    }
}
