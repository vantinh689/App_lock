# Project map

KidGuard is an Android parental control and app locking repository. Baseline inspection at 337823d on v2_new found two independent Gradle roots. Each settings.gradle.kts includes its own :app. Both app/build.gradle.kts files set com.kidguard.app, min SDK 26, target and compile SDK 35 and JVM 17. Installing one may replace or conflict with the other.

| Root | Verified evidence | Working assumption |
| --- | --- | --- |
| repository root, KidGuard | View Binding, AppCompat, biometric, schedules and quotas. Last app change cc81678, also local main tip at inspection | Maintain when explicitly targeted |
| applock-mvp/, AppLockMvp | Compose and app lock engine. Recent commits 8b29d1b, c106c41, 4daedfb, 337823d | Likely target for recent Kid Mode work |

Release target, production deployment, roadmap and formal feature parity are unknown. No tracked standalone requirements, Markdown guides or agent instruction files were found before setup. No product defect was confirmed by this inspection.

## Memory index

AGENTS.md governs behavior. GUIDE explains operations. ARCHITECTURE maps code. REQUIREMENTS separates behavior from requests. DECISIONS captures rationale. TESTING lists procedures. KNOWN_ISSUES tracks gaps. CHANGELOG records milestones. STATE is the latest progress snapshot, TASKS owns structured work records, HANDOVER is the last finished session, history holds immutable reports and generated monthly indexes. scripts holds the CLI, report template and simulation. All named documents under .ai use .md.
