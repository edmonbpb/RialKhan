#!/usr/bin/env python3
# -*- coding: ascii -*-
"""Carrier census: how many real sentences of this repository write each gate's hand-typed needle.

Why this file has to exist
--------------------------
Three gates decide whether a waiver is honest by looking for a WORD out of a hand-typed list:
``doc_name_audit`` (the Persian/English absence phrases), ``doc_citation_audit`` (the class-(c)
"this number is the state before the change" premises) and ``closed_row_ask_audit`` (the device
ask, the disclosure words, the run marks). On 2026-10-15 two of those lists were audited and found
to carry needles that no real sentence writes: one Persian word typed with a wrong codepoint
(U+0681 where U+0686 belongs), one with a letter missing, one an exact duplicate of another entry,
and four English/adb command names nobody ever wrote. A dead needle does not crash anything -- it
LOOKS like coverage. So a claim that should be excused stays red, or a claim that should NOT be
excused gets excused through some other phrase, and nobody notices either way.

Two of the gates already guard their own lists, each only as far as its own rules allow:
``doc_name_audit --selftest`` counts ``ABSENT_PERSIAN`` over the corpus it really audits (see the
block "every marker is a sentence this corpus really writes"), and ``doc_citation_audit``
deliberately refuses to read ``docs/`` inside its selftest -- its FIX-7 comment above
``TABLE_FIXTURES`` says a real-docs assertion would go red on someone else's commit while the
controller edits the register. That gate's ``CLASS_C_MARKERS`` therefore cannot be counted there
at all. This tool is the other half: a SEPARATE, operator-run command that counts every list
against the ground it is actually matched on, so the list owner gets the number BEFORE editing the
list, and no gate becomes dependent on today's prose.

What it counts, and on which ground (read the gate, not the comment)
-------------------------------------------------------------------
  doc_name_audit.ABSENT_PERSIAN        the audited documents, via doc_name_audit.build_corpus
  doc_name_audit.ABSENT_ENGLISH_RE     the same corpus, counted as the gate matches: one
                                       word-boundary, case-insensitive regex per alternative
  doc_citation_audit.CLASS_C_MARKERS   the same corpus (both gates use it as an absence premise)
  closed_row_ask_audit.DEV             ONLY the ACCEPT cell (the 6th pipe field) of a closed row
                                       (first cell holds the check mark) of docs/ISSUES.md
  closed_row_ask_audit.DISC / EVID     ONLY the whole text of the rows that survive the DEV
                                       filter -- the device-asked closed rows. Not the register
                                       at large: four marks once measured 2/7/5/18 hits
                                       register-wide and ZERO there, which is exactly how a dead
                                       needle hides.
  closed_row_ask_audit.RUN_MARKS       the bodies of the files under docs/reports whose extension
                                       is in closed_row_ask_audit.RUN_EXTS

Commands
--------
  python tools/vocabulary_census.py             count every needle on its own ground, cross-check
                                                the device-asked rows against the gate itself,
                                                exit 1 on any zero-carrier needle, else 0
  python tools/vocabulary_census.py --probe-dead
                                                add one deliberately mis-coded needle to every
                                                list and show that the exit status really bites
  python tools/vocabulary_census.py --selftest  the falsifiable checks, in both directions; exit 1
                                                on any failed assertion
  python tools/vocabulary_census.py --root DIR  census another checkout

WHAT THIS IS NOT: it is not a gate. It changes no document, writes nothing into this repository,
and is wired into no other tool -- no commit, no build and no release path runs it. It is the
command to run BEFORE editing a word list, and the command to run when a waiver behaves oddly and
someone needs to know whether the phrase in the list is one anybody ever wrote. It does not judge
Persian spelling, does not decide whether a waiver is honest, and its counts are a fact about
today's prose, not a promise about tomorrow's: a needle that is alive now can be killed by one
edited row, which is why the count is printed and not remembered.

Exit status: 1 when any needle has zero carriers, 0 when every needle carries something, 2 on a
bad invocation or unreadable input. Exact duplicates inside a list are flagged by name in the
summary but do not by themselves change the exit code, because the exit rule the register's gates
use is the zero-carrier rule.

Run it from the repository root: the gates it reads resolve ``docs/`` relative to the working
directory, and this census passes the same directory to the cross-check subprocess so that the
two counts are of the same ground.
"""

