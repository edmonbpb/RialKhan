#!/usr/bin/env python3
# -*- coding: ascii -*-
"""One command that prints, today, the numbers the documents quote from the document gates.

Why this exists
---------------
The prose in this repository quotes numbers that the gate scripts PRINT, and those quotes rot
in silence. Measured 2026-10-15: three quoted numbers were wrong at the same moment and no
check said anything. A ledger bullet claimed the witness gate prints "closed rows 90 / open
rows 14" when it prints 109 / 25. A plan called a 1074-citation run the ``--comments`` mode,
when ``--comments`` alone gives 725 and 1074 needs ``--root-docs --comments`` together. Another
said a count "did not move" at 3677 after it had moved to 3682. Re-establishing the real
digits cost eleven hand-run commands, so this tool makes that re-measuring one command and
stamps the digits instead of leaving them to memory.

Usage
-----
  python tools/live_counts.py [--selftest]

Read-only: runs the gates as subprocesses, prints one line per check, writes nothing.
"""

from __future__ import print_function

import argparse
import os
import re
import subprocess
import sys
import tempfile

# Derived from this file's own location -- never a hard-coded absolute path, because the
# checkout lives under a directory whose name contains a space on this host.
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

CITATION = ("tools/doc_citation_audit.py", "--known", "tools/doc_citation_known.txt")

RTL_LABELS = (
    ("findings count", "findings",
     r"^--- (\d+) finding\(s\) in \d+ file\(s\)\s*$", 1, None, None),
    ("file count", "files",
     r"^--- \d+ finding\(s\) in (\d+) file\(s\)\s*$", 1, None, None),
)

NAME_LABELS = (
    ("occurrence total", "occurrences",
     r"^doc_name_audit\b.*\boccurrences=(\d+)\b", 1, None, None),
    ("PRESENT", "PRESENT",
     r"^counts:.*\bPRESENT=(\d+)\b", 1, None, None),
    ("KNOWN", "KNOWN",
     r"^counts:.*\bKNOWN=(\d+)\b", 1, None, None),
    # The PASS verdict line is NOT used anywhere in this table: it is missing exactly when a
    # gate goes red, and a missing line must never be the reason a number reads as absent.
    ("unadjudicated", "unadjudicated",
     r"^findings: (\d+) unadjudicated name occurrence\(s\)", 1, None, None),
)

CITATION_LABELS = (
    ("citation total", "citations",
     r"^doc_citation_audit\b.*\bcitations=(\d+)\b", 1, None, None),
    ("KNOWN count", "known",
     r"^counts:.*\bKNOWN=(\d+)\b", 1, None, None),
)

WITNESS_LABELS = (
    ("closed rows", "closed_rows", r"^closed rows\s+(\d+)\s*$", 1, None, None),
    ("open rows", "open_rows", r"^open rows\s+(\d+)\s*$", 1, None, None),
    ("references pointing at nothing", "refs_pointing_at_nothing",
     r"^references pointing at nothing\s+(\d+)\s*$", 1, None, None),
)

ASK_LABELS = (
    ("asked", "asked", r"^closed rows whose ACCEPT asks the device:\s+(\d+)", 1, None, None),
    ("disclosed", "disclosed",
     r"^ +answer it: disclose the outstanding half\s+(\d+)", 1, None, None),
    ("citing-a-run", "citing_a_run",
     r"^ +answer it: cite a device run \(in its text, or a report it names\)\s+(\d+)",
     1, None, None),
    ("left-to-read-by-eye", "by_eye",
     r"^ +say neither -- read these by eye:\s+(\d+)", 1, None, None),
)

# The sweep prints its per-class tally as a dict repr, so a class that is absent from the
# tally really is zero. The line itself is the label: no tally line, no reading, and that is
# the loud failure. An absent key inside a tally that IS present is a measured zero.
SWEEP_LABELS = (
    ("UNBOUND count", "unbound",
     r"^\{\}$|^\{'[A-Z_]+': \d+(?:, '[A-Z_]+': \d+)*\}$", 0, r"'UNBOUND': (\d+)", "0"),
)

