package com.kidguard.app.core.security

import java.security.SecureRandom
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates and normalizes high-entropy (~80-bit) offline Recovery Keys formatted as:
 * `VG-XXXX-XXXX-XXXX-XXXX` using an unambiguous Crockford-style character set.
 */
@Singleton
class RecoveryKeyGenerator @Inject constructor() {

    private val secureRandom = SecureRandom()

    fun generateFormattedKey(): String {
        val rawChars = CharArray(RAW_KEY_LENGTH) {
            ALPHABET[secureRandom.nextInt(ALPHABET.length)]
        }
        return buildString(22) {
            append(PREFIX)
            for (i in rawChars.indices) {
                if (i % GROUP_SIZE == 0) append('-')
                append(rawChars[i])
            }
        }
    }

    /**
     * Canonicalizes user-entered recovery key by stripping spaces/hyphens and optional `VG` prefix.
     * Caller MUST wipe the returned [CharArray] after hashing/verification.
     */
    fun normalizeToCharArray(input: String): CharArray {
        val compact = buildString(input.length) {
            for (ch in input.uppercase(Locale.ROOT)) {
                if (ch.isLetterOrDigit()) append(ch)
            }
        }
        val stripped = if (compact.length == RAW_KEY_LENGTH + PREFIX.length && compact.startsWith(PREFIX)) {
            compact.substring(PREFIX.length)
        } else {
            compact
        }
        return stripped.toCharArray()
    }

    companion object {
        private const val PREFIX = "VG"
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        const val RAW_KEY_LENGTH = 16
        private const val GROUP_SIZE = 4
    }
}
