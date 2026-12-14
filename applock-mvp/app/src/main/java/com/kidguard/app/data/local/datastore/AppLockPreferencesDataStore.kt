package com.kidguard.app.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppLockPreferencesDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {

    val securityConfigFlow: Flow<SecurityConfig> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val authMethodName = prefs[Keys.AUTH_METHOD] ?: AuthMethod.NONE.name
            val relockPolicyName = prefs[Keys.RELOCK_POLICY] ?: RelockPolicy.IMMEDIATELY.name

            SecurityConfig(
                isOnboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                hasAcceptedAccessibilityDisclosure = prefs[Keys.ACCESSIBILITY_DISCLOSURE_ACCEPTED] ?: false,
                isMasterProtectionEnabled = prefs[Keys.MASTER_PROTECTION_ENABLED] ?: true,
                authMethod = runCatching { AuthMethod.valueOf(authMethodName) }.getOrDefault(AuthMethod.NONE),
                pinLength = (prefs[Keys.PIN_LENGTH] ?: 4).coerceIn(4, 6),
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
                shufflePinPad = prefs[Keys.SHUFFLE_PIN_PAD] ?: false,
                relockPolicy = runCatching { RelockPolicy.valueOf(relockPolicyName) }.getOrDefault(RelockPolicy.IMMEDIATELY),
                relockTimeoutMinutes = (prefs[Keys.RELOCK_TIMEOUT_MINUTES] ?: 1).coerceIn(1, 60),
                strictRecentsProtectionEnabled = prefs[Keys.STRICT_RECENTS_PROTECTION] ?: true,
                blockYoutubeShorts = prefs[Keys.BLOCK_YOUTUBE_SHORTS] ?: false,
                blockFacebookReels = prefs[Keys.BLOCK_FACEBOOK_REELS] ?: false,
                kidModeEnabled = prefs[Keys.KID_MODE_ENABLED] ?: false,
                kidModeBlockTikTok = prefs[Keys.KID_MODE_BLOCK_TIKTOK] ?: true,
                kidModeBlockHarmfulWeb = prefs[Keys.KID_MODE_BLOCK_HARMFUL_WEB] ?: true,
                kidModeBlockShortVideos = prefs[Keys.KID_MODE_BLOCK_SHORT_VIDEOS] ?: true,
                kidModeBlockAppInstalls = prefs[Keys.KID_MODE_BLOCK_APP_INSTALLS] ?: true,
                kidModeLockGames = prefs[Keys.KID_MODE_LOCK_GAMES] ?: true,
                intruderSelfieEnabled = prefs[Keys.INTRUDER_SELFIE_ENABLED] ?: false,
                intruderMaxAttempts = (prefs[Keys.INTRUDER_MAX_ATTEMPTS] ?: 3).coerceIn(1, 10),
                antiUninstallEnabled = prefs[Keys.ANTI_UNINSTALL_ENABLED] ?: false
            )
        }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setAccessibilityDisclosureAccepted(accepted: Boolean) {
        dataStore.edit { it[Keys.ACCESSIBILITY_DISCLOSURE_ACCEPTED] = accepted }
    }

    suspend fun setMasterProtectionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.MASTER_PROTECTION_ENABLED] = enabled }
    }

    suspend fun setAuthMethod(method: AuthMethod, pinLength: Int) {
        dataStore.edit {
            it[Keys.AUTH_METHOD] = method.name
            it[Keys.PIN_LENGTH] = pinLength.coerceIn(4, 6)
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setShufflePinPad(enabled: Boolean) {
        dataStore.edit { it[Keys.SHUFFLE_PIN_PAD] = enabled }
    }

    suspend fun setRelockPolicy(policy: RelockPolicy, timeoutMinutes: Int) {
        dataStore.edit {
            it[Keys.RELOCK_POLICY] = policy.name
            it[Keys.RELOCK_TIMEOUT_MINUTES] = timeoutMinutes.coerceIn(1, 60)
        }
    }

    suspend fun setStrictRecentsProtectionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.STRICT_RECENTS_PROTECTION] = enabled }
    }

    suspend fun setBlockYoutubeShorts(enabled: Boolean) {
        dataStore.edit { it[Keys.BLOCK_YOUTUBE_SHORTS] = enabled }
    }

    suspend fun setBlockFacebookReels(enabled: Boolean) {
        dataStore.edit { it[Keys.BLOCK_FACEBOOK_REELS] = enabled }
    }

    suspend fun setKidModeConfig(
        enabled: Boolean,
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        dataStore.edit {
            it[Keys.KID_MODE_ENABLED] = enabled
            it[Keys.KID_MODE_BLOCK_TIKTOK] = blockTikTok
            it[Keys.KID_MODE_BLOCK_HARMFUL_WEB] = blockHarmfulWeb
            it[Keys.KID_MODE_BLOCK_SHORT_VIDEOS] = blockShortVideos
            it[Keys.KID_MODE_BLOCK_APP_INSTALLS] = blockAppInstalls
            it[Keys.KID_MODE_LOCK_GAMES] = lockGames
        }
    }

    suspend fun setIntruderSelfieConfig(enabled: Boolean, maxAttempts: Int) {
        dataStore.edit {
            it[Keys.INTRUDER_SELFIE_ENABLED] = enabled
            it[Keys.INTRUDER_MAX_ATTEMPTS] = maxAttempts.coerceIn(1, 10)
        }
    }

    suspend fun setAntiUninstallEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ANTI_UNINSTALL_ENABLED] = enabled }
    }

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ACCESSIBILITY_DISCLOSURE_ACCEPTED = booleanPreferencesKey("accessibility_disclosure_accepted")
        val MASTER_PROTECTION_ENABLED = booleanPreferencesKey("master_protection_enabled")
        val AUTH_METHOD = stringPreferencesKey("auth_method")
        val PIN_LENGTH = intPreferencesKey("pin_length")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val SHUFFLE_PIN_PAD = booleanPreferencesKey("shuffle_pin_pad")
        val RELOCK_POLICY = stringPreferencesKey("relock_policy")
        val RELOCK_TIMEOUT_MINUTES = intPreferencesKey("relock_timeout_minutes")
        val STRICT_RECENTS_PROTECTION = booleanPreferencesKey("strict_recents_protection")
        val BLOCK_YOUTUBE_SHORTS = booleanPreferencesKey("block_youtube_shorts")
        val BLOCK_FACEBOOK_REELS = booleanPreferencesKey("block_facebook_reels")
        val KID_MODE_ENABLED = booleanPreferencesKey("kid_mode_enabled")
        val KID_MODE_BLOCK_TIKTOK = booleanPreferencesKey("kid_mode_block_tiktok")
        val KID_MODE_BLOCK_HARMFUL_WEB = booleanPreferencesKey("kid_mode_block_harmful_web")
        val KID_MODE_BLOCK_SHORT_VIDEOS = booleanPreferencesKey("kid_mode_block_short_videos")
        val KID_MODE_BLOCK_APP_INSTALLS = booleanPreferencesKey("kid_mode_block_app_installs")
        val KID_MODE_LOCK_GAMES = booleanPreferencesKey("kid_mode_lock_games")
        val INTRUDER_SELFIE_ENABLED = booleanPreferencesKey("intruder_selfie_enabled")
        val INTRUDER_MAX_ATTEMPTS = intPreferencesKey("intruder_max_attempts")
        val ANTI_UNINSTALL_ENABLED = booleanPreferencesKey("anti_uninstall_enabled")
    }

    companion object {
        const val DATASTORE_FILE_NAME = "vaultguard_settings.preferences_pb"
    }
}
