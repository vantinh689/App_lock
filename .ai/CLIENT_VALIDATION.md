# Native client verification

Observed locally on 2026-12-18 using version commands only.

| Client | Version | Instruction loading |
| --- | --- | --- |
| Codex CLI | 0.179.0 | Current session read AGENTS.md explicitly; automatic discovery not independently verified |
| Claude Code | 2.1.278 | CLAUDE.md contains @./AGENTS.md; native expansion not exercised |
| Gemini CLI | Not installed | GEMINI.md contains @./AGENTS.md; native expansion not exercised |

No external model session was launched. Version availability and import text do not prove actual loading. In a trusted interactive client check Claude /memory and Gemini /memory show, then ask each to identify the canonical instruction file and session protocol. Record actual output summary and version. For Codex verify repository instruction discovery in a new session. Avoid model invocations solely to simulate another provider. MEM-002 remains incomplete until native verification is recorded.
