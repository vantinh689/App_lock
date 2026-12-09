package com.kidguard.app.core.system.accessibility

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.kidguard.app.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Enforces Google Play's Prominent In-App Disclosure Policy at the system navigation boundary:
 * `ACTION_ACCESSIBILITY_SETTINGS` cannot be opened until the user has explicitly accepted
 * VaultGuard's non-dismissible Accessibility disclosure dialog.
 */
@Singleton
class AccessibilityPermissionNavigator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    suspend fun recordDisclosureConsentAndBuildIntent(): Intent {
        settingsRepository.setAccessibilityDisclosureAccepted(true)
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun canLaunchAccessibilitySettings(): Boolean {
        return settingsRepository.securityConfigFlow.first().hasAcceptedAccessibilityDisclosure
    }

    suspend fun launchIfDisclosureAccepted(): Boolean {
        if (!canLaunchAccessibilitySettings()) return false
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
