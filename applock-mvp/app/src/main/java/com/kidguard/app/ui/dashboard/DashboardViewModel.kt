package com.kidguard.app.ui.dashboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.core.system.kidModeWebRules
import com.kidguard.app.core.system.kidModeCategory
import com.kidguard.app.core.system.accessibility.AccessibilityPermissionNavigator
import com.kidguard.app.core.system.accessibility.AccessibilityServiceStatusHelper
import com.kidguard.app.core.system.accessibility.LockEngineStateHolder
import com.kidguard.app.core.system.accessibility.UnlockSessionTracker
import com.kidguard.app.core.system.apps.InstalledAppInfo
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.core.system.oem.OemBatteryHelper
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.domain.usecase.ToggleKidModeUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DashboardFilter(val label: String) {
    ALL("All"),
    LOCKED("Locked"),
    GAMES("Games"),
    SUGGESTED("Suggested"),
    SOCIAL("Messaging"),
    FINANCE("Finance"),
    MEDIA("Gallery")
}

enum class HealthIssueType {
    NONE,
    MASTER_PAUSED,
    MISSING_OVERLAY,
    MISSING_ACCESSIBILITY,
    SERVICE_DISCONNECTED,
    OEM_BATTERY_OPTIMIZED
}

internal fun protectionIssue(
    enabled: Boolean,
    overlayGranted: Boolean,
    accessibilityEnabled: Boolean,
    connected: Boolean,
    batteryExempt: Boolean
): HealthIssueType = when {
    !enabled -> HealthIssueType.MASTER_PAUSED
    !overlayGranted -> HealthIssueType.MISSING_OVERLAY
    !accessibilityEnabled -> HealthIssueType.MISSING_ACCESSIBILITY
    !connected -> HealthIssueType.SERVICE_DISCONNECTED
    !batteryExempt -> HealthIssueType.OEM_BATTERY_OPTIMIZED
    else -> HealthIssueType.NONE
}

data class DashboardAppItem(
    val packageName: String,
    val appLabel: String,
    val category: AppCategory,
    val isSuggestedSensitive: Boolean,
    val isCriticalAntiBypass: Boolean,
    val isLocked: Boolean,
    val manuallyLocked: Boolean,
    val lockUntilEpochMillis: Long?,
    val lockedByKidMode: Boolean = false,
    val fakeCrashEnabled: Boolean
)

