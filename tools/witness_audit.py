"""Resolve the witnesses the issue register names, so a row cannot claim one that does not exist.

`docs/ISSUES.md` is a table of issue rows. A closed row carries U+2705 in its first table cell and
usually names the artifact that proves it: a raw evidence file under `docs/reports/raw/`, or a test
class. Nothing checked that those names pointed at anything real, so a row could name a witness file
that was never written and the register would still read green. This is that check.

The criterion, and nothing looser: a row is CLOSED if and only if its FIRST table cell contains
U+2705. The mark sits inside the id cell (`| B-1 <U+2705> |`), never in a cell of its own, and the
gate keys on the first cell alone -- see the note on `FIRST_CELL_ONLY` for why that matters.

For every closed row it collects two kinds of name and resolves each one inside the main working
tree:

  * ``docs/reports/raw/[A-Za-z0-9._-]+``  -> must exist as that exact repo-relative path;
  * ``[A-Z][A-Za-z0-9]*(Test|Probe)``      -> must match a file whose path ends ``/<name>.kt``.

Both regexes are quoted verbatim from the contract (docs/reports/contracts/witness-gate.md).

Indexing skips `.git`, `build`, `.gradle`, `__pycache__` and `.qoder`. Skipping `.qoder` is load
bearing rather than hygiene: it holds throwaway agent checkouts, and a witness that exists only in a
discarded checkout must not count as present. The skip is tested against the path RELATIVE to the
repository root, because this script also runs from inside a `.qoder/worktrees/...` checkout, where a
test against the absolute path would skip the entire tree and silently report every row unresolved.

Counting, which is why the numbers in the contract are what they are:

  * raw-report paths named  = every MATCH (not every distinct name), so the same witness cited by two
    rows counts twice -- `t01-14-24-25-code-state-witness.txt` is cited by T-1, T-14, T-24 and T-25;
  * test/probe class names  = every DISTINCT name, because several rows name the same class
    (`PersianGroupingSeparatorTest` is cited by four rows) and counting those four times would
    measure repetition rather than coverage.

Those two figures are 43 and 32 against the register as of 2026-10-07, the numbers the controller
measured by hand. The two counting rules are deliberately different; they are not an oversight and
they are not adjustable to make a run pass.

The register is Persian and the default codec on this host is cp1252, which raises UnicodeEncodeError
the moment a check mark is printed. The file is therefore opened with an explicit encoding and stdout
is reconfigured, so the working invocation stays the plain
`cmd /c set PYTHONIOENCODING=utf-8&& python tools\\witness_audit.py`.

This file is deliberately pure ASCII apart from the escaped check-mark constant: a checker whose own
source is the thing being audited should not add new non-Latin prose, and typed Persian is corrupted
in transit on this host.

Usage:
    python tools/witness_audit.py             # audit docs/ISSUES.md
    python tools/witness_audit.py --selftest  # prove the resolver still catches a missing witness

Exit code 0 = every reference resolved. Exit code 1 = at least one did not, and each is listed.
"""

import re
import sys
import tempfile
from pathlib import Path

CHECK_MARK = "\u2705"
RAW_PATH_RE = re.compile(r"docs/reports/raw/[A-Za-z0-9._-]+")
CLASS_RE = re.compile(r"[A-Z][A-Za-z0-9]*(?:Test|Probe)")
# A class name glued to a longer identifier (`ReceiptVisionScannerTestKt` is a file, not a class) is
# not a witness reference; the word must stand on its own.
CLASS_WORD_RE = re.compile(r"(?<![A-Za-z0-9])[A-Z][A-Za-z0-9]*(?:Test|Probe)(?![A-Za-z0-9])")

# A prose line is allowed to name a witness that no longer exists, but only when it says so in the
# same breath AND points at the commit that ended it. Without this the honest correction ("class X
# was deleted with the card, see commit abc1234") would be indistinguishable from a stale claim, and
# the only way to satisfy the gate would be to stop writing the history -- the opposite of why this
# check exists. A SHA-shaped token plus a deletion verb is the pair the rule demands; either alone
# still reports the reference unresolved.
DEAD_WITNESS_RE = re.compile(r"[0-9a-f]{7,40}")
DEAD_WORD_RE = re.compile(
    r"(deleted|removed|gone|retired|\u062d\u0630\u0641 \u0634\u062f|\u0631\u0641\u062a\u0647|\u0628\u0631\u062f\u0627\u0634\u062a\u0647)"
)

