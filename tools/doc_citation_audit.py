#!/usr/bin/env python3
# -*- coding: ascii -*-
"""False-witness gate for ``file:line`` citations written inside docs/.

Why this exists
---------------
docs/ISSUES.md (the defect register) and docs/STEPS.md (the plan ledger) cite
production code as ``LoginScreen.kt:383``. Code moves; the citation stays. A row
that points at a line no longer holding what the row claims is a false witness,
and the closure gate tools/witness_audit.py cannot see it: that gate proves only
that named test-class names and report file paths resolve on disk, never that a
line number still says what the row says it says.

Rules (the contract, implemented literally)
-------------------------------------------
  MISSING_FILE          no file in the repo carries that name
  OUT_OF_RANGE          file found, line number beyond its last line
  EMPTY_LINE            the cited line is blank
  NO_COMMON_IDENTIFIER  the cited line holds identifier-looking tokens
                        ([A-Za-z_][A-Za-z0-9_]{3,}) and none of them appears in
                        the +/-200 character window of the citing row around
                        the citation - the line exists but does not hold what
                        the row claims
  OK                    at least one shared token

Anything non-OK written into the --known adjudication file still prints, tagged
KNOWN, and only stops the red. Silence has to be earned by a written
adjudication, never by lowering the rule.

Line indexing
-------------
Every file is read as bytes, decoded UTF-8, split on "\\n" and one trailing
\\r is dropped per line: some worktree files are CRLF while git stores LF, and a
tool that forgets this reports line numbers that look wrong for reasons that
have nothing to do with the code.

Output is ASCII only - the register is Persian and the host console is cp1252 -
so every non-ASCII character in a printed snippet becomes "?".

Usage
-----
  python tools/doc_citation_audit.py [--root PATH] [--report OUT.txt]
                                     [--known KNOWN.txt] [--quiet] [--selftest]

Exit codes: 0 every non-OK citation is adjudicated, 1 at least one is not,
2 bad arguments or unreadable input.

The --known key is the citation exactly as the gate prints it plus the row id,
so an adjudication has to be copied from the finding line: ``LoginScreen.kt:383``
and ``app/src/main/java/.../LoginScreen.kt:383`` are two different citations in
two different rows and each needs its own line. Case is folded, spelling is not.
"""

from __future__ import print_function

import argparse
import os
import re
import sys

# ---------------------------------------------------------------- constants --

# A citation is a path-ish token, one of the audited extensions, colon, digits.
CITATION_RE = re.compile(r"[A-Za-z0-9_./-]+\.(?:kt|kts|java|xml|py|gradle):[0-9]+")

# "identifier-looking token" exactly as the contract defines it: a letter or
# underscore followed by at least three word characters (so 4+ characters).
IDENT_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]{3,}")

# The row's own id (register rows start ``| B-47 |``, ledger rows ``B-47: ...``).
ROW_ID_RE = re.compile(r"\b[A-Za-z]{1,3}[A-Za-z0-9]{0,3}-[0-9]{1,4}\b")

WINDOW_CHARS = 200          # contract: +/-200 char window inside the citing row
SNIPPET_CHARS = 60          # contract: first 60 characters of the cited line
MAX_CONSOLE_FINDINGS = 40   # contract: counts + first 40 findings

# Deviation from the contract's letter, forced by the contract's own ground
# truth: the citation token is blanked out of its window before the overlap
# test, because the pointer's file name is not evidence about what the cited
# line holds. Without this, `ReceiptCameraPreview.kt:101` reads OK -- the path
# carries "Preview", which contains "view", and "view" is a word on that KDoc
# line -- while the contract requires NO_COMMON_IDENTIFIER for exactly that
# case. Only the citation under test is blanked; other names written in the row
# still count as claim text.
MASK_CITATION_TOKEN = True

SOURCE_EXTS = (".kt", ".kts", ".java", ".xml", ".py", ".gradle")

# Directory names that are generated, vendored or somebody else's checkout.
PRUNE_DIRS = {".git", ".gradle", ".idea", ".qoder", "__pycache__", "build",
              "node_modules", ".cxx", "intermediates", "outputs", "tmp"}