data class DashboardUiState(
    val isLoadingApps: Boolean = true,
    val searchQuery: String = "",
    val selectedFilter: DashboardFilter = DashboardFilter.ALL,
    val healthIssue: HealthIssueType = HealthIssueType.NONE,
    val statusHeadline: String = "App locking is connected",
    val statusSubtitle: String = "100% Offline • Zero-Delay Protection",
    val statusActionLabel: String? = null,
    val showAccessibilityDisclosureModal: Boolean = false,
    val securityConfig: SecurityConfig = SecurityConfig(),
    val detectedGamesCount: Int = 0,
    val kidModeLockedAppLabels: List<String> = emptyList(),
    val kidModeWebRules: List<String> = emptyList(),
    val lockedCount: Int = 0,
    val suggestedItems: List<DashboardAppItem> = emptyList(),
    val otherItems: List<DashboardAppItem> = emptyList()
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    lockEngine: LockEngineStateHolder,
    private val unlockSessionTracker: UnlockSessionTracker,
    private val installedAppsScanner: InstalledAppsScanner,
    private val lockedAppsRepository: LockedAppsRepository,
    private val settingsRepository: SettingsRepository,
    private val toggleKidModeUseCase: ToggleKidModeUseCase,
    private val accessibilityStatusHelper: AccessibilityServiceStatusHelper,
    private val accessibilityPermissionNavigator: AccessibilityPermissionNavigator,
    private val oemBatteryHelper: OemBatteryHelper
) : ViewModel() {

    private data class LocalViewControls(
        val isLoading: Boolean = true,
        val installedApps: List<InstalledAppInfo> = emptyList(),
        val searchQuery: String = "",
        val filter: DashboardFilter = DashboardFilter.ALL,
        val isOverlayGranted: Boolean = false,
        val isAccessibilityEnabled: Boolean = false,
        val isBatteryIgnored: Boolean = false,
        val oemVendorLabel: String = "Android",
        val showDisclosureModal: Boolean = false
    )

    private val controlsFlow = MutableStateFlow(LocalViewControls())

    val uiState: StateFlow<DashboardUiState> = combine(
        controlsFlow,
        lockedAppsRepository.allTrackedAppsFlow,
        settingsRepository.securityConfigFlow,
        lockEngine.accessibilityConnected
    ) { controls, trackedApps, securityConfig, connected ->
        buildDashboardState(controls, trackedApps, securityConfig, connected)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DashboardUiState()
    )

    init {
        refreshHealthState()
        loadInstalledApps()
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            installedAppsScanner.installedApps.collect { apps ->
                controlsFlow.update { it.copy(isLoading = false, installedApps = apps.values.toList()) }
            }
        }
    }

    fun refreshHealthState() {
        val overlay = Settings.canDrawOverlays(context)
        val accessibility = accessibilityStatusHelper.isServiceEnabledInSettings()
        val oemHealth = oemBatteryHelper.evaluateHealthStatus()
        controlsFlow.update {
            it.copy(
                isOverlayGranted = overlay,
                isAccessibilityEnabled = accessibility,
                isBatteryIgnored = oemHealth.isBatteryOptimizationDisabled,
                oemVendorLabel = oemHealth.vendor.displayName
            )
        }
    }

    fun onSearchQueryChanged(query: String) {
        controlsFlow.update { it.copy(searchQuery = query) }
    }

    fun onFilterSelected(filter: DashboardFilter) {
        controlsFlow.update { it.copy(filter = filter) }
    }

    fun resetAppFilters() {
        controlsFlow.update { it.copy(searchQuery = "", filter = DashboardFilter.ALL) }
    }

    fun toggleAppLock(item: DashboardAppItem, shouldLock: Boolean, durationMinutes: Int? = null) {
        viewModelScope.launch {
            // A saved timeout or screen-off session must not outlive a manual lock change.
            unlockSessionTracker.revokePackageSession(item.packageName)
            lockedAppsRepository.setAppLockState(
                packageName = item.packageName,
                appLabel = item.appLabel,
                isLocked = shouldLock,
                fakeCrashEnabled = item.fakeCrashEnabled,
                category = item.category,
                durationMinutes = durationMinutes
            )
        }
    }

    fun toggleFakeCrash(item: DashboardAppItem, enabled: Boolean) {
        viewModelScope.launch {
            lockedAppsRepository.setFakeCrashEnabled(
                packageName = item.packageName,
                enabled = enabled
            )
        }
    }

    fun resumeMasterProtection() {
        viewModelScope.launch {
            settingsRepository.setMasterProtectionEnabled(true)
        }
    }

    fun setKidModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            toggleKidModeUseCase.setKidModeEnabled(enabled)
        }
    }

    fun setKidModeTimer(minutes: Int?) {
        viewModelScope.launch { toggleKidModeUseCase.setTimer(minutes) }
    }

    fun updateKidModeSubOptions(
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        viewModelScope.launch {
            toggleKidModeUseCase.updateSubOptions(
                blockTikTok = blockTikTok,
                blockHarmfulWeb = blockHarmfulWeb,
                blockShortVideos = blockShortVideos,
                blockAppInstalls = blockAppInstalls,
                lockGames = lockGames
            )
        }
    }

    fun buildOverlayIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBatteryGuardIntent(): Intent {
        return oemBatteryHelper.buildIgnoreBatteryOptimizationsIntent()
    }

    fun onFixAccessibilityClicked(onLaunchIntent: (Intent) -> Unit) {
        viewModelScope.launch {
            if (accessibilityPermissionNavigator.canLaunchAccessibilitySettings()) {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                onLaunchIntent(intent)
            } else {
                controlsFlow.update { it.copy(showDisclosureModal = true) }
            }
        }
    }

    fun dismissDisclosureModal() {
        controlsFlow.update { it.copy(showDisclosureModal = false) }
    }

    fun acceptDisclosureAndOpenSettings(onLaunchIntent: (Intent) -> Unit) {
        viewModelScope.launch {
            controlsFlow.update { it.copy(showDisclosureModal = false) }
            val intent = accessibilityPermissionNavigator.recordDisclosureConsentAndBuildIntent()
            onLaunchIntent(intent)
        }
    }

    suspend fun loadIcon(packageName: String): ImageBitmap? {
        return installedAppsScanner.loadAppIconBitmap(packageName)
    }

    fun getCachedIcon(packageName: String): ImageBitmap? {
        return installedAppsScanner.getCachedIcon(packageName)
    }

    private fun buildDashboardState(
        controls: LocalViewControls,
        trackedApps: List<LockedApp>,
        config: SecurityConfig,
        connected: Boolean
    ): DashboardUiState {
        val trackedMap = trackedApps.associateBy { it.packageName }
        val merged = controls.installedApps.map { app ->
            val record = trackedMap[app.packageName]
            val enforcedByKidMode = config.kidModeCategory(app.packageName, app.category) != null
            DashboardAppItem(
                packageName = app.packageName,
                appLabel = app.appLabel,
                category = app.category,
                isSuggestedSensitive = app.isSuggestedSensitive,
                isCriticalAntiBypass = app.isAutoSuggestedCritical,
                isLocked = (record?.isLocked ?: false) || enforcedByKidMode,
                lockUntilEpochMillis = record?.lockUntilEpochMillis,
                manuallyLocked = record?.isLocked == true,
                lockedByKidMode = enforcedByKidMode,
                fakeCrashEnabled = record?.fakeCrashEnabled ?: false
            )
        }

        val lockedTotal = merged.count { it.isLocked }
        val gamesTotal = merged.count { it.category == AppCategory.GAMES }
        val kidModeAppLabels = merged.filter { it.lockedByKidMode }.map { it.appLabel }
        val kidModeWebRules = config.kidModeWebRules()
        val trimmedQuery = controls.searchQuery.trim()

        val filtered = merged.filter { item ->
            val matchesQuery = trimmedQuery.isEmpty() ||
                item.appLabel.contains(trimmedQuery, ignoreCase = true) ||
                item.packageName.contains(trimmedQuery, ignoreCase = true)
            val matchesTab = when (controls.filter) {
                DashboardFilter.ALL -> true
                DashboardFilter.LOCKED -> item.isLocked
                DashboardFilter.GAMES -> item.category == AppCategory.GAMES
                DashboardFilter.SUGGESTED -> item.isSuggestedSensitive
                DashboardFilter.SOCIAL -> item.category == AppCategory.SOCIAL_MESSAGING
                DashboardFilter.FINANCE -> item.category == AppCategory.FINANCE
                DashboardFilter.MEDIA -> item.category == AppCategory.MEDIA_GALLERY
            }
            matchesQuery && matchesTab
        }

        val (suggestedSection, otherSection) = if (
            controls.filter == DashboardFilter.ALL && trimmedQuery.isEmpty()
        ) {
            filtered.partition { it.isSuggestedSensitive }
        } else {
            emptyList<DashboardAppItem>() to filtered
        }

        val issue = protectionIssue(
            config.isMasterProtectionEnabled, controls.isOverlayGranted,
            controls.isAccessibilityEnabled, connected, controls.isBatteryIgnored
        )

        val relockText = when (config.relockPolicy) {
            RelockPolicy.IMMEDIATELY -> "Instant Re-lock"
            RelockPolicy.ON_SCREEN_OFF -> "Screen-Off Re-lock"
            RelockPolicy.AFTER_TIMEOUT -> "${config.relockTimeoutMinutes}m Timeout Re-lock"
        }

        val (headline, subtitle, actionLabel) = when (issue) {
            HealthIssueType.MASTER_PAUSED -> Triple(
                "VaultGuard Protection Paused",
                "Locked apps are temporarily unguarded until you resume protection.",
                "Resume Protection"
            )

            HealthIssueType.MISSING_OVERLAY -> Triple(
                "Overlay Permission Required",
                "Grant 'Display over other apps' so VaultGuard can block launches.",
                "Grant Overlay Permission"
            )

            HealthIssueType.MISSING_ACCESSIBILITY -> Triple(
                "App locking needs Accessibility",
                "Turn on VaultGuard in Accessibility settings to detect app launches.",
                "Enable Lock Engine"
            )

            HealthIssueType.SERVICE_DISCONNECTED -> Triple(
                "App locking is disconnected",
                "If this persists, turn VaultGuard off and back on in Accessibility settings.",
                "Open Accessibility settings"
            )

            HealthIssueType.OEM_BATTERY_OPTIMIZED -> Triple(
                "${controls.oemVendorLabel} Battery Guard Recommended",
                "Allow background activity to reduce interruptions to app locking.",
                "Fix Battery Optimization"
            )

            HealthIssueType.NONE -> Triple(
                "App locking is connected",
                "$lockedTotal apps selected • $relockText",
                null
            )
        }

        return DashboardUiState(
            isLoadingApps = controls.isLoading,
            searchQuery = controls.searchQuery,
            selectedFilter = controls.filter,
            healthIssue = issue,
            statusHeadline = headline,
            statusSubtitle = subtitle,
            statusActionLabel = actionLabel,
            showAccessibilityDisclosureModal = controls.showDisclosureModal,
            securityConfig = config,
            detectedGamesCount = gamesTotal,
            kidModeLockedAppLabels = kidModeAppLabels,
            kidModeWebRules = kidModeWebRules,
            lockedCount = lockedTotal,
            suggestedItems = suggestedSection,
            otherItems = otherSection
        )
    }
}
