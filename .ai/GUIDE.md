# Operating shared memory

Read AGENTS.md first. Work in a trusted checkout with a named branch, at least one commit, Git 2.23+ and Python 3.9+ with fcntl (Linux, macOS or Termux private storage). Keep scripts and docs together. No provider account or Python packages are required. Use UTF-8. Check local filesystem support for Git worktrees and file locks.

## Client entry points

- Codex should begin at the repository root with AGENTS.md. Ask it to follow the session protocol for the assigned task.
- Claude Code reads CLAUDE.md via its [file import syntax](https://code.claude.com/docs/en/memory). Check /memory for the imported AGENTS.md.
- Gemini CLI uses GEMINI.md with a [relative import](https://geminicli.com/docs/cli/gemini-md/). Inspect /memory show and refresh if needed. Check custom context filenames if missing.
- ChatGPT and other clients with repository tools should explicitly open AGENTS.md and execute the same workflow. For a read-only client, supply sanitized AGENTS, STATE, relevant TASKS entries, HANDOVER and needed source excerpts. Have the authorized coordinator claim the task, relay the session ID, review the proposed diff and report, run checks and finish locally. A chat alone cannot lock or persist repository state.

Verify imports before relying on them. Across machines, share the reviewed memory files alongside code through authorized version control. Uncommitted files stay local. Never copy Git-private lock files between machines.

## Command reference

From the Git root, define a shell shortcut for this terminal.

```sh
project_memory() { python3 .ai/scripts/memory.py "$@"; }
project_memory init
project_memory status
project_memory next
project_memory start Codex --model unknown
```

init checks the supplied documentation and creates missing current records, history and lock storage without resetting existing records. Restore a missing tracked record from verified history before initializing. status lists work and recent Git activity. next selects the first unlocked TODO, REVIEW or TESTING task with completed dependencies by priority then ID. A recommendation grants no authority. start creates one local session. Replace SESSION below with its printed ID and TASK with an eligible ID.

```sh
project_memory claim SESSION TASK
project_memory sync
report=$(mktemp)
cp .ai/scripts/report.json "$report"
# Edit the private copy before checkpoint and again before finish.
project_memory checkpoint SESSION "$report"
project_memory finish SESSION "$report" REVIEW
project_memory validate
```

For accepted work use `project_memory finish SESSION "$report" DONE --accepted` instead of REVIEW. For an unused session only, run `project_memory cancel SESSION`. A session covers one task. Repeat the cycle for the next task. Keep a coherent cumulative report across checkpoints. The latest checkpoint overwrites that session's generated checkpoint file, updates STATE and TASKS, and keeps ownership. finish archives the final summary, refreshes HANDOVER and STATE, updates TASKS and releases the reservation. A finished checkpoint remains available with its report. Never edit generated snapshots independently.

sync compares the recorded HEAD with local history, lists diverging commits and changed paths, and shows working changes. Inspect actual diffs and untracked files separately. Reconcile manually by updating affected tasks, issues and decisions, then checkpoint or finish with verified evidence. No automatic fetch, merge or task closure. If the base is unavailable, locate it in an authorized full checkout. Do not assume missing history means no changes.

Run `project_memory compact --keep 10` during an exclusive maintenance window. Older finished reports and their checkpoints move under history/YYYY-MM with generated INDEX.md summaries. The current handover always remains accessible. Inspect the moves before integration. Leave IDs and final outcomes in TASKS for dependency resolution. Read only relevant blocks and monthly summaries. validate checks record shape, dependency cycles, completion evidence, current claims and snapshot consistency. It does not run application tests.

## Task and report templates

Append a block in TASKS.md with one blank line before the heading, one line per field, exact order and a trailing newline. Replace examples with facts. Coordinate new IDs across branches. Use uppercase prefix and digits separated by a hyphen. P0 is highest, P3 lowest. List prerequisite IDs separated by comma and space. Use UTC and full Git HEAD or unknown. Agent means current owner during work and last contributor after release.

```md
## EXAMPLE-001
- Title: Short title
- Description: Original objective
- Priority: P2
- Status: BACKLOG
- Agent: Unassigned
- Dependencies: None
- Acceptance: Observable conditions
- Progress: Pending
- Files: None
- Tests: UNTESTED
- Blockers: None
- Next: Precise first action
- Updated: 2026-12-18T00:00:00Z
- Branch: unknown
- Commit: unknown
```

BACKLOG awaits prioritization. Promote authorized work to TODO. claim moves eligible work to IN_PROGRESS. Finish as BLOCKED with the specific constraint or as TODO for continuation. Use REVIEW for independent assessment and TESTING for verification. Record review findings under Issues and in KNOWN_ISSUES when applicable. Return blocked work to TODO only after recording resolution. DONE requires no blockers or incomplete scope, explicit acceptance and a Tests value beginning with `PASS ` followed by real evidence. Never relabel a failure as a pass. Use UNTESTED or FAIL plus the reason otherwise.

[report.json](scripts/report.json) is the handover input template. Replace every placeholder with a short single line (up to 600 printable characters per field). Use None for empty lists. Include implementation and memory paths, test commands and outcomes, skipped checks, decision references, unresolved issues, recommended task and exact next step. The CLI adds session ID, agent, model, UTC timestamp, task, objective, status, branch, starting commit and observed HEAD. See HANDOVER.md for the rendered format. Keep the report outside the repository and review for secrets before use.

## Collaboration and recovery

1. Sequential agents use the latest integrated checkout. For parallel work the coordinator assigns disjoint paths, tasks and integration order. After the memory baseline is available in Git, create one branch and worktree per agent, for example `git worktree add -b ai/EXAMPLE-001 ../kid-example HEAD`. Run each session from its own root. Avoid claiming stale copies after another agent finishes. Coordinate overlapping files even for different tasks.
2. Each CLI operation takes a short advisory lock under Git's common directory. claim creates ai-claims/TASK exclusively. The worktree Git directory holds ai-session. The session ID identifies ownership, not a security boundary. No automatic expiry. Other clones, unsupported filesystems and manual edits bypass this mechanism. Use one coordinator with an explicit reservation ledger across clones, or serialize all work.
3. Inspect `git rev-parse --git-common-dir`, `git rev-parse --git-dir`, `git worktree list`, the matching reservation, ai-session, checkpoint, status and recent commits before recovery. Resume the original session in its owning worktree when possible. Never steal on age alone. Ask the owner to finish TODO or BLOCKED before reassignment.
4. For an abandoned claim or interrupted multi-file write, freeze writers, obtain explicit coordinator confirmation that the owner has stopped, preserve all diffs and metadata, and compare snapshots with Git. Honor an existing final report, restoring matching latest records if needed. Otherwise document interruption and last verified progress, return the task to TODO or BLOCKED, and preserve the checkpoint. With approval move only the confirmed stale reservation and matching session into a private recovery directory outside the checkout. Validate, then start and claim anew. Record reassignment in the new report.
5. Review each diff against the common base, run relevant tests and check unresolved paths with `git diff --name-only --diff-filter=U`. Integrate only with authorization. Preserve both histories, merge TASKS by ID and reconcile decisions and issues. Choose a consistent latest STATE and HANDOVER from integrated work, then record integration results in a new session. Re-run sync and validate before further assignment. Never resolve shared files by blindly accepting one side.