RAW_EVIDENCE_DIR = "docs/reports/raw"   # contract: evidence dumps, not claims

# Severity order used for grouping and for the "first 40" cut.
CLASS_ORDER = ("MISSING_FILE", "OUT_OF_RANGE", "EMPTY_LINE",
               "NO_COMMON_IDENTIFIER", "KNOWN", "OK")
NONOK_CLASSES = ("MISSING_FILE", "OUT_OF_RANGE", "EMPTY_LINE",
                 "NO_COMMON_IDENTIFIER")

DEFAULT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


# ------------------------------------------------------------- tiny helpers --

def to_ascii(text):
    """Replace every non-ASCII character with '?' so cp1252 can print it."""
    return "".join(ch if ord(ch) < 128 else "?" for ch in text)


def emit(stream, text):
    """Write ASCII-only, never crashing on a hostile console codepage."""
    stream.write(to_ascii(text) + "\n")


def rel_posix(root, path):
    """Repo-relative POSIX-style path, for display and for tier comparison."""
    rel = os.path.relpath(path, root).replace(os.sep, "/")
    return rel


def read_lines(path):
    """Bytes -> UTF-8 -> list of lines with CRLF handled and no phantom last line.

    Returns (lines, error). ``lines`` is 1-based indexable as lines[n-1].
    """
    try:
        with open(path, "rb") as handle:
            raw = handle.read()
    except OSError as exc:                                # unreadable input -> 2
        return None, "unreadable: %s" % exc
    text = raw.decode("utf-8", "replace")
    lines = [ln[:-1] if ln.endswith("\r") else ln for ln in text.split("\n")]
    if lines and lines[-1] == "":
        lines.pop()          # a trailing newline is not an extra empty line
    return lines, None


def snippet_of(line):
    """First SNIPPET_CHARS characters of a cited line, trimmed then ASCII-fied."""
    return to_ascii(line.strip()[:SNIPPET_CHARS])


# ------------------------------------------------------------------ indexing --

class Repo(object):
    """Path resolver and line cache for one repo root."""

    def __init__(self, root):
        self.root = os.path.abspath(root)
        self._by_basename = None
        self._lines = {}

    # -- file index --------------------------------------------------------
    def _index(self):
        if self._by_basename is None:
            self._by_basename = {}
            for dirpath, dirnames, filenames in os.walk(self.root):
                dirnames[:] = sorted(d for d in dirnames if d not in PRUNE_DIRS)
                for name in filenames:
                    if not name.endswith(SOURCE_EXTS):
                        continue
                    full = os.path.join(dirpath, name)
                    self._by_basename.setdefault(name, []).append(full)
        return self._by_basename

    @staticmethod
    def _tier(rel):
        """Resolution preference demanded by the contract."""
        if rel.startswith("app/src/main"):
            return 0
        if rel.startswith("app/src/test"):
            return 1
        if rel.startswith("app/src/androidTest"):
            return 2
        if rel.startswith("docs/"):
            return 4          # docs copies lose to any real source copy
        return 3

    def resolve(self, path_token):
        """``path_token`` -> repo-relative POSIX path, or None (MISSING_FILE).

        First as given relative to the root, then by basename search with the
        contract's preference order.
        """
        token = path_token.replace("\\", "/")
        direct = os.path.join(self.root, *token.split("/"))
        if os.path.isfile(direct):
            return rel_posix(self.root, direct)
        base = token.rsplit("/", 1)[-1]
        hits = self._index().get(base)
        if not hits:
            return None
        scored = sorted(((self._tier(rel_posix(self.root, h)), len(h), h)
                         for h in hits), key=lambda t: t[:2] + (t[2],))
        return rel_posix(self.root, scored[0][2])

    # -- line cache --------------------------------------------------------
    def lines(self, rel):
        if rel not in self._lines:
            path = os.path.join(self.root, *rel.split("/"))
            lines, err = read_lines(path)
            if err:
                raise IOError("%s (%s)" % (err, rel))
            self._lines[rel] = lines
        return self._lines[rel]


# --------------------------------------------------------------- collection  --