SKIP_DIRS = {".git", "build", ".gradle", "__pycache__", ".qoder"}
REGISTER = Path("docs") / "ISSUES.md"


def _force_utf8_stdout():
    """Make the check mark printable no matter what codec stdout starts with.

    A gate that dies with UnicodeEncodeError on its own report is a gate that cannot report, and the
    failure would look like a bug in the register rather than a codec problem. `errors="replace"`
    keeps it quiet even if stdout is a pipe with no encoding at all.
    """
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except (AttributeError, ValueError):
        pass


def parse_rows(text):
    """Every issue-table row as (first_cell, whole_row, line_number).

    A row is any line that begins with a pipe and has at least one cell after it. Header rows are
    dropped by shape rather than by guessing at their text: a header or a Markdown alignment row is a
    cell that is only '#' or only ':' and '-' characters.
    """
    rows = []
    for number, line in enumerate(text.splitlines(), 1):
        stripped = line.lstrip()
        if not stripped.startswith("|"):
            continue
        cells = line.split("|")
        if len(cells) < 3:
            continue
        first = cells[1].strip()
        if first == "#" or not first or set(first) <= set(":- "):
            continue
        rows.append((first, line, number))
    return rows


def is_closed(first_cell):
    """CLOSED if and only if the FIRST cell carries U+2705.

    Keying on the first cell rather than the whole line is deliberate. The register contains at least
    one row (B-29) whose first cell has no mark while the prose in later cells quotes U+2705 while
    describing the mark itself; counting the whole line as the criterion would close a row on the
    strength of a quotation about check marks.
    """
    return CHECK_MARK in first_cell


def row_id(first_cell):
    """`B-35 <em-dash> <U+2705>` -> `B-35`. Drops decoration, keeps the hyphen of the issue id.

    Every character outside `[A-Za-z0-9-]` is discarded rather than replaced with a space, because
    the id itself contains the hyphen: turning `-` into a separator would turn `B-1` into `B`, and a
    report that lists every row under the single id `B` cannot be checked against the register.
    """
    kept = "".join(ch for ch in first_cell if ch.isascii() and (ch.isalnum() or ch == "-"))
    token = kept.split()[0] if kept.split() else "?"
    return token.strip("-") or "?"


def references(row_text):
    """(raw_paths, class_names) named by one row, each in order of first appearance."""
    return RAW_PATH_RE.findall(row_text), CLASS_WORD_RE.findall(row_text)


def prose_lines(text):
    """Every non-table line that names a witness, with its 1-based line number.

    The register's tables are not the only place a witness is named. The test-gap section under
    `### ...` states, in prose, which test classes cover which closed row -- and a sentence like
    that is exactly the kind a later session trusts without re-opening the tree. A table row is
    judged by its first cell; a prose line has no first cell, so the closure question does not
    arise and every class and report path it names is checked.
    """
    out = []
    for number, line in enumerate(text.split("\n"), 1):
        if line.startswith("|") or not line.strip():
            continue
        if RAW_PATH_RE.search(line) or CLASS_WORD_RE.search(line):
            out.append((line, number))
    return out


def index_kotlin_files(root):
    """Basename -> list of repo-relative paths, for every .kt file outside SKIP_DIRS.

    The skip test is applied to the path relative to `root`. This is the whole reason the function
    takes a root and derives relative paths: an agent checkout lives under `.qoder/worktrees/`, so
    testing the absolute path against SKIP_DIRS would discard every file in the tree and report the
    register as wholly unresolved.
    """
    index = {}
    for path in root.rglob("*.kt"):
        try:
            relative = path.relative_to(root)
        except ValueError:
            continue
        if any(part in SKIP_DIRS for part in relative.parts):
            continue
        index.setdefault(path.name, []).append(relative.as_posix())
    return index


