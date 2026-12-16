package com.kidguard.app.data.repository

import com.kidguard.app.data.local.datastore.AppLockPreferencesDataStore
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationScope appScope: CoroutineScope,
    private val preferencesDataStore: AppLockPreferencesDataStore
) : SettingsRepository {

    override val securityConfigFlow: Flow<SecurityConfig> =
        preferencesDataStore.securityConfigFlow

    override suspend fun setOnboardingCompleted(completed: Boolean) =
        preferencesDataStore.setOnboardingCompleted(completed)

    override suspend fun setAccessibilityDisclosureAccepted(accepted: Boolean) =
        preferencesDataStore.setAccessibilityDisclosureAccepted(accepted)

    override suspend fun setMasterProtectionEnabled(enabled: Boolean) =
        preferencesDataStore.setMasterProtectionEnabled(enabled)

    override suspend fun setAuthMethod(method: AuthMethod, pinLength: Int) =
        preferencesDataStore.setAuthMethod(method, pinLength)

    override suspend fun setBiometricEnabled(enabled: Boolean) =
        preferencesDataStore.setBiometricEnabled(enabled)

    override suspend fun setShufflePinPad(enabled: Boolean) =
        preferencesDataStore.setShufflePinPad(enabled)

    override suspend fun setRelockPolicy(policy: RelockPolicy, timeoutMinutes: Int) =
        preferencesDataStore.setRelockPolicy(policy, timeoutMinutes)

    override suspend fun setStrictRecentsProtectionEnabled(enabled: Boolean) =
        preferencesDataStore.setStrictRecentsProtectionEnabled(enabled)

    override suspend fun setBlockYoutubeShorts(enabled: Boolean) =
        preferencesDataStore.setBlockYoutubeShorts(enabled)

    override suspend fun setBlockFacebookReels(enabled: Boolean) =
        preferencesDataStore.setBlockFacebookReels(enabled)

    init {
        appScope.launch {
            preferencesDataStore.kidModeDeadline.distinctUntilChanged().collectLatest { end ->
                if (end == null) return@collectLatest
                awaitExpiry(end, System::currentTimeMillis)
                preferencesDataStore.expireKidMode(System.currentTimeMillis())
            }
        }
    }

    override suspend fun setKidModeEnabled(enabled: Boolean) =
        preferencesDataStore.setKidModeEnabled(enabled)

    override suspend fun setKidModeTimer(minutes: Int?) =
        preferencesDataStore.setKidModeTimer(minutes)

    override suspend fun setKidModeOptions(
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) = preferencesDataStore.setKidModeOptions(
        blockTikTok = blockTikTok,
        blockHarmfulWeb = blockHarmfulWeb,
        blockShortVideos = blockShortVideos,
        blockAppInstalls = blockAppInstalls,
        lockGames = lockGames
    )

    override suspend fun setIntruderSelfieConfig(enabled: Boolean, maxAttempts: Int) =
        preferencesDataStore.setIntruderSelfieConfig(enabled, maxAttempts)

    override suspend fun setAntiUninstallEnabled(enabled: Boolean) =
        preferencesDataStore.setAntiUninstallEnabled(enabled)
}