def find_doc_files(root):
    """Every ``docs/**/*.md``, skipping docs/reports/raw/**."""
    docs = os.path.join(root, "docs")
    found = []
    for dirpath, dirnames, filenames in os.walk(docs):
        rel_dir = rel_posix(root, dirpath)
        if rel_dir == RAW_EVIDENCE_DIR or rel_dir.startswith(RAW_EVIDENCE_DIR + "/"):
            dirnames[:] = []
            continue
        dirnames[:] = sorted(d for d in dirnames if d not in PRUNE_DIRS)
        for name in sorted(filenames):
            if name.endswith(".md"):
                found.append(os.path.join(dirpath, name))
    return sorted(found, key=lambda p: rel_posix(root, p))


def row_id_of(row_text):
    """The citing row's own id: the leftmost id-shaped token, else ``-``.

    Register and ledger rows both put their own id in the first cell, so the
    leftmost match is the row's id rather than one it cites in passing.
    """
    hit = ROW_ID_RE.search(row_text)
    return hit.group(0) if hit else "-"


# -------------------------------------------------------------- measurement  --

def shared_identifiers(line_ids, window):
    """Which of the cited line's identifiers appear in the citing window.

    Substring containment, the contract's literal "appears anywhere in the
    window". Word-boundary matching is the stricter alternative; it was not
    chosen, so this gate under-flags rather than over-flags on partial names.
    """
    return sorted(ident for ident in line_ids if ident in window)


def classify(repo, rel, lineno, line_ids, window):
    """Return (cls, shared_list, target_rel, cited_line_text)."""
    if rel is None:
        return "MISSING_FILE", [], None, ""
    lines = repo.lines(rel)
    if lineno > len(lines):
        return "OUT_OF_RANGE", [], rel, ""
    text = lines[lineno - 1]
    if not text.strip():
        return "EMPTY_LINE", [], rel, text
    shared = shared_identifiers(line_ids, window)
    if shared:
        return "OK", shared, rel, text
    return "NO_COMMON_IDENTIFIER", [], rel, text


def make_finding(doc_rel, row_no, row_text, match, repo):
    """One citation in one row -> one finding dict."""
    token = match.group(0)
    path_part, line_part = token.rsplit(":", 1)
    lineno = int(line_part)
    rel = repo.resolve(path_part)
    start, end = match.span()
    claim_text = row_text
    if MASK_CITATION_TOKEN:
        claim_text = row_text[:start] + " " * (end - start) + row_text[end:]
    window = claim_text[max(0, start - WINDOW_CHARS):end + WINDOW_CHARS]
    if rel is not None:
        cited = repo.lines(rel)
        ids = set(IDENT_RE.findall(cited[lineno - 1])) if lineno <= len(cited) \
            else set()
    else:
        ids = set()
    cls, shared, target, text = classify(repo, rel, lineno, ids, window)
    wide_shared = shared
    if cls == "NO_COMMON_IDENTIFIER":
        wide_shared = shared_identifiers(ids, claim_text)
    return {
        "class": cls,
        "doc": doc_rel,
        "row": row_no,
        "id": row_id_of(row_text),
        "citation": token,
        "target": target,
        "line": lineno,
        "snippet": snippet_of(text),
        "shared": shared,
        "line_ids": sorted(ids),
        # extra diagnostic, not part of the classification:
        "wide_ok": bool(wide_shared),
        "wide_shared": wide_shared,
        "known": False,
        "reason": "",
    }


def audit_docs(repo, doc_files):
    """Every citation in every doc row. Raises IOError on unreadable input."""
    findings = []
    for path in doc_files:
        doc_rel = rel_posix(repo.root, path)
        lines, err = read_lines(path)
        if err:
            raise IOError("%s (%s)" % (err, doc_rel))
        for row_no, row_text in enumerate(lines, 1):
            for match in CITATION_RE.finditer(row_text):
                findings.append(
                    make_finding(doc_rel, row_no, row_text, match, repo))
    return findings


# ------------------------------------------------------------- adjudication  --

