# AppLockMvp audit · 2026-12-18

Baseline v2_new at 337823d. Scope is an initial static review and local unit-test baseline, not an exhaustive correctness or security assessment. Existing memory files were untracked before this session and are preserved.

## Verified observations and backlog

- APP-001 (P1): app/src/main/AndroidManifest.xml declares BootCompletedReceiver directBootAware and LOCKED_BOOT_COMPLETED. The receiver injects LockEngineStateHolder; its repository dependencies use Room and preference storage from di/DatabaseModule. Pre-unlock initialization needs device evidence. No crash reproduced.
- APP-002 (P1): app/src contains main and test but no androidTest directory. KidModeTimerTest and TimedLockTest cover repository behavior. Verify timer expiry/restart, saved locks, overlay rotation and multi-window on a device. Absence of instrumentation does not prove malfunction.
- APP-003 (P2): root and nested builds both use com.kidguard.app. Root TimeAndQuotaPolicy has functionality outside the nested architecture. Confirm intended release and parity requirements with project ownership before consolidation.
- APP-004 (P2): domain/usecase/RecoverAccessUseCase catches Throwable around suspension and converts it to Result.failure. data/repository/IntruderLogRepositoryImpl also catches Throwable and uses runCatching. Review cancellation semantics and add targeted tests before changing error handling.

All source references above are under applock-mvp/app/src/main/java/com/kidguard/app unless otherwise stated. No application implementation was changed. Authentication, camera capture, boot and recording-monitor code were sampled. Full path-by-path review of the lock engine, UI and OEM behavior remains future work.

## Test run

Command started from applock-mvp: bash gradlew testDebugUnitTest --offline. Final outcome is recorded in the latest handover. Existing XML results may predate this run and are not evidence of current success. Device tests and APK assembly were not run.

Observed outcome: PASS Gradle testDebugUnitTest --offline BUILD SUCCESSFUL; all 31 tasks UP-TO-DATE. Cached XML: 39 tests, 0 failures/errors. Tests were not re-executed.