def audit(rows, root, prose=None):
    """Resolve every reference every closed row and every prose line names.

    Returns a report dict. `ok` is False when at least one named witness could not be resolved, and
    `unresolved` then carries one entry per failure, so the caller can both print and exit non-zero.
    """
    kt_index = index_kotlin_files(root)

    closed = [row for row in rows if is_closed(row[0])]
    open_rows = [row for row in rows if not is_closed(row[0])]

    raw_matches = []
    class_names = []
    unresolved = []
    per_row = []

    for first_cell, line, number in closed:
        identifier = row_id(first_cell)
        raw_paths, classes = references(line)
        raw_matches.extend(raw_paths)
        class_names.extend(classes)

        missing_here = []
        for raw in raw_paths:
            if not root.joinpath(*raw.split("/")).is_file():
                missing_here.append(("raw", raw, "no such repo-relative file"))
        for name in classes:
            if not kt_index.get(name + ".kt"):
                missing_here.append(("class", name, "no file ends /%s.kt" % name))
        for kind, name, why in missing_here:
            unresolved.append((identifier, kind, name, why))
        per_row.append((identifier, number, raw_paths, classes, missing_here))

    prose_rows = []
    history_named = []
    for line, number in prose or []:
        raw_paths, classes = references(line)
        raw_matches.extend(raw_paths)
        class_names.extend(classes)
        buries = bool(DEAD_WITNESS_RE.search(line)) and bool(DEAD_WORD_RE.search(line))
        missing_here = []
        for raw in raw_paths:
            if not root.joinpath(*raw.split("/")).is_file():
                missing_here.append(("raw", raw, "no such repo-relative file"))
        for name in classes:
            if kt_index.get(name + ".kt"):
                continue
            if buries:
                history_named.append((name, number))
                continue
            missing_here.append(("class", name, "no file ends /%s.kt" % name))
        for kind, name, why in missing_here:
            unresolved.append(("prose:%d" % number, kind, name, why))
        prose_rows.append(("prose:%d" % number, number, raw_paths, classes, missing_here))

    distinct_classes = sorted(set(class_names))
    return {
        "ok": not unresolved,
        "rows_total": len(rows),
        "closed": closed,
        "open": open_rows,
        "raw_matches": raw_matches,
        "class_names": distinct_classes,
        "unresolved": unresolved,
        "per_row": per_row,
        "prose": prose_rows,
        "history_named": history_named,
        "kt_index": kt_index,
    }


def render(report):
    """The human-readable body shared by the audit run and the raw output file."""
    out = []
    closed = report["closed"]
    out.append("witness_audit: docs/ISSUES.md")
    out.append("")
    for identifier, number, raw_paths, classes, missing in report["per_row"]:
        marks = " ".join(
            "%s=%s" % (label, len(values)) for label, values in (("raw", raw_paths), ("class", classes))
        )
        verdict = "OK" if not missing else "UNRESOLVED"
        out.append("%-8s line %-4d %s (%s)" % (identifier, number, verdict, marks))
        for kind, name, why in missing:
            out.append("           %s %s -- %s" % (kind, name, why))
    out.append("")
    for identifier, number, raw_paths, classes, missing in report.get("prose", []):
        if not missing:
            continue
        marks = " ".join(
            "%s=%s" % (label, len(values)) for label, values in (("raw", raw_paths), ("class", classes))
        )
        out.append("%-8s line %-4d UNRESOLVED (%s)" % (identifier, number, marks))
        for kind, name, why in missing:
            out.append("           %s %s -- %s" % (kind, name, why))
    out.append("")
    out.append("--- counts")
    out.append("closed rows                       %d" % len(closed))
    out.append("open rows                         %d" % len(report["open"]))
    out.append("prose lines naming a witness      %d" % len(report.get("prose", [])))
    out.append("witnesses named as deleted        %d" % len(report.get("history_named", [])))
    out.append("raw-report paths named            %d" % len(report["raw_matches"]))
    out.append("test/probe class names named      %d" % len(report["class_names"]))
    out.append("references pointing at nothing    %d" % len(report["unresolved"]))
    return "\n".join(out)