def load_known(path):
    """Parse ``<path>:<line> <row-id> <reason>`` lines. Returns (entries, err)."""
    entries = set()
    if not path:
        return entries, None
    try:
        with open(path, "rb") as handle:
            raw = handle.read()
    except OSError as exc:
        return entries, "cannot read --known %s: %s" % (path, exc)
    for text in raw.decode("utf-8", "replace").split("\n"):
        row = text.strip()
        if not row or row.startswith("#"):
            continue
        parts = row.split(None, 2)
        citation = parts[0]
        row_id = parts[1] if len(parts) > 1 else "-"
        reason = parts[2] if len(parts) > 2 else ""
        entries.add((citation.lower(), row_id.lower(), reason))
    return entries, None


def apply_known(findings, entries):
    """Tag adjudicated citations KNOWN (they still print). Returns unused set."""
    by_citation = {}
    for citation, row_id, reason in entries:
        by_citation.setdefault((citation, row_id), reason)
    used = set()
    for finding in findings:
        if finding["class"] == "OK":
            continue
        key = (finding["citation"].lower(), finding["id"].lower())
        reason = by_citation.get(key)
        if reason is None:
            continue
        finding["class"] = "KNOWN"
        finding["known"] = True
        finding["reason"] = reason
        used.add(key)
    return {(cit, rid) for (cit, rid) in by_citation if (cit, rid) not in used}


# ----------------------------------------------------------------- reporting  --

def display_snippet(finding):
    """The measured snippet, with a marker when there is nothing to measure.

    An EMPTY_LINE prints ``(blank line)`` so it cannot be confused with
    MISSING_FILE / OUT_OF_RANGE, which have no cited line at all and print ``-``.
    """
    if finding["snippet"]:
        return finding["snippet"]
    if finding["class"] == "EMPTY_LINE":
        return "(blank line)"
    return "-"


def finding_fields(finding):
    """Tab-separated machine-readable fields, all classes."""
    return "\t".join([
        finding["class"],
        finding["doc"],
        str(finding["row"]),
        finding["id"],
        finding["citation"],
        str(finding["target"] or "-"),
        str(finding["line"]),
        ",".join(finding["shared"]) or "-",
        ",".join(finding["line_ids"])[:120] or "-",
        "wide-row-ok" if finding["wide_ok"] else "wide-row-no",
        finding["reason"].replace("\t", " ") or "-",
        display_snippet(finding).replace("\t", " "),
    ])


FINDING_HEADER = "\t".join([
    "class", "doc", "row", "id", "citation", "target", "line", "shared_ids",
    "cited_line_ids", "whole_row_diagnostic", "known_reason", "cited_line60"])


def sort_key(finding):
    return (CLASS_ORDER.index(finding["class"]), finding["doc"], finding["row"],
            finding["citation"])


def print_console(findings, repo, doc_files, unused_known, stream):
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    wide_rescued = sum(1 for f in findings
                       if f["class"] == "NO_COMMON_IDENTIFIER" and f["wide_ok"])
    emit(stream, "doc_citation_audit  root=%s  doc_files=%d  citations=%d"
         % (rel_posix(repo.root, repo.root) or ".", len(doc_files), len(findings)))
    emit(stream, "counts: " + "  ".join("%s=%d" % (cls, counts[cls])
                                        for cls in CLASS_ORDER))
    if unused_known:
        emit(stream, "note: %d --known entries matched nothing (stale adjudication)"
             % len(unused_known))
    if wide_rescued:
        emit(stream, "note: %d of the NO_COMMON_IDENTIFIER findings would read OK "
                     "if the window were the whole row instead of +/-200 chars"
             % wide_rescued)
    bad = sorted([f for f in findings if f["class"] != "OK"], key=sort_key)
    if not bad:
        emit(stream, "no findings")
        return
    emit(stream, "")
    shown = 0
    current = None
    for finding in bad:
        if shown >= MAX_CONSOLE_FINDINGS:
            emit(stream, "  ... %d more (use --report for the full listing)"
                 % (len(bad) - shown))
            break
        if finding["class"] != current:
            current = finding["class"]
            emit(stream, "%s (%d)" % (current, counts[current]))
        emit(stream, "  %s:%d %s %s %s | %s"
             % (finding["doc"], finding["row"], finding["id"],
                finding["citation"], finding["class"],
                display_snippet(finding)))
        shown += 1


