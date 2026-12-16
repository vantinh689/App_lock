package com.kidguard.app.core.system.accessibility

import com.kidguard.app.core.security.HarmfulWebCatalog
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.core.system.effectiveLock
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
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
    private val scanner: InstalledAppsScanner,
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

    private val serviceRunning = MutableStateFlow(false)
    val accessibilityConnected = serviceRunning.asStateFlow()
    var isAccessibilityServiceRunning: Boolean
        get() = serviceRunning.value
        set(value) { serviceRunning.value = value }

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

    fun getLockedAppSnapshot(packageName: String): LockedApp? {
        val app = scanner.snapshot(packageName)
        return _securityConfig.value.effectiveLock(
            packageName, _lockedAppsMap.value[packageName]?.takeIf { it.isLockedAt(System.currentTimeMillis()) },
            app?.category, app?.appLabel
        )
    }

    fun isWebRuleActive(rule: String): Boolean {
        val config = _securityConfig.value
        if (rule in getEffectiveBlockedLinkRulesSnapshot()) return true
        return config.kidModeEnabled && (
            (config.kidModeBlockShortVideos && rule in HarmfulWebCatalog.SHORT_VIDEO_WEB_RULES) ||
                (config.kidModeBlockHarmfulWeb &&
                    (rule.startsWith("kid-shield: ") || rule in HarmfulWebCatalog.HARMFUL_AND_SIDELOAD_DOMAINS))
            )
    }

    fun getSecurityConfigSnapshot(): SecurityConfig = _securityConfig.value

    fun hasConfiguredCredentials(): Boolean = hasConfiguredCredentialsSnapshot

    /**
     * Returns custom user-blocked domains/URLs combined with automatic web-URL protection
     * for TikTok, YouTube Shorts, and Facebook Reels whenever active.
     */
    fun getEffectiveBlockedLinkRulesSnapshot(): Set<String> {
        val config = _securityConfig.value
        val custom = _customBlockedPatterns.value
        val blockTikTokWeb = config.kidModeEnabled && config.kidModeBlockTikTok
        val blockShorts = config.blockYoutubeShorts || (config.kidModeEnabled && config.kidModeBlockShortVideos)
        val blockReels = config.blockFacebookReels || (config.kidModeEnabled && config.kidModeBlockShortVideos)

        if (!blockTikTokWeb && !blockShorts && !blockReels) {
            return custom
        }
        return buildSet(custom.size + 8) {
            addAll(custom)
            if (blockTikTokWeb) {
                addAll(HarmfulWebCatalog.TIKTOK_WEB_RULES)
            }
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
