"""Repository memory CLI. Run from the Git root on a POSIX filesystem."""
import argparse
import datetime
import fcntl
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import uuid
from collections import Counter

AI = Path(".ai")
HISTORY = AI / "history"
TASKS = AI / "TASKS.md"
STATE = AI / "STATE.md"
HANDOVER = AI / "HANDOVER.md"
FIELDS = "Title Description Priority Status Agent Dependencies Acceptance Progress Files Tests Blockers Next Updated Branch Commit".split()
REPORT = "Progress Incomplete Files Decisions Tests Issues Blockers Recommended Next".split()
STATUSES = "BACKLOG TODO IN_PROGRESS BLOCKED REVIEW TESTING DONE".split()
ID = r"[A-Z][A-Z0-9]*-[0-9]+"


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def check(condition, message):
    if not condition:
        raise ValueError(message)


def now():
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def write(path, body):
    check(not path.is_symlink(), f"Refusing symlink {path}")
    with tempfile.NamedTemporaryFile("w", dir=path.parent, encoding="utf8", delete=False) as f:
        f.write(body)
    os.replace(f.name, path)


def clean(value):
    check(isinstance(value, str) and value.strip() == value and value and
          value.isprintable() and len(value) <= 600, "Use short, nonempty single lines")
    check(not re.search(r"(?i)BEGIN .*PRIVATE KEY|gh[pousr]_|github_pat_|sk-[\w-]{15}|"
                        r"bearer\s+\S+|(?:password|token|api[_-]?key|secret)\s*[:=]", value),
          "Possible credential. Redact before recording")
    return value


def render(tasks):
    return "# Tasks\n" + "".join(
        f"\n## {key}\n" + "".join(f"- {k}: {t[k]}\n" for k in FIELDS)
        for key, t in tasks.items())


def deps(t):
    return [] if t["Dependencies"] == "None" else t["Dependencies"].split(", ")


def verify(tasks):
    visited = set()

    def visit(key, stack):
        check(key in tasks and key not in stack, f"Missing or cyclic dependency {key}")
        if key in visited:
            return
        t = tasks[key]
        for dep in deps(t):
            visit(dep, stack | {key})
            if t["Status"] in ("IN_PROGRESS", "DONE"):
                check(tasks[dep]["Status"] == "DONE", f"{key} depends on unfinished {dep}")
        visited.add(key)

    for key, t in tasks.items():
        check(re.fullmatch(ID, key) and set(t) == set(FIELDS), f"Invalid task {key}")
        for v in t.values():
            clean(v)
        check(t["Status"] in STATUSES and re.fullmatch("P[0-3]", t["Priority"]), key)
        datetime.datetime.strptime(t["Updated"], "%Y-%m-%dT%H:%M:%SZ")
        check(re.fullmatch("[a-f0-9]{40,64}|unknown", t["Commit"]), f"{key} commit")
        if t["Status"] in ("IN_PROGRESS", "DONE"):
            check(t["Agent"] != "Unassigned", f"{key} missing owner")
        if t["Status"] == "DONE":
            check(t["Blockers"] == "None" and t["Tests"].startswith("PASS "),
                  f"{key} needs PASS evidence and no blockers")
        if t["Status"] == "BLOCKED":
            check(t["Blockers"] != "None", f"{key} missing blocker")
        visit(key, set())


def read_tasks():
    raw = TASKS.read_text(encoding="utf8")
    tasks = {}
    for section in raw.split("\n## ")[1:]:
        key, *lines = section.strip().splitlines()
        tasks[key] = dict(line[2:].split(": ", 1) for line in lines)
    check(render(tasks) == raw, "Unexpected TASKS format or duplicate ID/field. Preserve canonical layout")
    verify(tasks)
    return tasks


def ready(tasks):
    for key in sorted(tasks, key=lambda k: (tasks[k]["Priority"], k)):
        t = tasks[key]
        if t["Status"] in ("TODO", "REVIEW", "TESTING") and all(
                tasks[d]["Status"] == "DONE" for d in deps(t)) and not (locks / key).exists():
            yield key


def context(tasks, full=False):
    print(STATE.read_text(), flush=True)
    print("Task totals", dict(Counter(t["Status"] for t in tasks.values())))
    recent = sorted((k for k in tasks if tasks[k]["Status"] == "DONE"),
                    key=lambda k: tasks[k]["Updated"], reverse=True)[:5]
    for key, t in tasks.items():
        if t["Status"] == "BACKLOG" or (t["Status"] == "DONE" and key not in recent):
            continue
        if full and t["Status"] != "DONE":
            print(render({key: t})[8:].strip())
        else:
            print(key, t["Status"], t["Agent"], t["Title"])
    if full:
        print(HANDOVER.read_text())
    print(git("status", "--short", "--branch"))
    print(git("log", "-5", "--oneline"))
    print("Shared claims", sorted(p.name for p in locks.glob("*")))
    print("Next candidate", next(ready(tasks), "none"))


def session(args):
    s = json.loads(local.read_text())
    check(s["Session"] == args.session and s["Branch"] == branch, "Wrong session or branch")
    return s