def write_report(path, findings):
    """Full machine-readable listing, one line per citation of every class."""
    directory = os.path.dirname(os.path.abspath(path))
    if not os.path.isdir(directory):
        raise IOError("cannot write --report into missing directory %s" % directory)
    with open(path, "wb") as handle:
        handle.write((FINDING_HEADER + "\n").encode("ascii", "replace"))
        for finding in sorted(findings, key=sort_key):
            handle.write((finding_fields(finding) + "\n").encode("ascii", "replace"))


# ------------------------------------------------------------------ selftest  --

def _selftest_repo(root):
    repo = Repo(root)
    if not os.path.isdir(os.path.join(root, "docs")):
        return None
    return repo


class Case(object):
    def __init__(self, name, citation, row_text, expect):
        self.name = name
        self.citation = citation
        # The synthetic citing row: the citation embedded in ASCII prose that
        # makes the claim named by the contract.
        self.row = row_text.replace("@@", citation)
        self.expect = expect      # class name, or "!EMPTY_LINE" for "not X"


SELFTEST_CASES = [
    Case("login 383 long path = deleted function claim",
         "app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt:383",
         "B-900 | the row claims `guestScopeNoteFa(Boolean)` sits at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("login 383 short path = same verdict via basename",
         "LoginScreen.kt:383",
         "B-900 | the row claims `guestScopeNoteFa(Boolean)` sits at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("login 373 names the function that is really there",
         "LoginScreen.kt:373",
         "B-901 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    Case("scan 307 font size is not active = true",
         "app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt:307",
         "B-902 | the row claims `active = true` is set at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("camera 101 KDoc prose is not the bind trigger",
         "app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt:101",
         "B-903 | the `bind` trigger gated on `active` and `granted` lives at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("camera 107 prose about active and granted is the real spot",
         "app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt:107",
         "B-903 | the `bind` trigger gated on `active` and `granted` lives at `@@` |",
         "OK"),
    Case("camera 130 granted parameter is not enableTorch",
         "ReceiptCameraPreview.kt:130",
         "B-904 | the row claims `enableTorch` is a parameter at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("NEGATIVE camera 130 naming granted is not flagged",
         "ReceiptCameraPreview.kt:130",
         "B-905 | camera binds only while `granted` holds, see `@@` |",
         "OK"),
    Case("login 9999 past the last line",
         "LoginScreen.kt:9999",
         "B-906 | anything at `@@` |",
         "OUT_OF_RANGE"),
    Case("login 1 is real text, not blank",
         "LoginScreen.kt:1",
         "B-908 | the `package` line at `@@` |",
         "!EMPTY_LINE"),
    Case("a path that exists nowhere",
         "NoSuchFile.kt:12",
         "B-907 | cites `@@` |",
         "MISSING_FILE"),
    # Pins the +/-200 window: the same citation with the same name written
    # further away must flip to NO_COMMON_IDENTIFIER, and nearer must stay OK.
    Case("a name written past 200 chars from the pointer does not count",
         "LoginScreen.kt:373",
         "B-910 | " + "x" * 400 + " guestScopeNoteFa " + "y" * 300
         + " cites `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("the same name written inside 200 chars does count",
         "LoginScreen.kt:373",
         "B-911 | " + "x" * 400 + " guestScopeNoteFa " + "y" * 50
         + " cites `@@` |",
         "OK"),
]

PINNED_SNIPPETS = [
    ("app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt", 383,
     "GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle"),
    ("app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt", 373,
     "internal fun guestScopeNoteFa(route: RecogniserRoute): String ="),
    ("app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt", 307,
     "fontSize = fs(22),"),
    ("app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt", 130,
     "granted: Boolean,"),
]

PINNED_LINE_COUNT = ("app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt",
                     386)   # measured on disk 2026-10-11


