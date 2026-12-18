# Tasks

## MEM-001
- Title: Establish shared AI project memory
- Description: Implement persistent provider-independent coordination and verify sequential handoffs without changing Android logic.
- Priority: P0
- Status: DONE
- Agent: Codex
- Dependencies: None
- Acceptance: All requested files and commands exist, simulated handoffs retain context, claim exclusion and consistency checks pass, Android files unchanged.
- Progress: Implemented shared memory, client imports, session CLI, coordination guide and simulation. Android trees unchanged.
- Files: AGENTS.md, CLAUDE.md, GEMINI.md, .ai/*.md, .ai/scripts/{memory.py,simulate.py,report.json}, .ai/history/2026-12-18T141242Z-ca21d2759fcc{.checkpoint,}.md
- Tests: PASS python3 .ai/scripts/simulate.py (simulated Codex → Claude → Gemini → Codex, competing claims, invalid input, sync and compaction), CLI validate and git diff --check. Android builds and device tests not run.
- Blockers: None
- Next: Run python3 .ai/scripts/memory.py status and inspect Git changes. For MEM-002 check client availability and authorization before testing imports per GUIDE.md.
- Updated: 2026-12-18T14:16:02Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## MEM-002
- Title: Verify native client loading
- Description: Optional follow-up to check shared instruction discovery with installed clients in a trusted checkout.
- Priority: P2
- Status: BLOCKED
- Agent: Codex
- Dependencies: MEM-001
- Acceptance: Record actual client versions and confirmation of canonical instruction loading for Codex, Claude Code and Gemini CLI.
- Progress: Verified Claude 2.1.278 and Codex 0.179.0 version commands and import text.
- Files: .ai/CLIENT_VALIDATION.md, .ai/TASKS.md, .ai/STATE.md, .ai/HANDOVER.md, .ai/history/
- Tests: UNTESTED device and native client execution; local environment and source inspection completed.
- Blockers: Gemini CLI absent; actual native instruction expansion not verified.
- Next: Use trusted native clients to inspect loaded memory and record evidence.
- Updated: 2026-12-18T14:48:10Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## AUD-001
- Title: Audit AppLockMvp and establish backlog
- Description: Inspect source and test baseline; record evidence and actionable tasks.
- Priority: P1
- Status: DONE
- Agent: Codex
- Dependencies: None
- Acceptance: Audit report and validated backlog exist.
- Progress: Completed initial static audit and created four prioritized application tasks with evidence and acceptance criteria.
- Files: .ai/AUDIT.md, .ai/TASKS.md, .ai/KNOWN_ISSUES.md, .ai/STATE.md, .ai/HANDOVER.md, .ai/history/
- Tests: PASS Gradle testDebugUnitTest --offline BUILD SUCCESSFUL; all 31 tasks UP-TO-DATE. Cached XML: 39 tests, 0 failures/errors. Tests were not re-executed.
- Blockers: None
- Next: Claim APP-001 and verify pre-unlock initialization of BootCompletedReceiver and storage on emulator or device.
- Updated: 2026-12-18T14:21:38Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## APP-001
- Title: Verify direct boot storage initialization
- Description: Manifest marks BootCompletedReceiver directBootAware; Hilt injects LockEngineStateHolder backed by Room and preference storage. Pre-unlock behavior is unverified.
- Priority: P1
- Status: TESTING
- Agent: Codex
- Dependencies: None
- Acceptance: Reproduce locked boot on device or emulator, record storage availability and add regression coverage or a verified fix.
- Progress: Installed APP-001 debug APK in place on Samsung API 31; confirmed activity startup, Accessibility rebind, AppOps and installed manifest.
- Files: .ai/DEVICE_TESTS.md and shared session records.
- Tests: PASS adb install -r and startup smoke checks. Reboot and timer acceptance not run. APK predates APP-004.
- Blockers: Owner must unlock existing Master PIN gate locally; reboot requires resumable device-host session.
- Next: After owner unlocks app, continue timer/overlay checks; prepare persistent restart instructions before reboot.
- Updated: 2026-12-18T14:55:33Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## APP-002
- Title: Verify timer and overlay lifecycle on device
- Description: Unit tests exist but no androidTest directory. Expiry, restart, rotation and multi-window integration need device evidence.
- Priority: P1
- Status: BLOCKED
- Agent: Codex
- Dependencies: None
- Acceptance: Record timer replacement, expiry after restart, saved-lock preservation and overlay rotation results.
- Progress: Created timer, restart, expiry, rotation and split-screen device test checklist.
- Files: .ai/DEVICE_TESTS.md, .ai/TASKS.md, .ai/STATE.md, .ai/HANDOVER.md, .ai/history/
- Tests: UNTESTED device and native client execution; local environment and source inspection completed.
- Blockers: No connected device or installed emulator/system image.
- Next: Run APP-002 checklist and record each observed result.
- Updated: 2026-12-18T14:48:08Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## APP-003
- Title: Confirm Android release target and feature parity
- Description: Two independent Gradle roots share com.kidguard.app. Root has quotas and time windows; nested implementation has separate architecture.
- Priority: P2
- Status: REVIEW
- Agent: Codex
- Dependencies: None
- Acceptance: Owner-approved target and feature matrix documented without assuming migration requirements.
- Progress: Completed source-based release comparison and recommended nested project as active target. Owner selection pending.
- Files: .ai/RELEASE_TARGET.md, .ai/CLIENT_VALIDATION.md, .ai/DEVICE_TESTS.md and shared session records.
- Tests: PASS source inspection and client version commands. No device tests or native memory-loading sessions executed.
- Blockers: Owner release-target selection required.
- Next: Record owner selection from pending question; confirm whether time windows and quotas must be ported before marking APP-003 DONE.
- Updated: 2026-12-18T14:48:27Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4

## APP-004
- Title: Review coroutine cancellation handling
- Description: RecoverAccessUseCase and IntruderLogRepositoryImpl catch Throwable. Inspect propagation of cancellation before changing code.
- Priority: P2
- Status: DONE
- Agent: Codex
- Dependencies: None
- Acceptance: Cancellation paths reviewed and regression tests establish propagation or document intentional handling.
- Progress: Reviewed and fixed cancellation handling in recovery and intruder repository; added recovery regression tests.
- Files: applock-mvp/.../RecoverAccessUseCase.kt, IntruderLogRepositoryImpl.kt, RecoverAccessCancellationTest.kt, .ai/DECISIONS.md and session records.
- Tests: PASS full testDebugUnitTest --offline -Pkotlin.incremental=false -Pkotlin.compiler.execution.strategy=in-process: BUILD SUCCESSFUL, 42 tests, no failures/errors/skips. Initial run failed on corrupted Kotlin cache.
- Blockers: None
- Next: Verify APP-001 on PIN-protected device when available; APP-002 requires device and APP-003 needs release target confirmation.
- Updated: 2026-12-18T14:43:42Z
- Branch: v2_new
- Commit: 337823dfc92e7092bc8c4df8d75bc1289f6ec6c4