def record(args, tasks):
    s = session(args)
    key = s["Task"]
    lock = locks / key
    t = tasks[key]
    check(json.loads(lock.read_text()) == s and t["Agent"] == s["Agent"] and
          t["Status"] == "IN_PROGRESS", "Claim mismatch")
    report = json.loads(Path(args.report).read_text(encoding="utf8"))
    check(isinstance(report, dict), "Report must be an object")
    check(set(report) == set(REPORT), "Use the exact report template keys")
    for v in report.values():
        clean(v)
    finishing = args.command == "finish"
    status = args.status if finishing else "IN_PROGRESS"
    if status == "DONE":
        check(args.accepted and report["Incomplete"] == "None",
              "Confirm acceptance with --accepted and resolve incomplete work")
    t.update({k: report[k] for k in REPORT if k in FIELDS})
    t.update(Status=status, Updated=now(), Commit=head, Branch=branch)
    verify(tasks)
    info = dict(s, Timestamp=t["Updated"], Commit=head, Objective=t["Description"],
                Status=status, **report)
    body = "# Handover\n\n" + "".join(f"- {k}: {v}\n" for k, v in info.items())
    if not finishing:
        write(HISTORY / (s["Session"] + ".checkpoint.md"), body)
    else:
        dest = HISTORY / (s["Session"] + ".md")
        check(not dest.exists(), "Session already archived")
        write(dest, body)
        write(HANDOVER, body)
    write(TASKS, render(tasks))
    write(STATE, f"""# Current state

- Session: {s['Session']}
- Updated: {t['Updated']}
- Branch: {branch}
- Commit: {head}
- Task: {key} {status}
- Progress: {t['Progress']}
- Tests: {t['Tests']}
- Blockers: {t['Blockers']}
- Next: {t['Next']}

See TASKS.md for other work and HANDOVER.md for the latest finished session.
""")
    if finishing:
        lock.unlink()
        local.unlink()

    print(key, status, s["Session"])


def validate(tasks):
    for name in ("AGENTS.md", "CLAUDE.md", "GEMINI.md",
                 *(".ai/" + n + ".md" for n in
                   "PROJECT ARCHITECTURE REQUIREMENTS DECISIONS TESTING CHANGELOG KNOWN_ISSUES STATE HANDOVER".split())):
        raw = Path(name).read_text()
        check(raw.strip() and not re.search(r"(?m)^(<<<<<<<|=======|>>>>>>>)", raw), name)
        if name in ("CLAUDE.md", "GEMINI.md"):
            check("@./AGENTS.md" in raw, name)
    state = STATE.read_text()
    if state != "# Current state\n\nNo sessions.\n":
        fields = dict(line[2:].split(": ", 1) for line in state.splitlines() if line.startswith("- "))
        for name in "Session Updated Branch Commit Task Progress Tests Blockers Next".split():
            clean(fields[name])
        key, status = fields["Task"].split()
        check(key in tasks and status in STATUSES, "Invalid state task")
        check(re.fullmatch(r"[0-9TZ-]+-[a-f0-9]{12}", fields["Session"]), "State session")
        suffix = ".checkpoint.md" if status == "IN_PROGRESS" else ".md"
        snapshot = HISTORY / (fields["Session"] + suffix)
        check(snapshot.is_file(), "Missing state snapshot")
        for name in ("Branch", "Commit", "Progress", "Tests", "Blockers", "Next"):
            check(f"- {name}: {fields[name]}\n" in snapshot.read_text(), "State mismatch " + name)
        check(f"- Task: {key}\n" in snapshot.read_text() and
              f"- Status: {status}\n" in snapshot.read_text(), "State task mismatch")
    body = HANDOVER.read_text()
    if body != "# Handover\n\nNo finished sessions.\n":
        h = dict(line[2:].split(": ", 1) for line in body.splitlines()[2:])
        for k in ["Session", "Agent", "Model", "Timestamp", "Task", "Branch", "Base",
                  "Commit", "Objective", "Status", *REPORT]:
            clean(h[k])
        check(h["Task"] in tasks and h["Status"] in STATUSES, "Invalid handover")
        check(re.fullmatch(r"[0-9TZ-]+-[a-f0-9]{12}", h["Session"]), "Session ID")
        check((HISTORY / (h["Session"] + ".md")).read_text() == body, "History mismatch")
    for key, t in tasks.items():
        if t["Status"] == "IN_PROGRESS":
            check((locks / key).exists() and json.loads((locks / key).read_text())["Agent"]
                  == t["Agent"], f"{key} missing local claim. Consult coordinator")
    print("OK", len(tasks), "tasks")


