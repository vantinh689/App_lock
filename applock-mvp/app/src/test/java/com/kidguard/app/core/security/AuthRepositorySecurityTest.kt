package com.kidguard.app.core.security

import com.kidguard.app.data.repository.AuthRepositoryImpl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthRepositorySecurityTest {

    private class FakeCredentialStore : CredentialKeyValueStore {
        val rawStrings = mutableMapOf<String, String>()
        val rawInts = mutableMapOf<String, Int>()

        override fun getString(key: String): String? = rawStrings[key]
        override fun getInt(key: String, defaultValue: Int): Int = rawInts[key] ?: defaultValue

        override fun putSaltedHash(
            prefix: String,
            saltedHash: SaltedHash,
            extraIntKey: String?,
            extraIntValue: Int?
        ) {
            rawStrings["${prefix}_hash"] = saltedHash.hashBase64
            rawStrings["${prefix}_salt"] = saltedHash.saltBase64
            rawInts["${prefix}_iter"] = saltedHash.iterations
            if (extraIntKey != null && extraIntValue != null) {
                rawInts[extraIntKey] = extraIntValue
            }
        }

        override fun readSaltedHash(prefix: String): SaltedHash? {
            val hash = rawStrings["${prefix}_hash"] ?: return null
            val salt = rawStrings["${prefix}_salt"] ?: return null
            val iter = rawInts["${prefix}_iter"] ?: PasswordHasher.DEFAULT_ITERATIONS
            return SaltedHash(hash, salt, iter)
        }

        override fun putString(key: String, value: String) {
            rawStrings[key] = value
        }

        override fun containsHash(prefix: String): Boolean {
            return !rawStrings["${prefix}_hash"].isNullOrBlank() &&
                !rawStrings["${prefix}_salt"].isNullOrBlank()
        }
    }

    @Test
    fun `PIN setup validates length, wipes input buffer, and never stores plaintext`() = runTest {
        val store = FakeCredentialStore()
        val repo = AuthRepositoryImpl(
            credentialStore = store,
            passwordHasher = PasswordHasher(),
            recoveryKeyGenerator = RecoveryKeyGenerator(),
            cpuDispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        assertFalse(repo.setupPin("123".toCharArray()).isSuccess)
        assertFalse(repo.setupPin("1234567".toCharArray()).isSuccess)
        assertFalse(repo.setupPin("12a4".toCharArray()).isSuccess)

        val pinBuffer = "739104".toCharArray()
        assertTrue(repo.setupPin(pinBuffer).isSuccess)
        // Input CharArray must be zeroized immediately after setupPin
        assertTrue(pinBuffer.all { it == '\u0000' })
        // Plaintext PIN must never exist in backing store
        assertFalse(store.rawStrings.values.any { it.contains("739104") })
        assertEquals(6, repo.getConfiguredPinLength())

        val verifyBuffer = "739104".toCharArray()
        assertTrue(repo.verifyPin(verifyBuffer))
        assertTrue(verifyBuffer.all { it == '\u0000' })
        assertFalse(repo.verifyPin("739105".toCharArray()))
    }

    @Test
    fun `Pattern setup enforces 4 unique valid dots and verifies accurately`() = runTest {
        val store = FakeCredentialStore()
        val repo = AuthRepositoryImpl(
            credentialStore = store,
            passwordHasher = PasswordHasher(),
            recoveryKeyGenerator = RecoveryKeyGenerator(),
            cpuDispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        assertFalse(repo.setupPattern(listOf(0, 1, 2)).isSuccess)
        assertFalse(repo.setupPattern(listOf(0, 1, 2, 1)).isSuccess)
        assertFalse(repo.setupPattern(listOf(0, 1, 2, 9)).isSuccess)

        assertTrue(repo.setupPattern(listOf(0, 4, 8, 5, 2)).isSuccess)
        assertTrue(repo.verifyPattern(listOf(0, 4, 8, 5, 2)))
        assertFalse(repo.verifyPattern(listOf(0, 4, 8, 5)))
    }

    @Test
    fun `Recovery Key stores only hash and accepts flexible formatting on verification`() = runTest {
        val store = FakeCredentialStore()
        val repo = AuthRepositoryImpl(
            credentialStore = store,
            passwordHasher = PasswordHasher(),
            recoveryKeyGenerator = RecoveryKeyGenerator(),
            cpuDispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        val key = repo.generateAndStoreRecoveryKey()
        assertTrue(key.startsWith("VG-"))
        assertEquals(22, key.length)
        // Raw recovery key must never appear anywhere in storage
        assertFalse(store.rawStrings.values.any { it.contains(key) || it.contains(key.replace("-", "")) })

        assertTrue(repo.verifyRecoveryKey(key))
        assertTrue(repo.verifyRecoveryKey(key.lowercase().replace("-", " ")))
        assertTrue(repo.verifyRecoveryKey(key.removePrefix("VG-")))
        assertFalse(repo.verifyRecoveryKey("VG-AAAA-BBBB-CCCC-DDDD"))
    }
}