def run_selftest(root):
    """Assertion loop over the contract's measured cases. Returns exit code."""
    repo = _selftest_repo(root)
    if repo is None:
        emit(sys.stderr, "selftest: no docs/ under root %s" % root)
        return 2
    results = []
    for case in SELFTEST_CASES:
        try:
            finding = make_finding("SELFTEST.md", 1, case.row,
                                   CITATION_RE.search(case.row), repo)
        except (IOError, OSError) as exc:
            results.append((case.name, False, "unreadable: %s" % exc))
            continue
        got = finding["class"]
        want = case.expect
        ok = (got != want[1:]) if want.startswith("!") else (got == want)
        detail = "%s ids=%s snippet='%s'" % (
            got, ",".join(finding["shared"]) or "-", finding["snippet"])
        results.append((case.name, ok, detail))

    # Line-indexing guards: a CRLF or off-by-one bug shows up here first,
    # because the snippet text at the pinned line must match what the contract
    # measured on disk.
    for rel, lineno, expected in PINNED_SNIPPETS:
        try:
            actual = repo.lines(rel)[lineno - 1].strip()
        except (IOError, IndexError, KeyError) as exc:
            results.append(("pinned text %s:%d" % (rel, lineno), False,
                            "unreadable: %s" % exc))
            continue
        results.append(("pinned text %s:%d" % (rel, lineno), actual == expected,
                        "got '%s' want '%s'" % (actual[:70], expected[:70])))

    # CRLF guard, asserted on the stored line and not on a stripped view of it:
    # if the trailing carriage return were left in, this goes red. It also
    # checks the file really is CRLF on disk, otherwise the guard proves nothing.
    crel, clno, _ = PINNED_SNIPPETS[0]
    # Exact stored text, indentation included.
    cexpected = "    GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle"
    try:
        with open(os.path.join(repo.root, *crel.split("/")), "rb") as handle:
            raw = handle.read()
        stored = repo.lines(crel)[clno - 1]
        results.append(("guard file is really CRLF on disk", b"\r\n" in raw,
                        "found %d CRLF line(s)" % raw.count(b"\r\n")))
        results.append(("trailing CR stripped before indexing",
                        stored == cexpected,
                        "stored=%r expected=%r" % (stored[:70], cexpected[:70])))
    except (IOError, OSError, IndexError) as exc:
        results.append(("trailing CR stripped before indexing", False,
                        "unreadable: %s" % exc))

    rel, want = PINNED_LINE_COUNT
    try:
        got = len(repo.lines(rel))
    except (IOError, KeyError) as exc:
        got = -1
        emit(sys.stderr, "selftest: %s unreadable: %s" % (rel, exc))
    results.append(("pinned line count %s" % rel, got == want,
                    "got %d want %d (contract fact measured 2026-10-11)"
                    % (got, want)))

    # A blank line must classify EMPTY_LINE. Found dynamically so that the case
    # survives edits to the file.
    try:
        lines = repo.lines(PINNED_LINE_COUNT[0])
        blank = next(n for n, text in enumerate(lines, 1) if not text.strip())
    except (IOError, StopIteration, KeyError):
        blank = None
    if blank:
        row = "B-909 | cites `%s:%d`" % ("LoginScreen.kt", blank)
        finding = make_finding("SELFTEST.md", 1, row, CITATION_RE.search(row), repo)
        results.append(("blank line is EMPTY_LINE",
                        finding["class"] == "EMPTY_LINE",
                        "%s:%d -> %s" % ("LoginScreen.kt", blank,
                                         finding["class"])))
    else:
        results.append(("blank line is EMPTY_LINE", False, "no blank line found"))

    # Exit-code logic: an adjudication silences only the citation it names.
    known_err = None
    known_path = None
    try:
        import tempfile
        handle, known_path = tempfile.mkstemp(suffix=".txt", prefix="known-")
        with os.fdopen(handle, "wb") as out:
            out.write(b"# comment line is ignored\n")
            out.write(b"LoginScreen.kt:383 B-900 re-pinned by controller\n")
        entries, known_err = load_known(known_path)
        findings = [make_finding("SELFTEST.md", 1, SELFTEST_CASES[1].row,
                                 CITATION_RE.search(SELFTEST_CASES[1].row), repo),
                    make_finding("SELFTEST.md", 1, SELFTEST_CASES[3].row,
                                 CITATION_RE.search(SELFTEST_CASES[3].row), repo)]
        unused = apply_known(findings, entries)
        classes = [f["class"] for f in findings]
        unadjudicated = [f for f in findings if f["class"] != "OK"
                         and not f["known"]]
        results.append(("known silences exactly one citation",
                        classes == ["KNOWN", "NO_COMMON_IDENTIFIER"]
                        and len(unadjudicated) == 1,
                        "classes=%s" % ",".join(classes)))
        os.remove(known_path)
    except Exception as exc:                       # noqa: BLE001 - selftest
        if known_path and os.path.exists(known_path):
            os.remove(known_path)
        results.append(("known silences exactly one citation", False,
                        "harness error: %s" % exc))
    if known_err:
        results.append(("known file readable", False, known_err))

    failed = 0
    for name, ok, detail in results:
        if not ok:
            failed += 1
        emit(sys.stdout, "%-4s %s  (%s)" % ("PASS" if ok else "FAIL",
                                           name, detail))
    emit(sys.stdout, "SELFTEST %d failed / %d passed"
         % (failed, len(results) - failed))
    return 1 if failed else 0


