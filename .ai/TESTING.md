# Verification procedures

Run from the repository root. Use Python 3.9+ on a POSIX filesystem with Git. The simulation creates disposable Git repositories and commits only synthetic fixtures there. It never stages the working project.

```sh
python3 .ai/scripts/memory.py validate
python3 .ai/scripts/simulate.py
git diff --check
git status --short
```

Inspect new untracked files separately. Check the client imports in GUIDE when those clients are available. Record actual results in task reports.

## Android changes

Use JDK 17, Android SDK 35 and the selected project's wrapper. Configure the SDK locally and keep local.properties private. Append --offline when dependencies are cached.

```sh
# AppLockMvp
(cd applock-mvp && bash gradlew testDebugUnitTest assembleDebug)
# KidGuard
bash gradlew testDebugUnitTest assembleDebug
```

Check app/build/test-results/testDebugUnitTest and app/build/outputs/apk/debug under the selected root. Narrow tests with --tests on testDebugUnitTest. For timer changes inspect KidModeTimerTest and TimedLockTest. On an authorized test device check restart, expiry, cancellation, preserved saved locks, rotation and multi-window behavior. Inspect applock-mvp/tools/perfetto/capture.sh before profiling. Never attach raw traces or device logs to project memory. No Android build or device run is required for documentation-only work.
