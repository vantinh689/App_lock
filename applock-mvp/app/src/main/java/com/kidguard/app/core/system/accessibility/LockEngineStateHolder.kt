package com.kidguard.app.core.system.accessibility

import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Maintains pre-warmed in-memory snapshots of [SecurityConfig], active [LockedApp] map,
 * and Keystore credential presence so [AppLockAccessibilityService] evaluates foreground launches
 * in O(1) time on the Main thread with zero blocking Room/DataStore/Keystore I/O.
 */
@Singleton
class LockEngineStateHolder @Inject constructor(
    private val lockedAppsRepository: LockedAppsRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val _securityConfig = MutableStateFlow(SecurityConfig())
    val securityConfig: StateFlow<SecurityConfig> = _securityConfig.asStateFlow()

    private val _lockedAppsMap = MutableStateFlow<Map<String, LockedApp>>(emptyMap())
    val lockedAppsMap: StateFlow<Map<String, LockedApp>> = _lockedAppsMap.asStateFlow()

    @Volatile
    private var hasConfiguredCredentialsSnapshot: Boolean = false

    @Volatile
    var isAccessibilityServiceRunning: Boolean = false

    init {
        // Warm EncryptedSharedPreferences / Keystore off the Main thread at startup
        appScope.launch(ioDispatcher) {
            hasConfiguredCredentialsSnapshot = authRepository.isCredentialConfigured()
            authRepository.isCredentialConfiguredFlow.collectLatest { configured ->
                hasConfiguredCredentialsSnapshot = configured
            }
        }
        appScope.launch {
            settingsRepository.securityConfigFlow.collectLatest { config ->
                _securityConfig.value = config
            }
        }
        appScope.launch {
            lockedAppsRepository.activeLockedAppsMapFlow.collectLatest { map ->
                _lockedAppsMap.value = map
            }
        }
    }

    fun getLockedAppSnapshot(packageName: String): LockedApp? = _lockedAppsMap.value[packageName]

    fun getSecurityConfigSnapshot(): SecurityConfig = _securityConfig.value

    fun hasConfiguredCredentials(): Boolean = hasConfiguredCredentialsSnapshot
}
