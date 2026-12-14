package com.kidguard.app.domain.usecase

import com.kidguard.app.core.system.accessibility.UnlockSessionTracker
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

// Only explicit bulk locks are persisted.
class ToggleKidModeUseCase @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val lockedAppsRepository: LockedAppsRepository,
    private val installedAppsScanner: InstalledAppsScanner,
    private val unlockSessionTracker: UnlockSessionTracker
) {

    suspend fun setKidModeEnabled(enabled: Boolean) {
        val current = settingsRepository.securityConfigFlow.first()
        applyKidModePolicy(
            enabled = enabled,
            blockTikTok = current.kidModeBlockTikTok,
            blockHarmfulWeb = current.kidModeBlockHarmfulWeb,
            blockShortVideos = current.kidModeBlockShortVideos,
            blockAppInstalls = current.kidModeBlockAppInstalls,
            lockGames = current.kidModeLockGames
        )
    }

    suspend fun updateSubOptions(
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        val current = settingsRepository.securityConfigFlow.first()
        applyKidModePolicy(
            enabled = current.kidModeEnabled,
            blockTikTok = blockTikTok,
            blockHarmfulWeb = blockHarmfulWeb,
            blockShortVideos = blockShortVideos,
            blockAppInstalls = blockAppInstalls,
            lockGames = lockGames
        )
    }

    suspend fun lockAllInstalledGamesNow(): Int {
        val installed = installedAppsScanner.getInstalledApps(forceRefresh = true)
        val trackedByPkg = lockedAppsRepository.allTrackedAppsFlow.first().associateBy { it.packageName }
        val games = installed.filter { it.category == AppCategory.GAMES }
        if (games.isEmpty()) return 0

        val updates = games.map { app ->
            val existing = trackedByPkg[app.packageName]
            LockedApp(
                packageName = app.packageName,
                appLabel = app.appLabel,
                isLocked = true,
                fakeCrashEnabled = existing?.fakeCrashEnabled ?: false,
                category = app.category
            )
        }
        lockedAppsRepository.upsertSuggestedApps(updates)
        unlockSessionTracker.revokeAllSessions()
        return updates.size
    }

    private suspend fun applyKidModePolicy(
        enabled: Boolean,
        blockTikTok: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        settingsRepository.setKidModeConfig(
            enabled = enabled,
            blockTikTok = blockTikTok,
            blockHarmfulWeb = blockHarmfulWeb,
            blockShortVideos = blockShortVideos,
            blockAppInstalls = blockAppInstalls,
            lockGames = lockGames
        )

        if (enabled) {
            settingsRepository.setMasterProtectionEnabled(true)
            unlockSessionTracker.revokeAllSessions()
        }
    }
}
