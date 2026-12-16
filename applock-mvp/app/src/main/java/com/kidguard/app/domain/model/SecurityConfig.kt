package com.kidguard.app.domain.model

data class SecurityConfig(
    val isOnboardingCompleted: Boolean = false,
    val hasAcceptedAccessibilityDisclosure: Boolean = false,
    val isMasterProtectionEnabled: Boolean = true,
    val authMethod: AuthMethod = AuthMethod.NONE,
    val pinLength: Int = 4,
    val biometricEnabled: Boolean = false,
    val shufflePinPad: Boolean = false,
    val relockPolicy: RelockPolicy = RelockPolicy.IMMEDIATELY,
    val relockTimeoutMinutes: Int = 1,
    val strictRecentsProtectionEnabled: Boolean = true,
    val blockYoutubeShorts: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val kidModeUntilEpochMillis: Long? = null,
    val kidModeEnabled: Boolean = false,
    val kidModeBlockTikTok: Boolean = true,
    val kidModeBlockHarmfulWeb: Boolean = true,
    val kidModeBlockShortVideos: Boolean = true,
    val kidModeBlockAppInstalls: Boolean = true,
    val kidModeLockGames: Boolean = true,
    val intruderSelfieEnabled: Boolean = false,
    val intruderMaxAttempts: Int = 3,
    val antiUninstallEnabled: Boolean = false
)