import argparse
import ast
import io
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, os.pardir))
TOOLS_DIR = os.path.join(REPO, "tools")
if not os.path.isdir(TOOLS_DIR):
    TOOLS_DIR = "tools"
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

try:
    # Both gates guard their main() with ``if __name__ == "__main__"``, so importing them costs
    # nothing and gives the census the very tuples the gates match, not a copy of them.
    import doc_citation_audit as dca
    import doc_name_audit as dna
except Exception as exc:                                    # noqa: BLE001
    dca = dna = None
    GATE_IMPORT_ERROR = "%s: %s" % (type(exc).__name__, exc)
else:
    GATE_IMPORT_ERROR = None

CRA_SOURCE = os.path.join(TOOLS_DIR, "closed_row_ask_audit.py")
# closed_row_ask_audit is NOT imported, on purpose: from the line that opens the register it runs
# its whole report (passes one, two and three, then every print) at import time, so importing it
# to read a list would also print someone else's verdict and cost a second walk of the tree. The
# names needed here are therefore taken from the part of the file ABOVE that line, exec'd into a
# private dict, and the two literals that live below it are read out of the source text instead.
CRA_CUT = "raw = io.open(ISS"

# The ground each list is actually matched on. Two lists share a ground; no list is censused on
# text the gate never looks at -- that was the second bug of 2026-10-15.
LISTS = (
    ("doc_name_audit.ABSENT_PERSIAN", "documents"),
    ("doc_name_audit.ABSENT_ENGLISH_RE", "documents"),
    ("doc_citation_audit.CLASS_C_MARKERS", "documents"),
    ("closed_row_ask_audit.DEV", "accept"),
    ("closed_row_ask_audit.DISC", "asked"),
    ("closed_row_ask_audit.EVID", "asked"),
    ("closed_row_ask_audit.RUN_MARKS", "reports"),
)


def emit(text):
    """ASCII-only stdout, so a cp1252 console prints the whole census instead of dying mid-line.

    The gate's own ``to_ascii`` is used whenever the import worked. The one-line fallback exists
    only for the error path where the gate is missing and there is no helper to borrow, so an
    import failure can still be reported -- it is not a second implementation of the census.
    """
    if dca is not None:
        text = dca.to_ascii(text)
    else:
        text = text.encode("ascii", "replace").decode("ascii")
    sys.stdout.write(text + "\n")


def codepoints(text):
    """U+062A+U+063G... -- the form that shows a wrong letter to someone who cannot read Persian."""
    return "+".join("U+%04X" % ord(ch) for ch in text)


# ------------------------------------------------------------------ the lists --

def console_state():
    return (getattr(sys.stdout, "encoding", None), getattr(sys.stdout, "errors", None))


def restore_console(before):
    """Put the console back the way the operator had it.

    ``sys.stdout.reconfigure`` mutates the live stream rather than swapping the object, so an
    identity check cannot undo it and the census would silently leave the operator's console on
    the gate's UTF-8/replace setting. The state is captured and written back by name.
    """
    if console_state() == before or not before[0]:
        return
    try:
        sys.stdout.reconfigure(encoding=before[0], errors=before[1])
    except (AttributeError, ValueError):
        pass


def slice_cra_constants(path):
    """DEV / DISC / EVID / DISCLOSED_BY / DONE out of closed_row_ask_audit without running it."""
    src = io.open(path, encoding="utf-8").read()
    at = src.index(CRA_CUT)
    names = {}
    before = console_state()
    try:
        # The slice still holds the gate's own stdout reconfigure call (it prints Persian verdict
        # lines and refuses to die on a cp1252 console). This census prints ASCII and the host
        # codepage is the operator's choice, so the console is handed back as it was found.
        exec(compile(src[:at], CRA_SOURCE + "#slice", "exec"),
             {"__name__": "vocabulary_census_sliced", "__file__": path,
              "io": io, "os": os, "re": re, "sys": sys, "builtins": __builtins__}, names)
    finally:
        restore_console(before)
    missing = [n for n in ("DEV", "DISC", "EVID", "DISCLOSED_BY", "DONE") if n not in names]
    if missing:
        raise ValueError("closed_row_ask_audit slice lost its way: no %s before %r"
                         % (", ".join(missing), CRA_CUT))
    return src, names


