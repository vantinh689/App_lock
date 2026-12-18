# Decisions

## MEM-001 · 2026-12-18 · Repository memory

Use one canonical instruction file and relative imports. Keep short current records in Markdown and generate history from a structured report. Git HEAD is an observed baseline, never proof that working changes are committed. Use standard-library Python and Git to avoid provider SDKs and network calls. A POSIX advisory mutex serializes CLI operations and exclusive claim creation reserves a task across linked worktrees. Independent clones need a coordinator. Use read-only Git comparisons and human reconciliation to avoid guessing completion from commit subjects.

Keep both Android roots intact until product ownership and release intent are confirmed. See PROJECT for evidence.

## APP-001 · 2026-12-18 · Defer boot initialization

The app stores settings and Room data in credential-protected storage. Remove directBootAware and LOCKED_BOOT_COMPLETED from BootCompletedReceiver. Keep BOOT_COMPLETED and MY_PACKAGE_REPLACED. Resolve Hilt dependencies manually only after UserManager confirms unlock, avoiding eager receiver field injection. Protection initialization is deferred until the first unlock after reboot. Device reboot verification remains required.

## APP-004 · 2026-12-18 · Preserve coroutine cancellation

RecoverAccessUseCase and IntruderLogRepositoryImpl rethrow CancellationException before converting ordinary failures to Result. Preserve PIN and JPEG wiping before rethrow. Recovery verifier cancellation and ordinary errors have regression coverage. Intruder media paths were reviewed statically; real Android Keystore behavior is outside the JVM suite.
