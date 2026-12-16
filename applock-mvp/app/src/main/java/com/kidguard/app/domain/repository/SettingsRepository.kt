package com.kidguard.app.domain.repository

import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val securityConfigFlow: Flow<SecurityConfig>

    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setAccessibilityDisclosureAccepted(accepted: Boolean)
    suspend fun setMasterProtectionEnabled(enabled: Boolean)
    suspend fun setAuthMethod(method: AuthMethod, pinLength: Int = 4)
    suspend fun setBiometricEnabled(enabled: Boolean)
    suspend fun setShufflePinPad(enabled: Boolean)
    suspend fun setRelockPolicy(policy: RelockPolicy, timeoutMinutes: Int = 1)
    suspend fun setStrictRecentsProtectionEnabled(enabled: Boolean)
    suspend fun setBlockYoutubeShorts(enabled: Boolean)
    suspend fun setBlockFacebookReels(enabled: Boolean)
    suspend fun setKidModeEnabled(enabled: Boolean)
    suspend fun setKidModeTimer(minutes: Int?)
    suspend fun setKidModeOptions(
        blockTikTok: Boolean = true,
        blockHarmfulWeb: Boolean = true,
        blockShortVideos: Boolean = true,
        blockAppInstalls: Boolean = true,
        lockGames: Boolean = true
    )
    suspend fun setIntruderSelfieConfig(enabled: Boolean, maxAttempts: Int = 3)
    suspend fun setAntiUninstallEnabled(enabled: Boolean)
}