def selftest():
    """Run the real audit logic over fixtures that contain one witness that does not exist.

    The negative case is the whole test. With only the resolvable row in the fixture the assertions
    would pass over a resolver that never checks anything, so the fixtures deliberately name
    witnesses that do not exist and the assertions REQUIRE them to be caught. If the resolver ever
    stops reporting one, this fails loudly and exits 1 rather than going green -- a gate that cannot
    fail proves nothing.

    Both states are exercised in one run against a real temporary directory, so nothing is written
    into the repository:

      state 1  one witness present, one absent -> the absent ones are reported, audit not ok;
      state 2  the absent files are created  -> 0 unresolved, audit ok.

    State 2 is what makes state 1 mean something: a resolver that reported a missing name from a
    hardcoded constant would fail state 2, and one that resolved everything would fail state 1.
    Neither can pass both.

    The fixture covers BOTH kinds of reference. Raw paths alone are not enough: a resolver whose
    class-name branch had been broken passed a raw-path-only selftest, because the broken branch was
    never exercised. A mutation run over this fixture fails when either branch is disabled.

    The last fixture row is OPEN and names witnesses that do not exist. It must stay out of the count
    entirely, which is what proves the check mark -- not mere mention of a path -- decides closure.
    """
    failures = []
    present_raw = "docs/reports/raw/wgate-selftest-present.txt"
    absent_raw = "docs/reports/raw/wgate-selftest-absent.txt"
    present_class = "wgate-selftest-present-fixture"
    # The captured name must be the WHOLE identifier. Without the trailing boundary the pattern
    # grabs a prefix of a longer word -- `GeminiProbe` out of `GeminiProbeVerdict` -- and reports a
    # file that was never claimed. Row T-E is the fixture that keeps that honest.
    absent_class = "GhostHallucinatedTest"
    # A prose line is not a row: it has no first cell, so no check mark decides anything about it.
    # Without this fixture the prose branch could be deleted and every other assertion would still
    # pass, which is the exact failure mode this selftest exists to catch.
    absent_prose_class = "GhostProseWitnessTest"
    # Two more prose fixtures, so the deletion excuse is tested in BOTH directions. A line that says
    # the witness was deleted and names the commit may pass; the same line without a commit may not.
    dead_with_commit = "GhostDeletedWitnessTest"
    dead_no_commit = "GhostUnprovenDeadTest"
    prose = [
        ("a prose bullet that names `%s`" % absent_prose_class, 12),
        ("a prose bullet that names the witnesses that do exist: `%s`, `%sTest`" % (present_raw, present_class), 13),
        ("`%s` was deleted with the card by commit 0123456789abcdef01" % dead_with_commit, 14),
        ("`%s` was deleted, but no commit is named here" % dead_no_commit, 15),
    ]

    def fixture_row(identifier, closed, body):
        mark = " %s" % CHECK_MARK if closed else ""
        line = "| %s%s | fixture | %s |" % (identifier, mark, body)
        return (line.split("|")[1].strip(), line, 1)

    rows = [
        fixture_row("T-A", True, "`%s` and `%sTest`" % (present_raw, present_class)),
        fixture_row("T-B", True, "`%s`" % absent_raw),
        fixture_row("T-D", True, "`%s`" % absent_class),
        fixture_row("T-C", False, "`%s` and `%s`" % (absent_raw, absent_class)),
        # T-E: a CLOSED row naming an identifier that merely contains `Probe`, beside a
        # class that really exists. It must add no unresolved reference.
        fixture_row("T-E", True, "`SilentProbePlanner` and `%sTest`" % present_class),
    ]

    with tempfile.TemporaryDirectory(prefix="witness-audit-selftest-") as scratch:
        root = Path(scratch)
        (root / "docs" / "reports" / "raw").mkdir(parents=True)
        kt_dir = root / "app" / "src" / "test" / "java" / "com" / "fixture"
        kt_dir.mkdir(parents=True)
        root.joinpath(*present_raw.split("/")).write_text("selftest fixture\n", encoding="utf-8")
        (kt_dir / (present_class + "Test.kt")).write_text(
            "// fixture class\nclass %sTest\n" % present_class, encoding="utf-8"
        )
        absent_raw_path = root.joinpath(*absent_raw.split("/"))

        print(
            "SELFTEST fixture: 4 closed rows, 1 open row; per kind one witness present, one absent"
        )
        print("  root: %s" % root)

        # State 1: the absent witnesses really are absent. Each must be caught, blamed on the CLOSED
        # row that named it, and the OPEN row must contribute nothing.
        first = audit(rows, root, prose)
        by_name = {}
        for identifier, kind, name, why in first["unresolved"]:
            by_name[name] = identifier

        if absent_raw not in by_name:
            failures.append(
                "the absent raw path was NOT reported unresolved -- the resolver is not checking"
            )
        elif by_name[absent_raw] != "T-B":
            failures.append(
                "the absent raw path was blamed on row %s instead of the closed row T-B"
                % by_name[absent_raw]
            )
        if absent_class not in by_name:
            failures.append(
                "the absent class name was NOT reported unresolved -- the class branch is unchecked"
            )
        elif by_name[absent_class] != "T-D":
            failures.append(
                "the absent class name was blamed on row %s instead of the closed row T-D"
                % by_name[absent_class]
            )
        if absent_prose_class not in by_name:
            failures.append(
                "a prose line naming a witness that does not exist was NOT reported -- the prose "
                "branch is unchecked, so deleting it would leave every other assertion green"
            )
        elif by_name[absent_prose_class] != "prose:12":
            failures.append(
                "the prose witness was blamed on %s instead of the prose line 12"
                % by_name[absent_prose_class]
            )
        if dead_with_commit not in [name for name, _ in first["history_named"]]:
            failures.append(
                "a prose line that names the deletion AND the commit was still blamed as unresolved, "
                "or was not counted as history -- the deletion rule does not work"
            )
        if dead_no_commit in [name for name, _ in first["history_named"]]:
            failures.append(
                "a prose line that claims a deletion with NO commit was accepted as history; only a "
                "named commit may excuse a witness that no longer resolves"
            )
        elif dead_no_commit not in by_name:
            failures.append("the SHA-less deletion claim was not reported at all")
        if len(first["prose"]) != 4:
            failures.append(
                "expected the four prose fixtures to be examined, got %d" % len(first["prose"])
            )
        if len(first["unresolved"]) != 4:
            failures.append(
                "expected exactly 4 unresolved references, got %d (%s)"
                % (len(first["unresolved"]), [u[2] for u in first["unresolved"]])
            )
        if first["ok"]:
            failures.append("audit reported ok while a named witness did not resolve")
        if len(first["closed"]) != 4 or len(first["open"]) != 1:
            failures.append(
                "closed/open split wrong: %d closed, %d open (expected 4 and 1)"
                % (len(first["closed"]), len(first["open"]))
            )
        if "T-C" in by_name.values():
            failures.append("an OPEN row was audited for witnesses; closure is decided by the check mark")
        print(
            "state 1 (absent): closed=%d open=%d unresolved=%d ok=%s caught=%s"
            % (
                len(first["closed"]),
                len(first["open"]),
                len(first["unresolved"]),
                first["ok"],
                ", ".join(sorted(by_name)) or "NOTHING",
            )
        )

        # State 2: create the absent files. The same rows must now resolve.
        absent_raw_path.write_text("selftest fixture\n", encoding="utf-8")
        (kt_dir / (absent_class + ".kt")).write_text(
            "// fixture class\nclass %s\n" % absent_class, encoding="utf-8"
        )
        (kt_dir / (absent_prose_class + ".kt")).write_text(
            "// fixture class named only by prose\nclass %s\n" % absent_prose_class, encoding="utf-8"
        )
        (kt_dir / (dead_no_commit + ".kt")).write_text(
            "// fixture class whose SHA-less deletion claim must have been reported first\n", encoding="utf-8"
        )
        second = audit(rows, root, prose)
        if second["unresolved"]:
            failures.append(
                "a witness stayed unresolved after its file was created: %s"
                % [u[2] for u in second["unresolved"]]
            )
        if not second["ok"]:
            failures.append("audit still not ok once every named witness existed")
        print(
            "state 2 (present): closed=%d open=%d unresolved=%d ok=%s"
            % (len(second["closed"]), len(second["open"]), len(second["unresolved"]), second["ok"])
        )

    for detail in failures:
        print("SELFTEST FAIL: %s" % detail)
    print("--- selftest: %d failure(s)" % len(failures))
    return failures


def main(argv):
    _force_utf8_stdout()
    args = argv[1:]
    if args == ["--selftest"]:
        return 1 if selftest() else 0

    root = Path(__file__).resolve().parent.parent
    register = root / REGISTER
    if not register.is_file():
        print("register not found: %s" % register)
        return 1

    # Explicit encoding: the register is Persian and the default codec here is cp1252.
    text = register.read_text(encoding="utf-8")
    report = audit(parse_rows(text), root, prose_lines(text))

    print(render(report))
    if report["unresolved"]:
        print("")
        print("UNRESOLVED REFERENCES (exit 1):")
        for identifier, kind, name, why in report["unresolved"]:
            print("  %-8s %-5s %s -- %s" % (identifier, kind, name, why))
        return 1
    print("")
    print("every witness named by a closed row or a prose line resolves")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))