def compact(keep):
    check(keep >= 1, "Keep at least one session")
    latest = HANDOVER.read_text()
    for path in sorted(HISTORY.glob("????-??-??T*-????????????.md"), reverse=True)[keep:]:
        if path.read_text() == latest:
            continue
        folder = HISTORY / path.name[:7]
        check(not folder.is_symlink(), "Unexpected archive symlink")
        folder.mkdir(exist_ok=True)
        dest = folder / path.name
        check(not dest.exists() and not dest.is_symlink(), f"Archive collision {dest}")
        checkpoint = path.with_suffix(".checkpoint.md")
        if checkpoint.exists():
            check(not (folder / checkpoint.name).exists(), "Checkpoint collision")
            checkpoint.rename(folder / checkpoint.name)
        path.rename(dest)
        print("Archived", dest)
    for folder in HISTORY.glob("????-??"):
        check(folder.is_dir() and not folder.is_symlink(), "Invalid archive folder")
        rows = []
        for path in sorted(folder.glob("????-??-??T*-????????????.md")):
            fields = dict(line[2:].split(": ", 1) for line in path.read_text().splitlines()[2:])
            rows.append(f"- [{path.stem}]({path.name}) {fields['Task']} {fields['Status']} {fields['Progress']}")
        if rows:
            write(folder / "INDEX.md", "# Session summaries\n\n" + "\n".join(rows) + "\n")


def run(a):
    cmd = a.command
    if cmd == "init":
        HISTORY.mkdir(exist_ok=True)
        for path, content in [(TASKS, render({})), (STATE, "# Current state\n\nNo sessions.\n"),
                              (HANDOVER, "# Handover\n\nNo finished sessions.\n")]:
            if not path.exists():
                write(path, content)
    tasks = read_tasks()
    if cmd in ("init", "validate", "start", "claim", "compact", "finish", "checkpoint"):
        validate(tasks)
    if cmd in ("init", "validate"):
        return
    if cmd == "next":
        key = next(ready(tasks), None)
        print(render({key: tasks[key]}) if key else "No ready task")
    elif cmd == "status":
        context(tasks)
    elif cmd == "sync":
        context(tasks)
        match = re.search(r"(?m)^- Commit: ([a-f0-9]{40,64})$", STATE.read_text())
        check(match, "No baseline. Inspect git log before recording a checkpoint")
        base = match[1]
        print("Left = recorded only, right = current only")
        print(git("log", "--left-right", "--oneline", "-20", base + "..." + head))
        print(git("diff", "--stat", base, head))
        print(git("diff", "--stat", "HEAD"))
    elif cmd == "compact":
        compact(a.keep)
    elif cmd == "start":
        check(branch != "DETACHED", "Use a named branch")
        context(tasks, True)
        check(not local.exists(), "Active session in this worktree. Inspect " + str(local))
        sid = now().replace(":", "") + "-" + uuid.uuid4().hex[:12]
        write(local, json.dumps(dict(Session=sid, Agent=clean(a.agent), Model=clean(a.model),
                                     Branch=clean(branch), Base=head)))
        print("Session", sid)
    elif cmd == "claim":
        s = session(a)
        check("Task" not in s and a.task in ready(tasks), "Unavailable task or already claimed")
        s["Task"] = a.task
        t = tasks[a.task]
        t.update(Agent=s["Agent"], Status="IN_PROGRESS", Updated=now(), Branch=branch, Commit=head)
        verify(tasks)
        with (locks / a.task).open("x") as f:
            json.dump(s, f)
        write(local, json.dumps(s))
        write(TASKS, render(tasks))
        print("Claimed", a.task)
    elif cmd == "cancel":
        check("Task" not in session(a), "Finish claimed work with a report")
        local.unlink()
    else:
        record(a, tasks)


def parse():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    for command in ("init", "status", "next", "validate", "sync"):
        sub.add_parser(command)
    start = sub.add_parser("start")
    start.add_argument("agent")
    start.add_argument("--model", default="unknown")
    sub.add_parser("compact").add_argument("--keep", type=int, default=10)
    for command in ("claim", "cancel", "checkpoint", "finish"):
        p = sub.add_parser(command)
        p.add_argument("session")
        if command == "claim":
            p.add_argument("task")
        if command in ("checkpoint", "finish"):
            p.add_argument("report")
        if command == "finish":
            p.add_argument("status", choices=[x for x in STATUSES if x != "IN_PROGRESS"])
            p.add_argument("--accepted", action="store_true")
    return parser.parse_args()


if __name__ == "__main__":
    try:
        args = parse()
        check(git("rev-parse", "--show-prefix") == "", "Run at repository root")
        check(AI.is_dir() and not AI.is_symlink() and not HISTORY.is_symlink(),
              "Expected a local .ai directory and history")
        locks = Path(git("rev-parse", "--git-common-dir")) / "ai-claims"
        local = Path(git("rev-parse", "--git-dir")) / "ai-session"
        locks.mkdir(exist_ok=True)
        with (locks.parent / "ai-mutex").open("a") as mutex:
            fcntl.flock(mutex, fcntl.LOCK_EX)
            head = git("rev-parse", "HEAD")
            branch = git("branch", "--show-current") or "DETACHED"
            check(not git("ls-files", "-u"), "Resolve Git conflicts first")
            run(args)
    except (ValueError, OSError, KeyError, TypeError, subprocess.CalledProcessError) as error:
        sys.exit(f"Memory error: {error}")
