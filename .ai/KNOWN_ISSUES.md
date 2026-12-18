# Open issues and unknowns

- Both Gradle projects share an application ID. Verify the target before installation. No release designation or cross-project parity requirement was found.
- Runtime expiry, overlay behavior and OEM permission handling remain unverified in this setup. Local unit tests cannot establish device behavior. No confirmed app bug or prior documentation contradiction was found.
- Memory writes are atomic per file. A crash between files requires reconciliation (GUIDE). Claims are local to a Git common directory. A stale branch can still show old task status after release.
- The report filter catches some common credential formats only. Review every input and diff. The validator cannot establish factual accuracy or actual client loading.

- Initial audit follow-ups APP-001 through APP-004 are documented in AUDIT.md. These are verification gaps and review findings, not reproduced defects.

- APP-001 implementation now defers boot initialization until user unlock and adds a manifest regression test. No connected adb device was available. Verify PIN-protected reboot, first unlock and package replacement on a test device before closing the task.

- APP-004 reviewed and fixed cancellation conversion. Recovery verifier regression tests pass; intruder Android Keystore paths were reviewed statically without direct JVM coverage. Kotlin incremental cache corruption required a nonincremental test run.
