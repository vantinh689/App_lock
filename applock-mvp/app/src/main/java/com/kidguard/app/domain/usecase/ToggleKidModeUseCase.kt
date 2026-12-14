package com.kidguard.app.domain.usecase

import com.kidguard.app.core.system.SystemProtectionPackages
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Coordinates one-tap Kid Mode enforcement across DataStore preferences,
 * Room locked-app rules (Play Store, Galaxy Store, Package Installers, Short-Video apps, Games),
 * and the offline Harmful Web & Short-Form Video shields.
 */
class ToggleKidModeUseCase @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val lockedAppsRepository: LockedAppsRepository,
    private val installedAppsScanner: InstalledAppsScanner
) {

    suspend fun setKidModeEnabled(enabled: Boolean) {
        val current = settingsRepository.securityConfigFlow.first()
        applyKidModePolicy(
            enabled = enabled,
            blockHarmfulWeb = current.kidModeBlockHarmfulWeb,
            blockShortVideos = current.kidModeBlockShortVideos,
            blockAppInstalls = current.kidModeBlockAppInstalls,
            lockGames = current.kidModeLockGames
        )
    }

    suspend fun updateSubOptions(
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        val current = settingsRepository.securityConfigFlow.first()
        applyKidModePolicy(
            enabled = current.kidModeEnabled,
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
        return updates.size
    }

    private suspend fun applyKidModePolicy(
        enabled: Boolean,
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        settingsRepository.setKidModeConfig(
            enabled = enabled,
            blockHarmfulWeb = blockHarmfulWeb,
            blockShortVideos = blockShortVideos,
            blockAppInstalls = blockAppInstalls,
            lockGames = lockGames
        )

        if (!enabled) {
            // Restore Kid-managed Games & Short-Video app locks while preserving Settings & personal locks
            val tracked = lockedAppsRepository.allTrackedAppsFlow.first()
            val toRestore = tracked.filter {
                it.isLocked && (
                    it.category == AppCategory.GAMES ||
                        it.packageName in SystemProtectionPackages.SHORT_VIDEO_APPS
                    )
            }.map { it.copy(isLocked = false, updatedAtEpochMillis = System.currentTimeMillis()) }
            if (toRestore.isNotEmpty()) {
                lockedAppsRepository.upsertSuggestedApps(toRestore)
            }
            return
        }

        settingsRepository.setMasterProtectionEnabled(true)
        if (blockShortVideos) {
            settingsRepository.setBlockYoutubeShorts(true)
            settingsRepository.setBlockFacebookReels(true)
        }

        val installed = installedAppsScanner.getInstalledApps(forceRefresh = true)
        val trackedByPkg = lockedAppsRepository.allTrackedAppsFlow.first().associateBy { it.packageName }
        val now = System.currentTimeMillis()

        val appsToUpdate = installed.mapNotNull { app ->
            val shouldLock = (blockAppInstalls && app.packageName in SystemProtectionPackages.KID_MODE_INSTALL_BLOCKERS) ||
                (blockShortVideos && app.packageName in SystemProtectionPackages.SHORT_VIDEO_APPS) ||
                (lockGames && app.category == AppCategory.GAMES)

            val existing = trackedByPkg[app.packageName]
            if (shouldLock && existing?.isLocked != true) {
                LockedApp(
                    packageName = app.packageName,
                    appLabel = app.appLabel,
                    isLocked = true,
                    fakeCrashEnabled = existing?.fakeCrashEnabled ?: false,
                    category = app.category,
                    updatedAtEpochMillis = now
                )
            } else {
                null
            }
        }

        if (appsToUpdate.isNotEmpty()) {
            lockedAppsRepository.upsertSuggestedApps(appsToUpdate)
        }
    }
}
