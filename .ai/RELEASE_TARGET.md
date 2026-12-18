# Android release target review

Owner decision pending. Recent development targets applock-mvp on v2_new. Recommendation is to designate it the active project while preserving the root build until parity requirements are decided.

| Area | Root KidGuard | AppLockMvp |
| --- | --- | --- |
| UI | View Binding and AppCompat, app/build.gradle.kts | Compose Material 3, applock-mvp/app/build.gradle.kts |
| App locking | service/GuardAccessibilityService | core/system/accessibility/AppLockAccessibilityService |
| Time windows and daily quota | data/TimeAndQuotaPolicy and its unit tests | No corresponding settings in domain/model/SecurityConfig |
| Kid Mode and persisted deadline | No parity assertion from this review | ToggleKidModeUseCase and KidModeTimerTest |
| Intruder capture | Not evaluated for parity | IntruderSelfieManager and IntruderLogRepositoryImpl |
| Persistence | data/GuardPrefs | Room schema v3 and DataStore |
| Application ID | com.kidguard.app | com.kidguard.app |

Java/Kotlin paths are relative to each app/src/main/java/com/kidguard/app. Source presence is evidence of implementation, not device correctness. No requirement to port quotas, delete the root project or change application IDs is inferred. Confirm target and desired quota/time-window parity before packaging changes.