def literal_from(src, name):
    """One module-level list/tuple literal, read out of the source and unescaped by the parser.

    RUN_MARKS and RUN_EXTS both live BELOW the cut line, so the exec slice cannot reach them and
    they are pulled out here instead. ``ast.literal_eval`` is what unescapes a ``\\u00e9``-style
    sequence the same way the gate's own source does, which keeps this file free of hand-typed
    RTL: the needle bytes travel from the gate's text to the census without ever being written here.
    """
    for opener, closer in (("[", "]"), ("(", ")")):
        match = re.search(r"^%s\s*=\s*%s.*?%s$" % (name, re.escape(opener), re.escape(closer)),
                          src, re.MULTILINE | re.DOTALL)
        if match:
            value = ast.literal_eval(match.group(0).split("=", 1)[1].strip())
            return list(value) if isinstance(value, tuple) else value
    raise ValueError("%s not found in %s -- the gate's source shape changed" % (name, CRA_SOURCE))


def english_alternatives(pattern):
    """What ``ABSENT_ENGLISH_RE`` really matches, one entry per alternative.

    The gate searches the compiled pattern over a cell or a line, case-insensitively and at word
    boundaries, so the census counts the same way: one boundary-anchored regex per alternative.
    Counting the TEXT "zero\\s+hits" as a literal substring would report a live needle dead for the
    wrong reason -- the pattern means "zero", any run of spaces, "hits".
    """
    match = re.match(r"^\\b\((.*)\)\\b$", pattern)
    if not match:
        return None
    return [(alt, re.compile(r"\b(?:%s)\b" % alt, re.IGNORECASE))
            for alt in match.group(1).split("|")]


# ------------------------------------------------------------------ the ground --

def split_rows(raw):
    """The register's own line rule, copied from closed_row_ask_audit (CRLF or LF, not both)."""
    return raw.split("\r\n" if "\r\n" in raw else "\n")


def accept_cells(lines, done):
    """The ACCEPT column (6th pipe field) of every closed row -- the ground the DEV list stands on."""
    cells = []
    for row in lines:
        c = row.split("|")
        if row.startswith("| ") and len(c) >= 6 and done in c[1]:
            cells.append(c[5])
    return cells


def device_asked_rows(lines, done, dev):
    """The closed rows whose ACCEPT cell holds a device word -- the DISC/EVID ground."""
    out = []
    for row in lines:
        c = row.split("|")
        if not row.startswith("| ") or len(c) < 6 or done not in c[1]:
            continue
        if [d for d in dev if d in c[5].strip()]:
            out.append(row)
    return out


def read_reports(root, exts):
    """Every report body a row could name, under the gate's own extension list and size cap."""
    bodies, paths = [], []
    base_dir = os.path.join(root, "docs", "reports")
    if not os.path.isdir(base_dir):
        raise IOError("no reports directory at %s" % base_dir)
    for base, _sub, names in os.walk(base_dir):
        for nm in sorted(names):
            if not nm.lower().endswith(tuple(exts)):
                continue
            path = os.path.join(base, nm)
            try:
                if os.path.getsize(path) >= 8 * 1024 * 1024:
                    continue
                bodies.append(io.open(path, encoding="utf-8", errors="replace").read())
            except OSError:
                continue
            paths.append(path)
    return bodies, paths


def build_grounds(root):
    """(grounds, sizes) for the four grounds, read read-only from the checkout at ``root``."""
    doc_paths, missing = dna.build_corpus(root)
    if missing:
        raise IOError("corpus documents missing under %s: %s" % (root, ", ".join(missing)))
    if not doc_paths:
        raise IOError("no audited documents under %s" % root)
    documents = [io.open(p, encoding="utf-8", errors="replace").read() for p in doc_paths]

    _src, names = slice_cra_constants(CRA_SOURCE)
    done, dev = names["DONE"], names["DEV"]
    iss_path = os.path.join(root, "docs", "ISSUES.md")
    if not os.path.isfile(iss_path):
        raise IOError("no register at %s" % iss_path)
    lines = split_rows(io.open(iss_path, encoding="utf-8").read())
    cells = accept_cells(lines, done)
    asked = device_asked_rows(lines, done, dev)

    exts = literal_from(_src, "RUN_EXTS")
    reports, _paths = read_reports(root, exts)
    grounds = {"documents": documents, "accept": cells, "asked": asked, "reports": reports}
    sizes = {"documents": len(documents), "accept": len(cells),
             "asked": len(asked), "reports": len(reports)}
    if not reports:
        raise IOError("no report files with extensions %s under %s"
                      % (", ".join(exts), os.path.join(root, "docs", "reports")))
    return grounds, sizes


