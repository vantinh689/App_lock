"""Exercise real CLI processes with simulated identities and synthetic data only."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def require(ok, message):
    if not ok:
        raise AssertionError(message)


def simulate(root):
    repo = root / "fixture"
    other = root / "peer"
    repo.mkdir()
    ai = repo / ".ai"
    ai.mkdir()
    cli = Path(".ai/scripts/memory.py")
    (ai / "scripts").mkdir()
    shutil.copyfile(cli, repo / cli)
    for name in ["AGENTS.md", "CLAUDE.md", "GEMINI.md"]:
        shutil.copyfile(name, repo / name)
    for name in "PROJECT ARCHITECTURE REQUIREMENTS DECISIONS TESTING CHANGELOG KNOWN_ISSUES".split():
        (ai / (name + ".md")).write_text("# Synthetic fixture\n")

    def git(*args):
        return subprocess.check_output(["git", "-c", "user.name=Simulation",
                                        "-c", "user.email=fixture@example.invalid",
                                        "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null",
                                        *args], cwd=repo, text=True).strip()

    def run(*args, at=repo, fail=False):
        proc = subprocess.run([sys.executable, str(cli), *args], cwd=at,
                              capture_output=True, text=True)
        require((proc.returncode != 0) == fail and "Traceback" not in proc.stderr,
                (args, proc.stdout, proc.stderr))
        return proc.stdout

    git("init", "-q")
    git("add", ".")
    git("commit", "-qm", "Synthetic baseline")
    run("init")
    tasks = ai / "TASKS.md"
    for i in range(1, 4):
        with tasks.open("a") as f:
            f.write(f"""
## SIM-{i}
- Title: Stage {i}
- Description: Verify simulated stage {i}
- Priority: P1
- Status: TODO
- Agent: Unassigned
- Dependencies: {"None" if i == 1 else "SIM-" + str(i-1)}
- Acceptance: Verify stage {i} context
- Progress: Pending
- Files: None
- Tests: UNTESTED
- Blockers: None
- Next: Inspect context
- Updated: 2026-01-01T00:00:00Z
- Branch: fixture
- Commit: {git("rev-parse", "HEAD")}
""")
    git("add", ".ai")
    git("commit", "-qm", "Synthetic tasks")
    git("worktree", "add", "-q", "-b", "peer", str(other))
    run("init")
    run("status")
    valid = tasks.read_text()
    tasks.write_text(valid.replace("Dependencies: None", "Dependencies: SIM-3"))
    run("validate", fail=True)
    tasks.write_text(valid + valid.split("# Tasks")[1])
    run("validate", fail=True)
    tasks.write_text(valid)
    report = root / "report.json"
    steps = [
        ("Codex", "Seeded project", "Continue SIM-2"),
        ("Claude", "Verified seed", "Review SIM-3"),
        ("Gemini", "Review complete", "Codex check finding"),
    ]
    for i, (agent, progress, action) in enumerate(steps, 1):
        key = f"SIM-{i}"
        require(key in run("next"), "Wrong dependency order")
        context = run("start", agent)
        sid = context.split()[-1]
        if i > 1:
            for value in steps[i-2]:
                require(value in context, "Lost " + value)
        else:
            run("claim", sid, "SIM-2", fail=True)
        run("claim", sid, key)
        if i == 1:
            peer = run("start", "Peer", at=other).split()[-1]
            run("claim", peer, key, at=other, fail=True)
            run("cancel", peer, at=other)
        data = dict(Progress=progress, Incomplete="None", Files=".ai/", Decisions="Keep seed",
                    Tests="UNTESTED", Issues="Fixture review finding" if i == 3 else "None",
                    Blockers="None", Recommended=f"SIM-{i+1}" if i < 3 else "None", Next=action)
        report.write_text(json.dumps(dict(data, Issues="token=REDACTED")))
        run("checkpoint", sid, str(report), fail=True)
        report.write_text(json.dumps(data))
        run("checkpoint", sid, str(report))
        run("validate")
        run("finish", sid, str(report), "DONE", "--accepted", fail=True)
        data["Tests"] = "PASS simulated context inspected"
        report.write_text(json.dumps(data))
        run("finish", sid, str(report), "DONE", fail=True)
        run("finish", sid, str(report), "DONE", "--accepted")
        run("validate")
        require((ai / "HANDOVER.md").read_bytes() ==
                (ai / "history" / (sid + ".md")).read_bytes(), "History differs")
        print("Simulated", agent, key, "passed")
    git("add", ".ai")
    git("commit", "-qm", "Synthetic handovers")
    require("Synthetic handovers" in run("sync"), "Git drift missing")
    run("compact", "--keep", "1")
    run("validate")
    context = run("start", "Codex")
    for value in ["Fixture review finding", "Codex check finding", "Keep seed",
                  "SIM-1 DONE", "SIM-2 DONE", "SIM-3 DONE", "Gemini"]:
        require(value in context, "Lost " + value)
    run("cancel", context.split()[-1])
    archive = list((ai / "history").glob("*/INDEX.md"))
    require(archive and "No ready task" in run("next"), "Archive or queue failure")
    print("Simulated Codex resume, worktree exclusion, validation, sync and archive passed")


if __name__ == "__main__":
    # Never let Git environment overrides redirect fixture operations to a real index.
    for name in list(os.environ):
        if name.startswith("GIT_"):
            del os.environ[name]
    with tempfile.TemporaryDirectory() as tmp:
        simulate(Path(tmp))