CENSUS_LABELS = (
    ("needle count", "needles", r"^summary: (\d+) needles over \d+ lists", 1, None, None),
    ("list count", "lists", r"^summary: \d+ needles over (\d+) lists", 1, None, None),
    ("needles-with-zero-carriers", "zero_carrier_needles",
     r"^summary: \d+ needles over \d+ lists, (\d+) with zero carriers", 1, None, None),
    ("report-file count", "report_files", r"^corpora:.*\b(\d+) report files\b", 1, None, None),
)

SWEEP_STATIC = (("always_exits_0", "yes"),)

# (key, (run, ...)) -- one line per key. A run is (prefix, argv, labels, statics); the prefix
# is what keeps the four citation modes from overwriting each other on the shared line.
CHECKS = (
    ("rtl", (("", ("tools/rtl_integrity.py",), RTL_LABELS, ()),)),
    ("name", (("", ("tools/doc_name_audit.py",), NAME_LABELS, ()),)),
    ("citation", (
        ("bare", CITATION, CITATION_LABELS, ()),
        ("root_docs", CITATION + ("--root-docs",), CITATION_LABELS, ()),
        ("comments", CITATION + ("--comments",), CITATION_LABELS, ()),
        ("root_docs_comments", CITATION + ("--root-docs", "--comments"),
         CITATION_LABELS, ()),
    )),
    ("witness", (("", ("tools/witness_audit.py",), WITNESS_LABELS, ()),)),
    ("ask", (("", ("tools/closed_row_ask_audit.py",), ASK_LABELS, ()),)),
    ("sweep", (("", ("tools/bare_pointer_sweep.py",), SWEEP_LABELS, SWEEP_STATIC),)),
    ("census", (("", ("tools/vocabulary_census.py",), CENSUS_LABELS, ()),)),
)


def to_ascii(text):
    """Never let a foreign byte reach a gate's own stdout on this host's cp1252 console."""
    return str(text).encode("ascii", "backslashreplace").decode("ascii")


def emit(line):
    sys.stdout.write(to_ascii(line) + "\n")
    sys.stdout.flush()