# ---------------------------------------------------------------------- main --

def build_parser():
    parser = argparse.ArgumentParser(
        prog="doc_citation_audit.py",
        description="False-witness gate for file:line citations in docs/.")
    parser.add_argument("--root", default=DEFAULT_ROOT,
                        help="repo root (default: parent of tools/)")
    parser.add_argument("--report", metavar="OUT.txt",
                        help="write the full machine-readable listing here")
    parser.add_argument("--known", metavar="KNOWN.txt",
                        help="adjudication file: '<path>:<line> <row-id> <reason>'")
    parser.add_argument("--quiet", action="store_true",
                        help="summary counts and verdict only, no finding lines")
    parser.add_argument("--selftest", action="store_true",
                        help="assert the contract's ground-truth cases and exit")
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)      # argparse exits 2 on bad arguments

    root = os.path.abspath(args.root)
    if args.selftest:
        return run_selftest(root)

    if not os.path.isdir(root):
        emit(sys.stderr, "error: no such root %s" % root)
        return 2
    repo = Repo(root)
    try:
        doc_files = find_doc_files(root)
    except OSError as exc:
        emit(sys.stderr, "error: cannot list docs/: %s" % exc)
        return 2
    if not doc_files:
        emit(sys.stderr, "error: no docs/*.md under %s" % root)
        return 2
    known_entries, known_err = load_known(args.known)
    if known_err:
        emit(sys.stderr, "error: %s" % known_err)
        return 2
    try:
        findings = audit_docs(repo, doc_files)
    except (IOError, OSError) as exc:
        emit(sys.stderr, "error: unreadable input: %s" % exc)
        return 2

    unused_known = apply_known(findings, known_entries)

    if args.report:
        try:
            write_report(args.report, findings)
        except (IOError, OSError) as exc:
            emit(sys.stderr, "error: %s" % exc)
            return 2
    if not args.quiet:
        print_console(findings, repo, doc_files, unused_known, sys.stdout)

    unadjudicated = [f for f in findings
                     if f["class"] in NONOK_CLASSES]
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    if args.quiet:
        emit(sys.stdout, "doc_citation_audit counts: " + "  ".join(
            "%s=%d" % (cls, counts[cls]) for cls in CLASS_ORDER))
    if unadjudicated:
        emit(sys.stdout, "FAIL %d unadjudicated citation(s) "
                         "(MISSING_FILE=%d OUT_OF_RANGE=%d EMPTY_LINE=%d "
                         "NO_COMMON_IDENTIFIER=%d)"
             % (len(unadjudicated), counts["MISSING_FILE"],
                counts["OUT_OF_RANGE"], counts["EMPTY_LINE"],
                counts["NO_COMMON_IDENTIFIER"]))
        emit(sys.stdout, "verdict: adjudicate them in --known or re-pin the rows. "
                         "Lowering the rule is not a fix.")
        return 1
    emit(sys.stdout, "PASS %d citations, %d adjudicated as KNOWN"
         % (len(findings), counts["KNOWN"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
