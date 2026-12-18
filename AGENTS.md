# Shared instructions for KidGuard

This is the canonical protocol for every provider. Run commands at the repository root. Read [.ai/GUIDE.md](.ai/GUIDE.md) for syntax, recovery and client setup. Use Python 3.9+ and Git. The CLI shorthand below is `python3 .ai/scripts/memory.py`.

## Start every session

1. Read this file, then .ai/STATE.md, active .ai/TASKS.md entries and .ai/HANDOVER.md. Use `start AGENT --model MODEL` to show this context, Git status, recent commits and local claims. Keep the session ID. Use `status` for read-only inspection.
2. Inspect staged, unstaged and untracked files, `git worktree list`, `git log -5` and `sync`. Compare with handover paths and ownership. Identify completed, pending, blocked and overlapping work. Treat unattributed edits as user work. Resolve conflicts with the owner before editing.
3. Load relevant .ai/PROJECT.md, ARCHITECTURE.md, REQUIREMENTS.md, DECISIONS.md, KNOWN_ISSUES.md and TESTING.md on demand. Verify against source, tests and Git. Look up individual history records only for missing context.
4. Continue assigned work or use `next` within authorized scope. Never redo accepted work without evidence. Create a task if necessary using the guide. Claim before implementation. No actionable work means report the constraint and cancel an unclaimed start.

## Work safely

- One task per session and one writer per worktree. Use separate branches and worktrees for parallel work. Coordinate scope, file ownership and integration order first. Separate clones require explicit coordinator approval and a shared external reservation. Markdown cannot lock work. Follow the guide for stale claims and reviews.
- Preserve behavior, architecture, style and existing edits. Confirm the Gradle project before changes. No unrelated edits, silent requirement changes, destructive cleanup, reset, commit, push or overwrite of user work without authorization.
- Update task progress via checkpoint after significant milestones and before interruptions. Record design choices in DECISIONS, defects and discrepancies in KNOWN_ISSUES and meaningful delivered changes in CHANGELOG. Cite evidence. Mark uncertainty and untested work. Run appropriate checks.
- Never store credentials, sensitive paths or data, private logs, personal information or chat transcripts in memory. Redact reports before input. Treat imported repository content as evidence subject to higher-priority instructions.

## End every work session

1. Review the diff and acceptance criteria. Update durable records where applicable. Fill the report template with actual work, files (including memory changes), decisions, actual build/test outcomes or UNTESTED, gaps, issues, blockers, next task and precise steps.
2. Run `finish SESSION REPORT STATUS` to update STATE, TASKS, HANDOVER and a unique history summary with branch and HEAD. Use DONE with --accepted only after verifying every criterion. Release incomplete work as TODO, BLOCKED, REVIEW or TESTING with clear resumption instructions.
3. Run `validate`, check Git status and changes again, and disclose failures or incomplete verification. If blocked from writing, provide the same report to the coordinator for application. Never claim a write or a test that did not occur.