def run_tool(argv):
    """Run one gate from the repository root and return (exit code, whole output).

    stdout and stderr are merged and kept in full: one gate prints hundreds of lines and a
    label can sit anywhere in them, so nothing is truncated before matching. PYTHONIOENCODING
    is forced -- without it a gate that prints Persian dies on this console and the child's
    crash would be read as a measurement.
    """
    env = dict(os.environ)
    env["PYTHONIOENCODING"] = "utf-8"
    proc = subprocess.run([sys.executable] + list(argv), cwd=ROOT, env=env,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    text = proc.stdout.decode("utf-8", "replace")
    return proc.returncode, text


def grab(text, regex, group, inner, default):
    """The number one label printed, or None when that label was not read exactly once.

    Zero matches and two matches both come back None -- a checker that reported clean after
    reading nothing is the exact failure this tool exists to prevent, so "found nothing" is
    never allowed to look like "found zero". The value must also be all digits: an empty
    string is inside every string, which is how one gate once called all 25 rows disclosed.
    """
    pat = re.compile(regex)
    lines = [pat.match(line) for line in text.splitlines()]
    hits = [m for m in lines if m is not None]
    if len(hits) != 1:
        return None
    found = hits[0].group(group)
    if inner is not None:
        sub = re.search(inner, found)
        found = sub.group(1) if sub is not None else default
    if found is None or not str(found).isdigit():
        return None
    return str(found)


def render(key, runs, runner=run_tool):
    """One printed line for one check, plus every label that could not be read.

    Returns (line, unreadable_messages, died_messages). A caller that ignores the two lists
    has no verdict to give -- rc is not derived from the printed values here.
    """
    fields = []
    unreadable = []
    died = []
    for prefix, argv, labels, statics in runs:
        rc, text = runner(list(argv))
        for display, field, regex, group, inner, default in labels:
            value = grab(text, regex, group, inner, default)
            if value is None:
                unreadable.append("UNREADABLE %s %s" % (key, display))
                continue
            name = "%s_%s" % (prefix, field) if prefix else field
            fields.append("%s=%s" % (name, value))
        for name, value in statics:
            fields.append("%s=%s" % (name, value))
        rc_name = "%s_rc" % prefix if prefix else "rc"
        fields.append("%s=%d" % (rc_name, rc))
        if rc == 2:
            died.append("DIED %s %s rc=2 (%s)"
                        % (key, " ".join(argv[:2]), "the tool itself failed to run"))
    return key + "  " + "  ".join(fields), unreadable, died


def report(runner=run_tool):
    """Run every check, print one line per key in order, and return the exit code."""
    unreadable = []
    died = []
    for key, runs in CHECKS:
        line, missing, dead = render(key, runs, runner)
        emit(line)
        unreadable.extend(missing)
        died.extend(dead)
    for message in unreadable:
        emit(message)
    for message in died:
        emit(message)
    if unreadable or died:
        emit("verdict: %d label(s) unread, %d run(s) exited 2 -- a number read from nothing "
             "is not a number" % (len(unreadable), len(died)))
        return 1
    emit("verdict: every label was read on every tool")
    return 0


# ------------------------------------------------------------------- selftest --

WITNESS_FIXTURE = """witness_audit: docs/ISSUES.md
B-1     line 12  OK (raw=1 class=0)

--- counts
closed rows                       109
open rows                         25
prose lines naming a witness      16
references pointing at nothing    0
"""

# Same text, one label renamed -- the shape a stale document quote would leave behind.
WITNESS_MUTATED = WITNESS_FIXTURE.replace("closed rows  ", "closed rows today: ")

RTL_FIXTURE = "--- 0 finding(s) in 743 file(s)\n"

NAME_FIXTURE = """doc_name_audit  root=.  documents=10  occurrences=3682  names=1855
counts: ABSENT_UNADJUDICATED=0  KNOWN=219  PRESENT=3463
findings: 0 unadjudicated name occurrence(s)
excused: 219 occurrence(s) carry a written adjudication
"""

CITATION_FIXTURE = """doc_citation_audit  root=.  doc_files=8  citations=594
counts: MISSING_FILE=0  BAD_LINE=0  KNOWN=95  OK=499
PASS 594 citations, 95 adjudicated as KNOWN
"""

ASK_FIXTURE = """closed rows whose ACCEPT asks the device:                 30
  answer it: disclose the outstanding half                13
  answer it: cite a device run (in its text, or a report it names) 16
  say neither -- read these by eye:                         1  B-60(L142)
  disclosures resting on the two ordinary words alone:      3  B-22 B-44 B-50
"""

SWEEP_FIXTURE = """silent pointers examined: 53

reported: 4 of 53 (objective classes only)
{'UNBOUND': 4}

note: this sweep reports and never decides
"""

CENSUS_FIXTURE = """vocabulary_census: carrier count for the hand-typed word lists
corpora: 10 audited documents, 109 closed-row ACCEPT cells, 503 report files
doc_name_audit.ABSENT_PERSIAN -- 12 needles -- ground: documents (10 texts)
summary: 77 needles over 7 lists, 0 with zero carriers, 0 exact duplicates
exit: 0 -- every needle carries something
"""


def source_purity(path):
    """(bytes above 127, total bytes) -- the house ASCII rule, checked against itself."""
    with open(path, "rb") as handle:
        raw = handle.read()
    return len([b for b in bytearray(raw) if b > 127]), len(raw)


def strip_number_line(text, label):
    """The same line, label kept, number gone -- built from the fixture, never retyped.

    Hand-counting the gate's right-aligned padding is how a mutation test comes to mutate
    nothing at all, so the line is rebuilt from the label prefix instead of copied out.
    """
    kept = []
    for line in text.splitlines():
        if line.startswith(label):
            line = label + " " * 10
        kept.append(line)
    return "\n".join(kept)


def run_selftest():
    """Both directions, on throwaway text: a good line yields its digits, a bad one yields rc 1.

    Nothing here runs the real gates (that is the minute-long part) and nothing is written
    inside the repository -- the one file the suite creates is under the OS temp directory.
    """
    results = []

    def that(name, ok, detail=""):
        results.append((name, bool(ok), detail))

    # (a) well-formed captured lines yield the right numbers.
    that("witness fixture reads closed rows 109",
         grab(WITNESS_FIXTURE, r"^closed rows\s+(\d+)\s*$", 1, None, None) == "109",
         str(grab(WITNESS_FIXTURE, r"^closed rows\s+(\d+)\s*$", 1, None, None)))
    that("witness fixture reads open rows 25",
         grab(WITNESS_FIXTURE, r"^open rows\s+(\d+)\s*$", 1, None, None) == "25")
    that("witness fixture reads references pointing at nothing 0",
         grab(WITNESS_FIXTURE, r"^references pointing at nothing\s+(\d+)\s*$",
              1, None, None) == "0")
    # A real zero must survive: "0 finding(s)" is a measurement, not a missing label.
    that("rtl fixture reads a genuine zero as zero, not as absent",
         grab(RTL_FIXTURE, r"^--- (\d+) finding\(s\) in \d+ file\(s\)\s*$", 1,
              None, None) == "0")
    that("rtl fixture reads the file count 743",
         grab(RTL_FIXTURE, r"^--- \d+ finding\(s\) in (\d+) file\(s\)\s*$", 1,
              None, None) == "743")
    that("name fixture reads occurrence total 3682",
         grab(NAME_FIXTURE, r"^doc_name_audit\b.*\boccurrences=(\d+)\b", 1, None, None)
         == "3682")
    that("name fixture reads PRESENT 3463 and KNOWN 219",
         grab(NAME_FIXTURE, r"^counts:.*\bPRESENT=(\d+)\b", 1, None, None) == "3463"
         and grab(NAME_FIXTURE, r"^counts:.*\bKNOWN=(\d+)\b", 1, None, None) == "219")
    that("name fixture reads unadjudicated 0",
         grab(NAME_FIXTURE, r"^findings: (\d+) unadjudicated name occurrence\(s\)",
              1, None, None) == "0")
    that("citation fixture reads total 594 and KNOWN 95",
         grab(CITATION_FIXTURE, r"^doc_citation_audit\b.*\bcitations=(\d+)\b", 1, None,
              None) == "594"
         and grab(CITATION_FIXTURE, r"^counts:.*\bKNOWN=(\d+)\b", 1, None, None) == "95")
    that("ask fixture reads all four of its numbers",
         [grab(ASK_FIXTURE, regex, 1, None, None) for (_, _, regex, _, _, _) in ASK_LABELS]
         == ["30", "13", "16", "1"],
         str([grab(ASK_FIXTURE, regex, 1, None, None)
              for (_, _, regex, _, _, _) in ASK_LABELS]))
    that("sweep tally reads UNBOUND 4",
         grab(SWEEP_FIXTURE, SWEEP_LABELS[0][2], SWEEP_LABELS[0][3],
              SWEEP_LABELS[0][4], SWEEP_LABELS[0][5]) == "4")
    that("sweep tally that is empty really means zero reported",
         grab("x\n{}\ny\n", SWEEP_LABELS[0][2], SWEEP_LABELS[0][3],
              SWEEP_LABELS[0][4], SWEEP_LABELS[0][5]) == "0")
    that("census fixture reads needles, lists, zero carriers and report files",
         [grab(CENSUS_FIXTURE, regex, group, None, None)
          for (_, _, regex, group, _, _) in CENSUS_LABELS] == ["77", "7", "0", "503"],
         str([grab(CENSUS_FIXTURE, regex, group, None, None)
              for (_, _, regex, group, _, _) in CENSUS_LABELS]))

    # (b) a mutated or renamed label cannot be read -- and the run that reads it must go red.
    that("a renamed witness label reads as nothing",
         grab(WITNESS_MUTATED, r"^closed rows\s+(\d+)\s*$", 1, None, None) is None,
         "closed rows was renamed to 'closed rows today:'")
    that("a witness label with its number removed reads as nothing",
         grab(strip_number_line(WITNESS_FIXTURE, "closed rows"),
              r"^closed rows\s+(\d+)\s*$", 1, None, None) is None,
         strip_number_line(WITNESS_FIXTURE, "closed rows").splitlines()[4])
    that("the same mutation on the open-rows label reads as nothing",
         grab(strip_number_line(WITNESS_FIXTURE, "open rows"),
              r"^open rows\s+(\d+)\s*$", 1, None, None) is None)
    that("empty tool output reads as nothing, not as zero",
         grab("", r"^--- (\d+) finding\(s\) in \d+ file\(s\)\s*$", 1, None, None) is None)
    that("a renamed name counts label reads as nothing",
         grab(NAME_FIXTURE.replace("counts:", "tally:"),
              r"^counts:.*\bPRESENT=(\d+)\b", 1, None, None) is None)
    that("a citation header without a citations= field reads as nothing",
         grab(CITATION_FIXTURE.replace("citations=594", "pointers=594"),
              r"^doc_citation_audit\b.*\bcitations=(\d+)\b", 1, None, None) is None)
    that("a renamed ask by-eye label reads as nothing",
         grab(ASK_FIXTURE.replace("say neither -- read these by eye:",
                                  "say neither -- read by eye:"),
              r"^ +say neither -- read these by eye:\s+(\d+)", 1, None, None) is None)
    that("a sweep output with no tally line reads as nothing",
         grab(SWEEP_FIXTURE.replace("{'UNBOUND': 4}", "tally unavailable"),
              SWEEP_LABELS[0][2], SWEEP_LABELS[0][3], SWEEP_LABELS[0][4],
              SWEEP_LABELS[0][5]) is None)
    that("a census summary missing its report-file clause reads as nothing",
         grab(CENSUS_FIXTURE.replace("503 report files", "a pile of report files"),
              r"^corpora:.*\b(\d+) report files\b", 1, None, None) is None)
    that("a label printed on two lines is ambiguous, so it reads as nothing",
         grab(WITNESS_FIXTURE + "closed rows                       7\n",
              r"^closed rows\s+(\d+)\s*$", 1, None, None) is None)
    # The "0" case again from the other side: a label whose number is simply gone must not
    # be read as an empty string, because an empty string is inside every string.
    that("a label whose number came back empty is refused",
         grab("closed rows                       \n", r"^closed rows\s*(\d*)\s*$", 1,
              None, None) is None)
    that("a non-digit where a number is expected reads as nothing",
         grab("closed rows                      many\n",
              r"^closed rows\s+(\S+)\s*$", 1, None, None) is None)

    # The branch that matters most: UNREADABLE cannot be printed and still exit 0.
    good, bad, dead = render("witness", (("", ("fixture",), WITNESS_LABELS, ()),),
                             runner=lambda argv: (0, WITNESS_FIXTURE))
    that("a good fixture renders a line with all three witness numbers",
         "closed_rows=109" in good and "open_rows=25" in good
         and "refs_pointing_at_nothing=0" in good and not bad and not dead, good)
    line_mutated, missing, dead_mutated = render(
        "witness", (("", ("fixture",), WITNESS_LABELS, ()),),
        runner=lambda argv: (0, WITNESS_MUTATED))
    that("a renamed label yields the UNREADABLE line naming key and label",
         missing == ["UNREADABLE witness closed rows"], str(missing) + " | " + line_mutated)
    that("the four citation modes keep four separate rc fields on one line",
         all(("%s_rc=0" % p) in render(
             "citation", tuple((p, ("x",), (), ()) for p in
                               ("bare", "root_docs", "comments", "root_docs_comments")),
             runner=lambda argv: (0, ""))[0] for p in
             ("bare", "root_docs", "comments", "root_docs_comments")))

    # End to end through the real runner path: a child process, argv as a list, cwd, encoding.
    def fake_good(argv):
        return run_tool(["-c", "import sys; sys.stdout.write(%r)" % WITNESS_FIXTURE])

    rc_good_line, rc_good_missing, rc_good_dead = render(
        "witness", (("", ("-c",), WITNESS_LABELS, ()),), runner=fake_good)
    that("a real subprocess run is matched the same way as a fixture",
         not rc_good_missing and "closed_rows=109" in rc_good_line and not rc_good_dead,
         rc_good_line)

    def fake_missing(argv):
        return run_tool(["-c", "print('witness_audit: nothing of the sort')"])

    _, missing2, dead2 = render("witness", (("", ("-c",), WITNESS_LABELS, ()),),
                               runner=fake_missing)
    that("a real subprocess that prints no label yields three UNREADABLE lines",
         len(missing2) == 3 and not dead2, str(missing2))

    def fake_died(argv):
        return run_tool(["-c", "import sys; sys.exit(2)"])

    _, missing3, dead3 = render("witness", (("", ("-c",), WITNESS_LABELS, ()),),
                                runner=fake_died)
    that("a run that exits 2 is reported as a tool that died", len(dead3) == 1, str(dead3))

    # One throwaway file under the OS temp directory -- never inside the repository.
    temp_dir = tempfile.mkdtemp(prefix="live_counts_")
    temp_path = os.path.join(temp_dir, "witness_output.txt")
    try:
        with open(temp_path, "wb") as handle:
            handle.write(WITNESS_FIXTURE.encode("utf-8"))
        with open(temp_path, "rb") as handle:
            from_disk = handle.read().decode("utf-8", "replace")
        that("a fixture written under the temp dir reads back and still matches",
             grab(from_disk, r"^closed rows\s+(\d+)\s*$", 1, None, None) == "109", temp_path)
    finally:
        os.remove(temp_path)
        os.rmdir(temp_dir)

    above, total = source_purity(os.path.abspath(__file__))
    that("this file is pure ASCII (%d bytes, %d above 127)" % (total, above), above == 0,
         "%d bytes above 127" % above)
    that("this tool derives its root from its own location, not a hard-coded path",
         os.path.isdir(os.path.join(ROOT, "tools"))
         and os.path.isfile(os.path.join(ROOT, "tools", "doc_name_audit.py")), ROOT)
    that("the check table is the seven keys in the documented order",
         [key for key, _ in CHECKS] == ["rtl", "name", "citation", "witness", "ask",
                                         "sweep", "census"], str([k for k, _ in CHECKS]))

    failed = 0
    for name, ok, detail in results:
        if not ok:
            failed += 1
            emit("FAIL  %s  -- %s" % (name, to_ascii(str(detail))[:200]))
    emit("selftest: %d assertion(s), %d failed" % (len(results), failed))
    if failed:
        emit("verdict: a matcher that cannot fail on a renamed label is not a matcher.")
        return 1
    emit("selftest PASS: well-formed lines yielded their digits and broken labels were "
         "refused, both directions seen")
    return 0


def main():
    parser = argparse.ArgumentParser(
        prog="live_counts.py",
        description="Print the numbers the document gates actually print, today, in one run.",
        add_help=True)
    parser.add_argument("--selftest", action="store_true",
                        help="the falsifiable checks, in both directions; exit 1 on any failure")
    args = parser.parse_args()
    if args.selftest:
        return run_selftest()
    return report()


if __name__ == "__main__":
    sys.exit(main())
