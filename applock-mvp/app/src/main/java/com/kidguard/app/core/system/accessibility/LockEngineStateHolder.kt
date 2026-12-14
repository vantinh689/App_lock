package com.kidguard.app.core.system.accessibility

import com.kidguard.app.core.system.SystemProtectionPackages
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.BlockedLinksRepository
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
 * active blocked web link patterns, and Keystore credential presence so
 * [AppLockAccessibilityService] runs with zero blocking I/O on the Main thread.
 */
@Singleton
class LockEngineStateHolder @Inject constructor(
    private val lockedAppsRepository: LockedAppsRepository,
    private val blockedLinksRepository: BlockedLinksRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val _securityConfig = MutableStateFlow(SecurityConfig())
    val securityConfig: StateFlow<SecurityConfig> = _securityConfig.asStateFlow()

    private val _lockedAppsMap = MutableStateFlow<Map<String, LockedApp>>(emptyMap())
    val lockedAppsMap: StateFlow<Map<String, LockedApp>> = _lockedAppsMap.asStateFlow()

    private val _customBlockedPatterns = MutableStateFlow<Set<String>>(emptySet())

    @Volatile
    private var hasConfiguredCredentialsSnapshot: Boolean = false

    @Volatile
    var isAccessibilityServiceRunning: Boolean = false

    init {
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
        appScope.launch {
            blockedLinksRepository.activePatternsFlow.collectLatest { patterns ->
                _customBlockedPatterns.value = patterns
            }
        }
    }

    /**
     * Resolves the effective lock policy for [packageName] in O(1), enforcing Kid Mode's
     * App Store / Package Installer & Short-Video app shields automatically even if
     * a newly installed store/installer isn't explicitly stored in Room yet.
     */
    fun getLockedAppSnapshot(packageName: String): LockedApp? {
        _lockedAppsMap.value[packageName]?.let { return it }

        val config = _securityConfig.value
        if (!config.kidModeEnabled) return null

        if (config.kidModeBlockAppInstalls && packageName in SystemProtectionPackages.KID_MODE_INSTALL_BLOCKERS) {
            return LockedApp(
                packageName = packageName,
                appLabel = packageName,
                isLocked = true,
                fakeCrashEnabled = false,
                category = AppCategory.SYSTEM_CRITICAL
            )
        }

        if (config.kidModeBlockShortVideos && packageName in SystemProtectionPackages.SHORT_VIDEO_APPS) {
            return LockedApp(
                packageName = packageName,
                appLabel = packageName,
                isLocked = true,
                fakeCrashEnabled = false,
                category = AppCategory.SOCIAL_MESSAGING
            )
        }

        return null
    }

    fun getSecurityConfigSnapshot(): SecurityConfig = _securityConfig.value

    fun hasConfiguredCredentials(): Boolean = hasConfiguredCredentialsSnapshot

    /**
     * Returns custom user-blocked domains/URLs combined with automatic web-URL protection
     * for YouTube Shorts (`youtube.com/shorts`) and Facebook Reels (`facebook.com/reel`)
     * whenever their respective short-form toggles or Kid Mode are active.
     */
    fun getEffectiveBlockedLinkRulesSnapshot(): Set<String> {
        val config = _securityConfig.value
        val custom = _customBlockedPatterns.value
        val blockShorts = config.blockYoutubeShorts || (config.kidModeEnabled && config.kidModeBlockShortVideos)
        val blockReels = config.blockFacebookReels || (config.kidModeEnabled && config.kidModeBlockShortVideos)

        if (!blockShorts && !blockReels) {
            return custom
        }
        return buildSet(custom.size + 4) {
            addAll(custom)
            if (blockShorts) {
                add("youtube.com/shorts")
                add("youtu.be/shorts")
            }
            if (blockReels) {
                add("facebook.com/reel")
                add("facebook.com/reels")
            }
        }
    }
}