# -------------------------------------------------------------------- census --

def count_carriers(needle, bodies, regex=None):
    """How many times this exact needle is written across the ground. Case-sensitive, like the pass."""
    if regex is not None:
        return sum(len(regex.findall(body)) for body in bodies)
    return sum(body.count(needle) for body in bodies)


def miscode(needle):
    """A live needle with one U+0648 inserted inside its second word -- the 2026-10-15 defect shape.

    Built with chr() from an imported needle, never typed: this file is pure ASCII on purpose, and
    a hand-typed RTL needle is how the bug entered the checker that was supposed to catch it. A
    needle with no space in it (a single word, or "1080x") gets the letter at offset 2 instead,
    which is the same one-letter-inside-a-real-word shape that made two markers carry nothing.
    """
    space = needle.find(" ")
    at = space + 2 if 0 <= space and space + 2 <= len(needle) else 2
    return needle[:at] + chr(0x0648) + needle[at:]


def census(name, needles, bodies, extra_dead=()):
    """Count one list on its own ground; flag exact duplicates and injected probe needles."""
    rows, seen = [], {}
    for entry in list(needles) + list(extra_dead):
        needle, regex = (entry, None) if isinstance(entry, str) else entry
        carriers = count_carriers(needle, bodies, regex)
        duplicate = needle in seen
        seen.setdefault(needle, True)
        rows.append({"list": name, "needle": needle, "regex": regex is not None,
                     "carriers": carriers, "duplicate": duplicate})
    return rows


def label(row):
    """One printed line per needle: safe ASCII rendering, codepoints, and the carrier count."""
    mark = "DEAD" if row["carriers"] == 0 else ("DUPLICATE" if row["duplicate"] else "live")
    shown = dca.to_ascii(row["needle"])
    if len(shown) > 34:
        shown = shown[:33] + "~"
    return "%-9s %7d  %-36s  %s%s" % (
        mark, row["carriers"], repr(shown), codepoints(row["needle"]),
        "  [matched as a word-boundary regex]" if row["regex"] else "")


def collect_lists():
    """The seven lists exactly as the gates hold them."""
    _src, names = slice_cra_constants(CRA_SOURCE)
    alternatives = english_alternatives(dna.ABSENT_ENGLISH_RE.pattern)
    if alternatives is None:
        raise ValueError("cannot recover the alternatives from %r -- the English pattern changed "
                         "shape and the census would silently count nothing"
                         % dna.ABSENT_ENGLISH_RE.pattern)
    return {
        "doc_name_audit.ABSENT_PERSIAN": [(m, None) for m in dna.ABSENT_PERSIAN],
        "doc_name_audit.ABSENT_ENGLISH_RE": alternatives,
        "doc_citation_audit.CLASS_C_MARKERS": [(m, None) for m in dca.CLASS_C_MARKERS],
        "closed_row_ask_audit.DEV": [(m, None) for m in names["DEV"]],
        "closed_row_ask_audit.DISC": [(m, None) for m in names["DISC"]],
        "closed_row_ask_audit.EVID": [(m, None) for m in names["EVID"]],
        "closed_row_ask_audit.RUN_MARKS": [(m, None) for m in literal_from(_src, "RUN_MARKS")],
    }


# --------------------------------------------------------------- cross-check --

CROSS_PINS = (
    ("closed rows whose ACCEPT asks the device", "asked"),
    ("answer it: disclose the outstanding half", "disclosed"),
    ("answer it: cite a device run", "evidenced"),
    ("say neither", "silent"),
)


