package com.kidguard.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PinSecurityTest {

    @Test
    fun pbkdf2PinRecord_verifiesCorrectPin_andRejectsWrongPin() {
        val record = PinSecurity.createPinRecord("2580")
        assertEquals(PinSecurity.HASH_VERSION_PBKDF2, record.version)
        assertEquals(PinSecurity.PBKDF2_ITERATIONS, record.iterations)
        assertEquals(PinSecurity.SALT_BYTES, Base64.getDecoder().decode(record.saltBase64).size)
        assertEquals(64, record.hashHex.length)

        val ok = PinSecurity.verifyPinWithMigration(
            pin = "2580",
            storedHashHex = record.hashHex,
            storedSaltBase64 = record.saltBase64,
            storedVersion = record.version,
            storedIterations = record.iterations
        )
        assertTrue(ok.matched)
        assertNull(ok.upgradedRecord)

        val wrong = PinSecurity.verifyPinWithMigration(
            pin = "1234",
            storedHashHex = record.hashHex,
            storedSaltBase64 = record.saltBase64,
            storedVersion = record.version,
            storedIterations = record.iterations
        )
        assertFalse(wrong.matched)
        assertNull(wrong.upgradedRecord)
    }

    @Test
    fun createPinRecord_generatesUniqueSaltAndHashForSamePin() {
        val first = PinSecurity.createPinRecord("9999")
        val second = PinSecurity.createPinRecord("9999")

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashHex, second.hashHex)
    }

    @Test
    fun verifyPinWithMigration_upgradesLegacySha256OnValidPin_andLeavesInvalidUntouched() {
        val legacySalt = PinSecurity.generateSalt()
        val legacySaltB64 = Base64.getEncoder().encodeToString(legacySalt)
        val legacyHash = PinSecurity.hashLegacySha256("4321", legacySalt)

        // Wrong PIN against v1 must fail and NOT produce an upgraded record
        val failedAttempt = PinSecurity.verifyPinWithMigration(
            pin = "0000",
            storedHashHex = legacyHash,
            storedSaltBase64 = legacySaltB64,
            storedVersion = PinSecurity.HASH_VERSION_LEGACY_SHA256
        )
        assertFalse(failedAttempt.matched)
        assertNull(failedAttempt.upgradedRecord)

        // Correct PIN against v1 must match AND return an upgraded PBKDF2 v2 record
        val migrated = PinSecurity.verifyPinWithMigration(
            pin = "4321",
            storedHashHex = legacyHash,
            storedSaltBase64 = legacySaltB64,
            storedVersion = PinSecurity.HASH_VERSION_LEGACY_SHA256
        )
        assertTrue(migrated.matched)
        val upgraded = migrated.upgradedRecord
        assertNotNull(upgraded)
        assertEquals(PinSecurity.HASH_VERSION_PBKDF2, upgraded!!.version)
        assertEquals(PinSecurity.PBKDF2_ITERATIONS, upgraded.iterations)
        assertNotEquals(legacyHash, upgraded.hashHex)

        // Upgraded v2 record verifies cleanly without further migration
        val postMigrationVerify = PinSecurity.verifyPinWithMigration(
            pin = "4321",
            storedHashHex = upgraded.hashHex,
            storedSaltBase64 = upgraded.saltBase64,
            storedVersion = upgraded.version,
            storedIterations = upgraded.iterations
        )
        assertTrue(postMigrationVerify.matched)
        assertNull(postMigrationVerify.upgradedRecord)
    }

    @Test
    fun recoveryCode_formatExcludesAmbiguousChars_andVerifiesNormalizedVariants() {
        val formatRegex = Regex("^[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$")
        repeat(200) {
            val code = PinSecurity.generateRecoveryCode()
            assertTrue("Unexpected code format: $code", formatRegex.matches(code))
            assertFalse(code.contains('0'))
            assertFalse(code.contains('O'))
            assertFalse(code.contains('1'))
            assertFalse(code.contains('I'))
        }

        val rawCode = PinSecurity.generateRecoveryCode()
        val record = PinSecurity.createRecoveryRecord(rawCode)

        // Exact format
        assertTrue(
            PinSecurity.verifyRecoveryCode(rawCode, record.hashHex, record.saltBase64, record.iterations)
        )

        // Lowercase + spaces + missing hyphen
        val messyVariant = "  " + rawCode.replace("-", " ").lowercase() + "  "
        assertTrue(
            PinSecurity.verifyRecoveryCode(messyVariant, record.hashHex, record.saltBase64, record.iterations)
        )

        val compactVariant = rawCode.replace("-", "").lowercase()
        assertTrue(
            PinSecurity.verifyRecoveryCode(compactVariant, record.hashHex, record.saltBase64, record.iterations)
        )

        // Wrong code and short input rejected
        assertFalse(
            PinSecurity.verifyRecoveryCode("ABCD-EFGH", record.hashHex, record.saltBase64, record.iterations)
                && PinSecurity.normalizeRecoveryCode(rawCode) != "ABCDEFGH"
        )
        assertFalse(
            PinSecurity.verifyRecoveryCode("ABC", record.hashHex, record.saltBase64, record.iterations)
        )
    }

    @Test
    fun progressiveLockout_escalatesTiers_resistsClockTamper_andSurvivesReboot() {
        var state = PinSecurity.LockoutState()
        val t0Elapsed = 100_000L
        val t0Wall = 1_700_000_000_000L
        val boot1 = 10

        // Attempts 1 & 2: 2 and 1 attempts remaining, no cooldown yet
        val r1 = PinSecurity.recordFailedAttempt(state, t0Elapsed, t0Wall, boot1)
        assertEquals(2, r1.remainingAttempts)
        assertEquals(0, PinSecurity.computeCooldownRemainingSeconds(r1.newState, t0Elapsed, t0Wall, boot1))
        state = r1.newState

        val r2 = PinSecurity.recordFailedAttempt(state, t0Elapsed + 1_000L, t0Wall + 1_000L, boot1)
        assertEquals(1, r2.remainingAttempts)
        state = r2.newState

        // Attempt 3 -> Strike 1: 60s cooldown
        val r3 = PinSecurity.recordFailedAttempt(state, t0Elapsed + 2_000L, t0Wall + 2_000L, boot1)
        assertEquals(0, r3.remainingAttempts)
        assertEquals(60_000L, r3.triggeredCooldownMs)
        state = r3.newState
        assertEquals(
            60,
            PinSecurity.computeCooldownRemainingSeconds(state, t0Elapsed + 2_000L, t0Wall + 2_000L, boot1)
        )

        // Manual system clock tamper (+2 hours wall time) in same boot session must NOT bypass monotonic cooldown
        assertEquals(
            45,
            PinSecurity.computeCooldownRemainingSeconds(
                state,
                nowElapsed = t0Elapsed + 17_000L,
                nowWall = t0Wall + 7_200_000L,
                bootCount = boot1
            )
        )

        // After 60s expires, 3 more failures -> Strike 2: 5 minutes (300s) cooldown
        val t1Elapsed = t0Elapsed + 65_000L
        val t1Wall = t0Wall + 65_000L
        assertEquals(0, PinSecurity.computeCooldownRemainingSeconds(state, t1Elapsed, t1Wall, boot1))

        state = PinSecurity.recordFailedAttempt(state, t1Elapsed, t1Wall, boot1).newState
        state = PinSecurity.recordFailedAttempt(state, t1Elapsed + 1_000L, t1Wall + 1_000L, boot1).newState
        val r6 = PinSecurity.recordFailedAttempt(state, t1Elapsed + 2_000L, t1Wall + 2_000L, boot1)
        assertEquals(0, r6.remainingAttempts)
        assertEquals(300_000L, r6.triggeredCooldownMs)
        state = r6.newState

        // Device reboot (bootCount increments to boot2, nowElapsed resets to 15_000L) -> falls back to wall clock!
        val boot2 = 11
        val postRebootWall = t1Wall + 2_000L + 60_000L // 1 minute into the 5-minute lock
        assertEquals(
            240,
            PinSecurity.computeCooldownRemainingSeconds(
                state,
                nowElapsed = 15_000L,
                nowWall = postRebootWall,
                bootCount = boot2
            )
        )

        // After 5m expires in boot2 (even after uptime surpasses old cooldownStartElapsed!), cooldown reaches 0
        val t2Elapsed = 400_000L
        val t2Wall = t1Wall + 310_000L
        assertEquals(0, PinSecurity.computeCooldownRemainingSeconds(state, t2Elapsed, t2Wall, boot2))

        state = PinSecurity.recordFailedAttempt(state, t2Elapsed, t2Wall, boot2).newState
        state = PinSecurity.recordFailedAttempt(state, t2Elapsed + 1_000L, t2Wall + 1_000L, boot2).newState
        val r9 = PinSecurity.recordFailedAttempt(state, t2Elapsed + 2_000L, t2Wall + 2_000L, boot2)
        assertEquals(0, r9.remainingAttempts)
        assertEquals(900_000L, r9.triggeredCooldownMs)
    }
}
