# Code map

Paths below are relative to each project's app/src/main/java/com/kidguard/app. Inspect the corresponding app/src/main/AndroidManifest.xml for component and permission boundaries.

## AppLockMvp

- MainActivity and ui/navigation/VaultAppShell lead to Compose screens and ViewModels. Follow ui/dashboard and ui/contentfilter through domain/usecase and domain/repository into data/repository. Hilt bindings live in di.
- domain/usecase/ToggleKidModeUseCase changes settings and revokes unlock sessions. Explicit bulk game locks use InstalledAppsScanner and LockedAppsRepository. Inspect core/system/KidModePolicy before changing effective locks.
- core/system/accessibility/LockEngineStateHolder collects settings, lock maps, blocked patterns and credential state. Keep blocking I/O off the service event path. Trace AppLockAccessibilityService through UnlockSessionTracker, MultiWindowAndRecentsGuard, content/WebAndShortFormBlocker and overlay/OverlayLockManager under core/system.
- di/DatabaseModule registers Room migrations 1→2→3 for data/local/db/AppLockDatabase. Inspect app/schemas and update migrations with schema changes. data/local/datastore/AppLockPreferencesDataStore and SettingsRepositoryImpl handle preferences and Kid Mode deadlines. Check core/security for credential and media storage and core/system/camera for intruder capture.
- gradle/libs.versions.toml pins AGP 8.7.3, Kotlin 2.0.21, Hilt 2.52, Room 2.6.1, KSP, Compose BOM, DataStore, coroutines, CameraX, Tink and JUnit. app/build.gradle.kts defines debug, release and debug-signed performance builds.

## KidGuard

Trace MainActivity and ui/AppPickerActivity through data/GuardPrefs, TimeAndQuotaPolicy and UsageStatsHelper. See service/GuardAccessibilityService, overlay/LockOverlayManager, security/PinSecurity and receiver/BootCompletedReceiver. Dependencies are declared directly in app/build.gradle.kts. Do not assume nested project code or migrations apply here.