def cross_check(root):
    """Run the gate itself and read its four counts back; never invent them.

    Returns (numbers, note). ``numbers`` is None when the check did not happen: a missing check
    must not be able to read as a passing one, so the caller prints that out loud.
    """
    try:
        proc = subprocess.run([sys.executable, os.path.join("tools", "closed_row_ask_audit.py")],
                              cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    except (OSError, ValueError) as exc:
        return None, ("cross-check DID NOT RUN: closed_row_ask_audit.py could not be started (%s)"
                      % exc)
    out = proc.stdout.decode("utf-8", "replace")
    if proc.returncode != 0:
        return None, ("cross-check DID NOT RUN: closed_row_ask_audit.py exited %d, tail: %s"
                      % (proc.returncode, " / ".join(out.strip().splitlines()[-2:])[:200]))
    numbers = {}
    for line in out.splitlines():
        for prefix, key in CROSS_PINS:
            stripped = line.strip()
            if stripped.startswith(prefix) and key not in numbers:
                # The number is whatever follows the label, NOT the first colon-digit pair in the
                # line: three of these four labels have their own colon in the wording ("answer
                # it: disclose ..."), so a colon-anchored read found nothing and the cross-check
                # silently reported two of four lines missing -- a check that never happened.
                hit = re.search(r"\d+", stripped[len(prefix):])
                if hit:
                    numbers[key] = int(hit.group(0))
    if len(numbers) != len(CROSS_PINS):
        return None, ("cross-check DID NOT RUN: only %d of %d verdict lines were printed (%s)"
                      % (len(numbers), len(CROSS_PINS), ", ".join(sorted(numbers))))
    return numbers, "cross-check ran: gate says asked %d, disclose %d, cite a device run %d, " \
                    "say neither %d" % (numbers["asked"], numbers["disclosed"],
                                        numbers["evidenced"], numbers["silent"])


# ---------------------------------------------------------------------- main --

def source_purity(path):
    """(bytes above 127, total bytes) of this file's own source -- the ASCII claim, measured."""
    raw = io.open(path, "rb").read()
    return len([b for b in raw if b > 127]), len(raw)


def report(root, probe_dead=False):
    """Census every list on its ground, cross-check, print the summary. Returns a fact bundle."""
    grounds, sizes = build_grounds(root)
    lists = collect_lists()
    bad_bytes, total = source_purity(os.path.abspath(__file__))

    emit("vocabulary_census: carrier count for the hand-typed word lists of three document gates")
    emit("root: %s   this file: %d bytes, %d of them above 127 (must be 0)"
         % (root, total, bad_bytes))
    emit("corpora: %d audited documents, %d closed-row ACCEPT cells, %d device-asked closed rows, "
         "%d report files" % (sizes["documents"], sizes["accept"], sizes["asked"], sizes["reports"]))
    for key in ("documents", "accept", "asked", "reports"):
        emit("  ground %-10s %5d texts, %8d chars"
             % (key, sizes[key], sum(len(b) for b in grounds[key])))

    rows = []
    for name, ground in LISTS:
        needles = lists[name]
        extra = ()
        if probe_dead and needles:
            first = needles[0][0]
            extra = ((miscode(first), None),)
        emit("")
        emit("%s -- %d needles -- ground: %s (%d texts)"
             % (name, len(needles) + len(extra), ground, sizes[ground]))
        found = census(name, needles, grounds[ground], extra)
        for row in found:
            emit(label(row))
        rows.extend(found)

    dead = [r for r in rows if r["carriers"] == 0]
    dups = [r for r in rows if r["duplicate"] and r["carriers"] > 0]
    emit("")
    emit("summary: %d needles over %d lists, %d with zero carriers, %d exact duplicates"
         % (len(rows), len(LISTS), len(dead), len(dups)))
    if dead:
        for row in dead:
            emit("DEAD  %s  %s  (%s)" % (row["list"], dca.to_ascii(row["needle"]),
                                         codepoints(row["needle"])))
    else:
        emit("dead needles: none -- every needle is written by at least one real sentence")
    if dups:
        for row in dups:
            emit("DUPLICATE  %s  %s  (a needle already in the same list; flagged, and not fatal "
                 "because the exit rule is the zero-carrier rule)"
                 % (row["list"], dca.to_ascii(row["needle"])))
    else:
        emit("duplicates: none")

    numbers, note = cross_check(root)
    emit("")
    emit(note)
    if numbers is None:
        emit("FINDING the cross-check did not happen, so nothing here is confirmed against the "
             "gate that matches these needles -- treat the device-asked ground as unverified.")
    elif numbers["asked"] != sizes["asked"]:
        emit("FINDING the census counts %d device-asked closed rows, the gate prints %d. The two "
             "no longer share the definition of the ground, so every DISC/EVID carrier number in "
             "this report is about text the gate never tests."
             % (sizes["asked"], numbers["asked"]))
    else:
        emit("cross-check agrees: %d device-asked closed rows on both sides" % sizes["asked"])
    return rows, dead, dups, numbers, sizes


def build_parser():
    parser = argparse.ArgumentParser(
        prog="vocabulary_census.py", add_help=True,
        description="Count how many real sentences carry each needle of the document gates' "
                    "hand-typed word lists, on the ground each list is actually matched against.")
    parser.add_argument("--root", default=REPO, help="checkout to census (default: this repo)")
    parser.add_argument("--selftest", action="store_true",
                        help="run the falsifiable checks; exit 1 on any failed assertion")
    parser.add_argument("--probe-dead", action="store_true",
                        help="add one mis-coded needle per list and show the exit status bites")
    return parser


def main(argv=None):
    args = build_parser().parse_args(argv)      # argparse exits 2 on a bad invocation
    root = os.path.abspath(args.root)
    if GATE_IMPORT_ERROR:
        emit("error: the gates whose lists this censues cannot be imported: %s"
             % GATE_IMPORT_ERROR)
        return 2
    if args.selftest and args.probe_dead:
        emit("error: --probe-dead has no effect with --selftest; the selftest runs the probe "
             "itself, as a subprocess, so passing both would double-count the same proof")
        return 2
    if not os.path.isdir(root):
        emit("error: no such root %s" % root)
        return 2
    if args.selftest:
        return run_selftest(root)
    try:
        rows, dead, dups, numbers, sizes = report(root, probe_dead=args.probe_dead)
    except (IOError, OSError, ValueError) as exc:
        emit("error: unreadable input: %s" % exc)
        return 2
    if args.probe_dead:
        if dead:
            emit("probe: %d injected mis-coded needle(s) counted as dead -> the command exits 1 "
                 "on exactly that condition" % len(dead))
            emit("verdict: probe FAILED the census (exit 1 by design): a dead needle is red here")
            return 1
        emit("FAIL  probe: no injected needle came back dead, so the exit rule cannot fire and "
             "this census is a guard with no teeth")
        return 2
    emit("exit: %d -- %s" % (1 if dead else 0,
                             ("%d needle(s) carry nothing" % len(dead)) if dead
                             else "every needle carries something"))
    if numbers is None or numbers["asked"] != sizes["asked"]:
        emit("note: the carrier verdict above stands, but the ground cross-check is %s; a census "
             "whose ground the gate disagrees with is not evidence about the gate."
             % ("unavailable" if numbers is None else "disagreeing"))
    return 1 if dead else 0


# ------------------------------------------------------------------- selftest --

FIXTURE_REGISTER = (
    "| # | what | where | why | ACCEPT | status |\n"
    "| :-- | :-- | :-- | :-- | :-- | :-- |\n"
    "| B-1 {done} | closed and asks | here | why | {ask} | ok |\n"
    "| B-2 open | open but asks | here | why | {ask} | todo |\n"
    "| B-3 {done} | closed, word elsewhere | {ask} | why | nothing device shaped | ok |\n"
    "| B-4 {done} | closed, no ask | here | why | a JVM assertion | ok |\n"
)


def write_exact(path, text):
    """Write EXACT bytes into a fixture (the house rule from doc_name_audit.write_fixture).

    A RTL needle whose bytes were chosen by the OS text layer is not the needle being tested, so
    every fixture file here is written as UTF-8 with no translation of line endings.
    """
    directory = os.path.dirname(path)
    if not os.path.isdir(directory):
        os.makedirs(directory)
    with open(path, "wb") as handle:
        handle.write(text.encode("utf-8"))


def run_selftest(root):
    """Every needle alive on its own ground; a mis-coded copy dead; a duplicate flagged; exit bites.

    Built so that each check can fail. Nothing here writes into the repository: the hostile
    register and the hostile report tree are built in a temporary directory, and the needle lists
    the probes are injected into are copies held in memory, so the gates' real tuples are never
    touched. The liveness count itself runs on the real checkout, read-only -- a census that only
    ever saw fixtures could not tell a dead needle from an unused one.
    """
    results = []

    def that(name, ok, detail=""):
        results.append((name, bool(ok), detail))

    # Taken BEFORE anything is read, because the very first slice call mutates the live stdout
    # object. Captured later, the comparison would be between two already-changed states and the
    # check could never fail -- measured that way once, with the restore disabled in a copy of
    # this file, and the suite stayed green when it should have gone red.
    console_at_start = console_state()

    if GATE_IMPORT_ERROR:
        results.append(("the gates import", False, GATE_IMPORT_ERROR))
    else:
        try:
            grounds, sizes = build_grounds(root)
            lists = collect_lists()
        except (IOError, OSError, ValueError) as exc:
            results.append(("census ground is readable", False, "%s" % exc))
            grounds, sizes, lists = None, None, None

        if grounds is not None:
            bad_bytes, total = source_purity(os.path.abspath(__file__))
            that("this file is pure ASCII (%d bytes, %d above 127)" % (total, bad_bytes),
                 bad_bytes == 0, "%d bytes above 127" % bad_bytes)
            slice_cra_constants(CRA_SOURCE)
            that("slicing the gate's constants leaves the operator's console setting alone",
                 console_state() == console_at_start,
                 "%s became %s" % (console_at_start, console_state()))
            that("the four grounds are all non-empty (%s)"
                 % ", ".join("%s=%d" % (k, sizes[k]) for k in ("documents", "accept",
                                                               "asked", "reports")),
                 all(sizes[k] >= 1 for k in sizes), str(sizes))

            # (a) every live needle is reported with at least one carrier, on its OWN ground.
            all_rows = []
            for name, ground in LISTS:
                found = census(name, lists[name], grounds[ground])
                all_rows.extend(found)
                dead = [r for r in found if r["carriers"] == 0]
                that("%s: every needle carried (list %d, ground %s)"
                     % (name, len(found), ground), not dead,
                     "; ".join(dca.to_ascii(r["needle"]) for r in dead) or "-")
            that("the census counted %d needles over %d lists" % (len(all_rows), len(LISTS)),
                 len(all_rows) == sum(len(v) for v in lists.values()),
                 "%d vs %d" % (len(all_rows), sum(len(v) for v in lists.values())))
            # The four grounds must stay four different texts. If someone ever censuses every list
            # on one merged pile -- which is exactly what makes a dead needle look alive -- the
            # DEV numbers on the register and on the documents cannot agree, and this fires.
            dev_first = lists["closed_row_ask_audit.DEV"][0][0]
            that("the DEV ground is a different text from the documents ground (%d accept-cell "
                 "carriers vs %d document carriers)"
                 % (count_carriers(dev_first, grounds["accept"]),
                    count_carriers(dev_first, grounds["documents"])),
                 count_carriers(dev_first, grounds["accept"])
                 != count_carriers(dev_first, grounds["documents"]),
                 "identical counts on both grounds: the census is no longer matching each list on "
                 "the ground its gate reads")

            # (b) a mis-coded copy of a live needle is DEAD on the same ground -- the rule fires --
            # while the untouched needle stays alive -- so the rule does not simply report nothing.
            for name, ground in LISTS:
                if not lists[name]:
                    continue
                needle = lists[name][0][0]
                mished = miscode(needle)
                that("%s: a needle with one letter inserted is reported dead (rule fires)" % name,
                     count_carriers(mished, grounds[ground]) == 0,
                     "%d carriers, %s" % (count_carriers(mished, grounds[ground]),
                                          codepoints(mished)[:120]))
                that("%s: the untouched needle from the same list is alive (rule stays quiet)"
                     % name, count_carriers(needle, grounds[ground]) >= 1,
                     count_carriers(needle, grounds[ground]))

            # (c) an exact duplicate is flagged, by the same code path that reads the real lists.
            dup_rows = [r for r in census("dup probe", lists["closed_row_ask_audit.DEV"]
                                          + [lists["closed_row_ask_audit.DEV"][0]],
                                          grounds["accept"]) if r["duplicate"]]
            that("a needle pasted twice into one list is flagged as a duplicate (rule fires)",
                 len(dup_rows) == 1, "%d flagged" % len(dup_rows))
            that("no real list carries an exact duplicate today (rule stays quiet)",
                 not [r for r in all_rows if r["duplicate"]],
                 "; ".join("%s:%s" % (r["list"], dca.to_ascii(r["needle"]))
                           for r in all_rows if r["duplicate"]) or "-")

            # the ground builders themselves, on a fixture register and report tree in TEMP: a
            # DEV needle in a column the gate does not read must not count, an open row must not
            # count, and a report extension outside RUN_EXTS must not be walked.
            _src, names = slice_cra_constants(CRA_SOURCE)
            done, dev = names["DONE"], names["DEV"]
            base = tempfile.mkdtemp(prefix="vocab-census-fixture-")
            try:
                docs = os.path.join(base, "docs")
                os.makedirs(os.path.join(docs, "reports"))
                text = FIXTURE_REGISTER.format(done=done, ask=dev[0])
                write_exact(os.path.join(docs, "ISSUES.md"), text)
                write_exact(os.path.join(docs, "reports", "kept.md"), "RUN 2026 kept\n")
                write_exact(os.path.join(docs, "reports", "skipped.jpeg"), "not an ext")
                register = io.open(os.path.join(docs, "ISSUES.md"), encoding="utf-8").read()
                cells = accept_cells(split_rows(register), done)
                asked = device_asked_rows(split_rows(register), done, dev)
                that("the fixture ground keeps only closed rows (3 of the 4 rows)",
                     len(cells) == 3, "%d accept cells" % len(cells))
                that("the DEV ground is the ACCEPT cell alone: a needle parked in the WHERE column "
                     "of a closed row is not counted as an ask (rule fires)",
                     len(asked) == 1, "%d device-asked rows" % len(asked))
                bodies, _p = read_reports(base, literal_from(_src, "RUN_EXTS"))
                that("the reports ground walks RUN_EXTS and skips a foreign extension",
                     len(bodies) == 1, "%d bodies read" % len(bodies))
            finally:
                shutil.rmtree(base, ignore_errors=True)

            # (d) the zero-carrier condition really makes the COMMAND exit non-zero -- proved by a
            # subprocess of this same file, so it is the exit path that is tested, not a helper.
            proc = subprocess.run([sys.executable, os.path.abspath(__file__), "--probe-dead",
                                   "--root", root], cwd=root, stdout=subprocess.PIPE,
                                  stderr=subprocess.STDOUT)
            probe_out = proc.stdout.decode("utf-8", "replace")
            that("--probe-dead exits non-zero on the injected dead needle (rule fires)",
                 proc.returncode != 0, "rc=%d tail=%s" % (
                     proc.returncode, " / ".join(probe_out.strip().splitlines()[-1:])[:200]))
            unnamed = [name for name, _g in LISTS
                       if not [ln for ln in probe_out.splitlines()
                               if ln.startswith("DEAD") and name in ln]]
            that("--probe-dead names one injected dead needle for each of the %d lists"
                 % len(LISTS), not unnamed,
                 "no DEAD line for: %s" % (", ".join(unnamed) if unnamed else "-"))
            clean = subprocess.run([sys.executable, os.path.abspath(__file__), "--root", root],
                                   cwd=root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            expect = 1 if [r for r in all_rows if r["carriers"] == 0] else 0
            that("a run with nothing injected exits %d, the exit rule applied to the real counts "
                 "(both directions)" % expect, clean.returncode == expect,
                 "rc=%d expected=%d (a run that exits 0 while a needle carries nothing is the lie "
                 "this tool exists to stop)" % (clean.returncode, expect))

            # the cross-check, and the shape it fails with when the definition of the ground moves
            numbers, note = cross_check(root)
            that("the gate itself agrees on the device-asked ground (%s)" % note,
                 numbers is not None and numbers["asked"] == sizes["asked"],
                 "%s vs census %d" % (str(numbers)[:160], sizes["asked"]))
            missing_probe = subprocess.run([sys.executable, os.path.abspath(__file__),
                                            "--root", os.path.join(root, "no-such-checkout")],
                                           cwd=root, stdout=subprocess.PIPE,
                                           stderr=subprocess.STDOUT)
            that("an unreadable root exits 2 instead of counting nothing and calling it clean",
                 missing_probe.returncode == 2, "rc=%d" % missing_probe.returncode)

    failed = 0
    for name, ok, detail in results:
        if not ok:
            failed += 1
            emit("FAIL  %s  -- %s" % (name, str(detail)[:200]))
    emit("selftest: %d assertion(s), %d failed" % (len(results), failed))
    if failed:
        emit("verdict: a census that cannot report a dead needle is not a census; fix the count, "
             "never the expectation.")
        return 1
    emit("selftest PASS: every needle counted on the ground its gate matches, and both directions "
         "of the dead-needle rule were seen")
    return 0


if __name__ == "__main__":
    sys.exit(main())
