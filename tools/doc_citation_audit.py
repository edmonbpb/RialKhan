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
  BAD_LINE              a cited line number below 1 (``File.kt:0``). Rejected
                        before indexing: ``lines[0 - 1]`` is the LAST line, so
                        without this rule a zero silently judges the wrong line
  OUT_OF_RANGE          file found, line number beyond its last line
  EMPTY_LINE            the cited line is blank
  NO_COMMON_IDENTIFIER  the cited line holds identifier-looking tokens
                        ([A-Za-z_][A-Za-z0-9_]{3,}) and none of them appears in
                        the +/-200 character window of the citing row around
                        the citation - the line exists but does not hold what
                        the row claims
  OK                    at least one shared token

Every number written in the citation is judged, not just the first: a span
``File.kt:113-121`` or a list ``File.kt:367,378`` is split into endpoints, each
endpoint is classified on its own, and the finding carries the WORST verdict
plus the per-endpoint list (see ``endpoints`` / ``endpoint_verdicts`` columns).
A single-number citation behaves exactly as it always did: one endpoint.

Anything non-OK written into the --known adjudication file still prints, tagged
KNOWN, and only stops the red. Silence has to be earned by a written
adjudication, never by lowering the rule.

Overlap test: identifier boundaries, not substring
---------------------------------------------------
An identifier from the cited line counts as present in the window only at
identifier boundaries: either the same spelling stands alone as a word
(``exact``), or it shares a camelCase component of four or more characters with
a word in the window (``camel`` - so ``rotation`` is satisfied by
``rotationDegrees``, which is why a strict whole-word rule was rejected). A
substring inside one hump is NOT evidence: ``remember`` is not satisfied by
``remembers``, nor ``count`` by ``counted``, nor ``return`` by ``returns`` -
each of those was measured passing an ``OK`` in revision 1 by collision with the
row's own prose. Component matching is case-insensitive; the matched word is
printed with the flag (``clusterShift=camel(cluster)``) so a pass that rests on
a fragment is visible to whoever adjudicates it.

Line indexing
-------------
Every file is read as bytes, decoded UTF-8, one leading BOM dropped, split on
"\\n" and one trailing \\r is dropped per line: some worktree files are CRLF
while git stores LF, and a tool that forgets this reports line numbers that look
wrong for reasons that have nothing to do with the code. The selftest indexes an
LF twin of the same stored bytes, a BOM twin, and a lone-CR file, so this
handling is measured rather than assumed.

Output is ASCII only - the register is Persian and the host console is cp1252 -
so every non-ASCII character in a printed snippet becomes "?".

The --report file
-----------------
TAB-separated: one header line, then exactly one line per citation OCCURRENCE
(every class, including OK), so ``wc -l`` of the report minus its header equals
the ``indexed`` total the console prints. There is no de-duplication, no merging
of repeated citations, and no per-row collapsing: a citation written twice in
one row is two occurrences and two lines. The run prints the agreement check
itself. No field ever contains a raw double quote (they are single-quoted to
"'"), so a naive comma/quote-splitting reader cannot swallow a row whose snippet
holds a quote - split on "\\t" and the field count is always the header's.

Usage
-----
  python tools/doc_citation_audit.py [--root PATH] [--report OUT.txt]
                                     [--known KNOWN.txt] [--quiet] [--selftest]

Exit codes: 0 every non-OK citation is adjudicated, 1 at least one is not,
2 bad arguments or unreadable input.

The --known key is the citation exactly as the gate prints it plus the row id,
so an adjudication has to be copied from the finding line: ``LoginScreen.kt:383``
and ``app/src/main/java/.../LoginScreen.kt:383`` and ``LoginScreen.kt:383,373``
are three different citations, each needing its own line. Case is folded,
spelling is not.
"""

from __future__ import print_function

import argparse
import os
import re
import sys

# ---------------------------------------------------------------- constants --

# A citation is a path-ish token, one of the audited extensions, colon, then
# EVERY number the row writes about it: a single line, a "-" span, a "," list,
# or a mix (``File.kt:100-105,140``). Revision 1 stopped at the first number, so
# 79 span/list citations in the docs were classified on one endpoint only.
CITATION_RE = re.compile(
    r"[A-Za-z0-9_./-]+\.(?:kt|kts|java|xml|py|gradle)"
    r":(?:[0-9]+(?:[-,][0-9]+)*)")

# Any path-shaped token, cited or not: the same body as CITATION_RE with the
# line suffix optional. Every one of these is masked out of the citing row
# before the overlap test, because a file name written in a row is a pointer,
# not a claim about the line under test. Revision 1 masked only the citation
# under test, so a sibling path in the same row could satisfy an identifier:
# row 106's ``MainViewModel.kt:645`` read OK on "Persian", a fragment of the
# unrelated ``PersianNumberUtil.kt:367,378`` two cells away.
PATH_TOKEN_RE = re.compile(
    r"[A-Za-z0-9_./-]*[A-Za-z0-9_./-]+\.(?:kt|kts|java|xml|py|gradle)"
    r"(?::[0-9]+(?:[-,][0-9]+)*)?")

# "identifier-looking token" exactly as the contract defines it: a letter or
# underscore followed by at least three word characters (so 4+ characters).
IDENT_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]{3,}")

# Words in the citing row, used for the boundary test.
WORD_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")

# camelCase / SNAKE / dotted humps of one name, so ``rotationDegrees`` yields
# rotation + Degrees and ``MAX_ACCEPTED_RIAL`` yields the three words.
HUMP_RE = re.compile(r"[A-Z]+(?=[A-Z][a-z])|[A-Z]?[a-z0-9]+|[A-Z]+")

# A hump shorter than this is not evidence: without the floor, a cited
# ``toPersianAmount`` would be satisfied by the English word "to".
MIN_HUMP_CHARS = 4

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
# case. Revision 2 widens the mask from "the citation under test" to "every
# path-shaped token in the row" (see PATH_TOKEN_RE); symbol references written
# with a dot but no file extension (``PersianNumberUtil.formatWithCommas``) stay
# in the window, because those are the row's own claim text.
MASK_CITATION_TOKEN = True

SOURCE_EXTS = (".kt", ".kts", ".java", ".xml", ".py", ".gradle")

# Directory names that are generated, vendored or somebody else's checkout.
PRUNE_DIRS = {".git", ".gradle", ".idea", ".qoder", "__pycache__", "build",
              "node_modules", ".cxx", "intermediates", "outputs", "tmp"}

RAW_EVIDENCE_DIR = "docs/reports/raw"   # contract: evidence dumps, not claims

# Severity order used for grouping, for the worst-endpoint verdict of a span,
# and for the "first 40" cut. Lowest index wins.
CLASS_ORDER = ("MISSING_FILE", "BAD_LINE", "OUT_OF_RANGE", "EMPTY_LINE",
               "NO_COMMON_IDENTIFIER", "KNOWN", "OK")
NONOK_CLASSES = ("MISSING_FILE", "BAD_LINE", "OUT_OF_RANGE", "EMPTY_LINE",
                 "NO_COMMON_IDENTIFIER")

DEFAULT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


# ------------------------------------------------------------- tiny helpers --

def to_ascii(text):
    """Replace every non-ASCII character with '?' so cp1252 can print it."""
    return "".join(ch if ord(ch) < 128 else "?" for ch in text)


def no_quote(text):
    """Keep the report readable by a naive splitter: no raw double quotes.

    A snippet from an XML or Kotlin source line carries double quotes, and a
    comma/quote-aware reader silently merges those fields (that is how one wrong
    ruling got shipped this session). Double quotes become single quotes, so the
    TAB split is not the only safe way to read the file.
    """
    return text.replace('"', "'").replace("\t", " ").replace("\r", " ")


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
    A leading UTF-8 BOM is dropped so line 1 of a BOM file indexes and prints
    the same text as line 1 of the same file without one.
    """
    try:
        with open(path, "rb") as handle:
            raw = handle.read()
    except OSError as exc:                                # unreadable input -> 2
        return None, "unreadable: %s" % exc
    text = raw.decode("utf-8", "replace")
    if text.startswith("\ufeff"):      # a BOM is not part of line 1's text
        text = text[1:]
    lines = [ln[:-1] if ln.endswith("\r") else ln for ln in text.split("\n")]
    if lines and lines[-1] == "":
        lines.pop()          # a trailing newline is not an extra empty line
    return lines, None


def snippet_of(line):
    """First SNIPPET_CHARS characters of a cited line, trimmed then ASCII-fied."""
    return no_quote(to_ascii(line.strip()[:SNIPPET_CHARS]))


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
        """``path_token`` -> repo-relative POSIX path, or None (MISSING_FILE)."""
        return self.resolve_noted(path_token)[0]

    def resolve_noted(self, path_token):
        """``path_token`` -> (repo-relative path or None, how it was found).

        First as given relative to the root, then by basename search with the
        contract's preference order. The note is what makes a silent fallback
        visible: '' the row wrote the real path, 'partial' it wrote only the tail
        of the directories, 'basename' it wrote only the file name, 'rebind' it
        wrote directories the resolved file is NOT under (the tier order moved it
        somewhere else), and '|xN' when N files carry that name and a tier had
        to pick one.
        """
        token = path_token.replace("\\", "/")
        direct = os.path.join(self.root, *token.split("/"))
        if os.path.isfile(direct):
            return rel_posix(self.root, direct), ""
        base = token.rsplit("/", 1)[-1]
        hits = self._index().get(base)
        if not hits:
            return None, "missing"
        scored = sorted(((self._tier(rel_posix(self.root, h)), len(h), h)
                         for h in hits), key=lambda t: t[:2] + (t[2],))
        rel = rel_posix(self.root, scored[0][2])
        written = token.split("/")[:-1]
        found = rel.split("/")[:-1]
        if not written:
            note = "basename"
        elif written == found[-len(written):]:
            note = "partial"
        else:
            note = "rebind"
        if len(hits) > 1:
            note += "|x%d" % len(hits)
        return rel, note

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

def endpoints_of(line_field):
    """``113-121`` / ``367,378`` / ``991`` -> the ordered list of numbers written.

    A "-" span contributes both of its ends, a "," list contributes every
    member; the interior of a span is not invented here because the contract
    says the endpoints are what the row asserts.
    """
    numbers = []
    for chunk in line_field.split(","):
        for part in chunk.split("-"):
            if part:
                numbers.append(int(part))
    return numbers


def humps_of(name):
    """The camelCase / SNAKE / dotted components of one name, lowercased.

    Components shorter than MIN_HUMP_CHARS and pure numbers are dropped: they
    are not evidence that the row names the thing ("to", "Of", "520").
    """
    out = set()
    for hump in HUMP_RE.findall(name):
        if len(hump) >= MIN_HUMP_CHARS and not hump.isdigit():
            out.add(hump.lower())
    return out


def shared_identifiers(line_ids, window):
    """Which of the cited line's identifiers the citing window really names.

    Boundary containment, not substring: an identifier matches when the same
    spelling stands alone as a word ("exact"), or when it shares a hump of four
    or more characters with a word in the window ("camel", so ``rotation`` is
    satisfied by ``rotationDegrees``). Substring inside one hump is not a match
    -- that is what let ``remember`` pass on "remembers" in revision 1.

    Returns a list of (identifier, kind, matched word), so the printed report
    shows the boundary and the word that carried it.
    """
    hump_owner = {}
    for word in WORD_RE.findall(window):
        for hump in humps_of(word):
            hump_owner.setdefault(hump, word)
    matches = []
    for ident in sorted(line_ids):
        whole = re.compile(r"(?<![A-Za-z0-9_])%s(?![A-Za-z0-9_])" % re.escape(ident))
        if whole.search(window):
            matches.append((ident, "exact", ident))
            continue
        for hump in sorted(humps_of(ident)):
            owner = hump_owner.get(hump)
            if owner is not None and owner != ident:
                matches.append((ident, "camel", owner))
                break
    return matches


def format_shared(matches):
    """``guestScopeNoteFa=exact  clusterShift=camel(cluster)`` for the report."""
    return ["%s=%s" % (ident, kind) if kind == "exact"
            else "%s=%s(%s)" % (ident, kind, word)
            for ident, kind, word in matches]


def classify_endpoint(repo, rel, lineno, window):
    """One number in one citation -> (class, shared_matches, cited_line_text)."""
    if rel is None:
        return "MISSING_FILE", [], ""
    if lineno < 1:
        # Checked before indexing: lines[0 - 1] is the LAST line of the file, so
        # without this a ":0" could read OK against a line nobody cited.
        return "BAD_LINE", [], ""
    lines = repo.lines(rel)
    if lineno > len(lines):
        return "OUT_OF_RANGE", [], ""
    text = lines[lineno - 1]
    if not text.strip():
        return "EMPTY_LINE", [], text
    matches = shared_identifiers(set(IDENT_RE.findall(text)), window)
    if matches:
        return "OK", matches, text
    return "NO_COMMON_IDENTIFIER", [], text


def make_finding(doc_rel, row_no, row_text, match, repo):
    """One citation in one row -> one finding dict.

    Every number the citation writes is classified; the finding carries the
    worst verdict and the verdict of each endpoint judged.
    """
    token = match.group(0)
    path_part, line_part = token.rsplit(":", 1)
    endpoints = endpoints_of(line_part)
    rel, note = repo.resolve_noted(path_part)
    start, end = match.span()
    claim_text = row_text
    if MASK_CITATION_TOKEN:
        # Mask every path-shaped token in the row, not just the one under test,
        # so a sibling pointer cannot lend its own file name to the claim.
        claim_text = PATH_TOKEN_RE.sub(lambda m: " " * len(m.group(0)), row_text)
    window = claim_text[max(0, start - WINDOW_CHARS):end + WINDOW_CHARS]

    judged = []
    for lineno in endpoints:
        cls, matches, text = classify_endpoint(repo, rel, lineno, window)
        judged.append({"line": lineno, "class": cls, "shared": matches,
                       "text": text})
    worst = min(judged, key=lambda j: CLASS_ORDER.index(j["class"]))
    cls = worst["class"]
    shared = worst["shared"]
    text = worst["text"]
    ids = set(IDENT_RE.findall(text)) if text else set()

    wide_shared = shared
    if cls == "NO_COMMON_IDENTIFIER":
        wide_shared = shared_identifiers(ids, claim_text)
    return {
        "class": cls,
        "doc": doc_rel,
        "row": row_no,
        "id": row_id_of(row_text),
        "citation": token,
        "path_written": path_part,
        "target": rel,
        "resolve_note": note,
        "endpoints": endpoints,
        "judged": judged,
        "line": worst["line"],
        "snippet": snippet_of(text),
        "shared": format_shared(shared),
        "shared_kinds": sorted({kind for (_, kind, _) in shared}) or ["-"],
        "line_ids": sorted(ids),
        # extra diagnostic, not part of the classification:
        "wide_ok": bool(wide_shared),
        "wide_shared": format_shared(wide_shared),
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


def endpoint_verdicts_text(judged):
    """``113:NO_COMMON_IDENTIFIER,121:EMPTY_LINE`` - every endpoint judged."""
    return ",".join("%d:%s" % (j["line"], j["class"]) for j in judged)


def finding_fields(finding):
    """Tab-separated machine-readable fields, all classes.

    Field order is fixed by FINDING_HEADER; every field is TAB-free and free of
    double quotes, and there is one line per citation occurrence.
    """
    return "\t".join(no_quote(to_ascii(str(field))) for field in [
        finding["class"],
        finding["doc"],
        str(finding["row"]),
        finding["id"],
        finding["citation"],
        str(finding["target"] or "-"),
        finding["resolve_note"] or "-",
        str(finding["line"]),
        ",".join(str(n) for n in finding["endpoints"]),
        endpoint_verdicts_text(finding["judged"]),
        ",".join(finding["shared"]) or "-",
        ",".join(finding["line_ids"])[:120] or "-",
        "wide-row-ok" if finding["wide_ok"] else "wide-row-no",
        finding["reason"] or "-",
        display_snippet(finding),
    ])


FINDING_HEADER = "\t".join([
    "class", "doc", "row", "id", "citation", "target", "resolve_note", "line",
    "endpoints", "endpoint_verdicts", "shared_ids_with_boundary",
    "cited_line_ids", "whole_row_diagnostic", "known_reason", "cited_line60"])


def sort_key(finding):
    return (CLASS_ORDER.index(finding["class"]), finding["doc"], finding["row"],
            finding["citation"])


def where_resolved(finding):
    """The resolved target, printed only when resolution moved off the written path.

    A row that writes ``ui/screens/LoginScreen.kt`` and gets pointed at a copy
    under ``app/src/test`` is a silent rebind, and it has to be visible on the
    console and not only in the report's target column.
    """
    note = finding["resolve_note"]
    if not note or note == "missing" or note == "basename" or \
            finding["class"] == "MISSING_FILE":
        return ""
    if note != "partial" and finding["target"]:
        return "  -> %s  [%s]" % (finding["target"], note)
    return ""


def print_console(findings, repo, doc_files, unused_known, stream):
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    wide_rescued = sum(1 for f in findings
                       if f["class"] == "NO_COMMON_IDENTIFIER" and f["wide_ok"])
    multi = sum(1 for f in findings if len(f["endpoints"]) > 1)
    camel_only_ok = sum(1 for f in findings
                        if f["class"] == "OK" and "camel" in f["shared_kinds"]
                        and "exact" not in f["shared_kinds"])
    rebinds = [f for f in findings if f["resolve_note"].startswith("rebind")]
    emit(stream, "doc_citation_audit  root=%s  doc_files=%d  citations=%d"
         % (rel_posix(repo.root, repo.root) or ".", len(doc_files), len(findings)))
    emit(stream, "counts: " + "  ".join("%s=%d" % (cls, counts[cls])
                                        for cls in CLASS_ORDER))
    emit(stream, "indexed: %d citation occurrence(s), one report line each -- "
                 "there is no de-duplication behind these counts"
         % len(findings))
    emit(stream, "endpoints: %d occurrence(s) name more than one line number; "
                 "total numbers judged = %d"
         % (multi, sum(len(f["endpoints"]) for f in findings)))
    emit(stream, "overlap: %d OK verdict(s) rest on a camelCase component match, "
                 "not a whole-word one (see shared_ids_with_boundary)"
         % camel_only_ok)
    if rebinds:
        emit(stream, "note: %d citation(s) wrote a directory the resolved file is "
                     "not under; the target is printed after each one"
             % len(rebinds))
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
        emit(stream, "  %s:%d %s %s %s%s | %s"
             % (finding["doc"], finding["row"], finding["id"],
                finding["citation"], finding["class"],
                where_resolved(finding), display_snippet(finding)))
        shown += 1


def report_line_count(path):
    """Data lines in a written report, counted from the file itself."""
    with open(path, "rb") as handle:
        return len(handle.read().decode("ascii", "replace").rstrip("\n").split("\n")) - 1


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

    def match_in_row(self):
        """The match for THIS citation, not the first path token in the row.

        Several cases write a second, sibling path on purpose (that is what fix 1
        masks), so picking the leftmost match would judge the wrong citation.
        """
        for match in CITATION_RE.finditer(self.row):
            if match.group(0) == self.citation:
                return match
        return None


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
    # FIX 1 -- identifier boundaries, and every path in the row masked.
    # Each of these three was measured reading OK in revision 1.
    Case("fix1 remember is not satisfied by the word remembers",
         "app/src/main/java/com/rialkhan/app/ui/screens/ManualInputScreen.kt:168",
         "B-920 | the screen remembers the value, see `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix1 a sibling path no longer lends its own file name",
         "app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt:645",
         "B-921 | the money sweep lists `PersianNumberUtil.kt:367,378` and then "
         "points at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix1 NEGATIVE a whole-word name in prose still counts",
         "app/src/main/java/com/rialkhan/app/ui/screens/ManualInputScreen.kt:168",
         "B-922 | the row names `clusterShift` itself, see `@@` |",
         "OK"),
    Case("fix1 a camelCase component counts, so rotation is found by "
         "rotationDegrees",
         "app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt:101",
         "B-923 | the row claims the `rotationDegrees` value is taken at `@@` |",
         "OK"),
    # FIX 2 -- every endpoint judged, worst verdict wins.
    Case("fix2 a span judges its far end too",
         "LoginScreen.kt:373-383",
         "B-924 | `guestScopeNoteFa` is defined at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix2 a list judges the past-the-end member",
         "LoginScreen.kt:373,9999",
         "B-925 | `guestScopeNoteFa` is defined at `@@` |",
         "OUT_OF_RANGE"),
    Case("fix2 a span whose far end is blank is EMPTY_LINE",
         "LoginScreen.kt:373-375",
         "B-926 | `guestScopeNoteFa` is defined at `@@` |",
         "EMPTY_LINE"),
    Case("fix2 a span with both ends named is OK",
         "LoginScreen.kt:373-374",
         "B-927 | `guestScopeNoteFa` returns `GUEST_SCOPE_LEAD_FA` at `@@` |",
         "OK"),
    # FIX 3 -- line numbers below 1, and a visible basename rebind.
    Case("fix3 line zero is a finding, not the last line of the file",
         "LoginScreen.kt:0",
         "B-928 | anything at `@@` |",
         "BAD_LINE"),
    Case("fix3 a span starting at zero is a finding",
         "LoginScreen.kt:0-373",
         "B-929 | `guestScopeNoteFa` at `@@` |",
         "BAD_LINE"),
    Case("fix3 a directory that is wrong is resolved AND reported",
         "app/src/main/java/com/wrong/dir/LoginScreen.kt:373",
         "B-930 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    # A real quoted string on a real line: its snippet carries double quotes and
    # non-ASCII, which is exactly what the report must not export raw.
    Case("a quoted Persian string still prints as a safe snippet",
         "app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt:376",
         "B-931 | the row cites `@@` only |",
         "NO_COMMON_IDENTIFIER"),
]

# Extra assertions the class-name check alone cannot make, each keyed to the
# SELFTEST_CASES entry above by name: (kind, argument).
PINNED_FLAGS = [
    ("login 373 names the function that is really there",
     "guestScopeNoteFa=exact"),
    ("fix1 NEGATIVE a whole-word name in prose still counts",
     "clusterShift=exact"),
    ("fix1 a camelCase component counts, so rotation is found by rotationDegrees",
     "rotation=camel(rotationDegrees)"),
]

# The rebind case must carry the resolved target and say which fallback moved it.
PINNED_RESOLVE = ("fix3 a directory that is wrong is resolved AND reported",
                  "app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt",
                  "rebind")

# Zero must never print the last line of the file as its snippet.
PINNED_ZERO = "fix3 line zero is a finding, not the last line of the file"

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
    by_name = {}
    for case in SELFTEST_CASES:
        # The citation under test is picked by its own text, not by "first match
        # in the row": the masking cases deliberately write a SECOND path in the
        # row, and searching would audit that one instead.
        match = case.match_in_row()
        if match is None:
            results.append((case.name, False,
                            "CITATION_RE does not recover '%s' from its row"
                            % case.citation))
            by_name[case.name] = None
            continue
        try:
            finding = make_finding("SELFTEST.md", 1, case.row, match, repo)
        except (IOError, OSError) as exc:
            results.append((case.name, False, "unreadable: %s" % exc))
            by_name[case.name] = None
            continue
        got = finding["class"]
        want = case.expect
        ok = (got != want[1:]) if want.startswith("!") else (got == want)
        detail = "%s ids=%s snippet='%s'" % (
            got, ",".join(finding["shared"]) or "-", finding["snippet"])
        results.append((case.name, ok, detail))
        by_name[case.name] = finding

    # The boundary flag has to be printed, not just decided internally: a pass
    # that rests on a camelCase fragment must be readable in the report.
    for name, want_field in PINNED_FLAGS:
        finding = by_name.get(name)
        if finding is None:
            results.append(("boundary flag " + want_field, False,
                            "case %r did not run" % name))
            continue
        got = ",".join(finding["shared"])
        results.append(("boundary flag " + want_field, want_field in got,
                        "shared=%s" % (got or "-")))

    # The span/list parser, pinned directly: a mixed citation must judge every
    # number the row wrote, in the order written.
    parsed = [endpoints_of("991"), endpoints_of("113-121"),
              endpoints_of("367,378"), endpoints_of("100-105,140")]
    results.append(("endpoints parsed from span, list and mixed",
                    parsed == [[991], [113, 121], [367, 378], [100, 105, 140]],
                    "%s" % parsed))

    name, want_target, want_note = PINNED_RESOLVE
    finding = by_name.get(name)
    results.append(("silent basename rebind is reported",
                    finding is not None and finding["target"] == want_target
                    and finding["resolve_note"] == want_note,
                    "target=%s note=%s" % (finding and finding["target"],
                                           finding and finding["resolve_note"])))

    finding = by_name.get(PINNED_ZERO)
    results.append(("line zero does not index the last line",
                    finding is not None and finding["line"] == 0
                    and finding["snippet"] == ""
                    and finding["class"] == "BAD_LINE",
                    "line=%s class=%s snippet='%s'"
                    % (finding and finding["line"], finding and finding["class"],
                       finding and finding["snippet"])))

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

    # FIX 4: the same stored bytes indexed as LF, with a BOM, and with a lone CR.
    # The CRLF guard above only proves the real file has CRLF and that one line
    # lost its CR; it never compares against a twin, so a reader could not tell
    # whether line numbering is right or merely self-consistent.
    import tempfile
    twin_dir = tempfile.mkdtemp(prefix="dca-twins-")
    try:
        try:
            with open(os.path.join(repo.root, *crel.split("/")), "rb") as handle:
                crraw = handle.read()
            lf_path = os.path.join(twin_dir, "twin-lf.kt")
            with open(lf_path, "wb") as out:
                out.write(crraw.replace(b"\r\n", b"\n"))
            lf_lines, lf_err = read_lines(lf_path)
            crlf_lines = repo.lines(crel)
            results.append(("LF twin of the CRLF file gives the same line count",
                            lf_err is None and len(lf_lines) == len(crlf_lines),
                            "lf=%d crlf=%d %s" % (len(lf_lines or []),
                                                  len(crlf_lines), lf_err or "")))
            same_text = (lf_err is None and clno <= len(lf_lines)
                         and lf_lines[clno - 1] == crlf_lines[clno - 1])
            results.append(("LF twin indexes the SAME line number for the same text",
                            same_text,
                            "line %d lf='%s'" % (clno, to_ascii(
                                (lf_lines or [""])[clno - 1])[:50])))
            mixed = crraw.replace(b"\r\n", b"\n", 1)      # one lone-LF in a CRLF file
            mx_path = os.path.join(twin_dir, "twin-mixed.kt")
            with open(mx_path, "wb") as out:
                out.write(mixed)
            mx_lines, mx_err = read_lines(mx_path)
            results.append(("one lone-LF line does not shift the numbering",
                            mx_err is None and len(mx_lines) == len(crlf_lines)
                            and mx_lines[clno - 1] == crlf_lines[clno - 1],
                            "got %d lines want %d" % (len(mx_lines or []),
                                                      len(crlf_lines))))
            bom_path = os.path.join(twin_dir, "twin-bom.kt")
            with open(bom_path, "wb") as out:
                out.write(b"\xef\xbb\xbf" + crraw.replace(b"\r\n", b"\n"))
            bom_lines, bom_err = read_lines(bom_path)
            results.append(("BOM is dropped, not glued onto line 1",
                            bom_err is None and len(bom_lines) == len(crlf_lines)
                            and bom_lines[0] == crlf_lines[0]
                            and not bom_lines[0].startswith("\ufeff"),
                            "line1=%r" % to_ascii((bom_lines or [""])[0])[:48]))
            cr_path = os.path.join(twin_dir, "twin-cr.kt")
            with open(cr_path, "wb") as out:
                out.write(crraw.replace(b"\r\n", b"\r"))
            cr_only, cr_err = read_lines(cr_path)
            # A lone-CR file is not split: it comes back as one giant line, so a
            # citation into it is OUT_OF_RANGE - a loud finding, never a false OK.
            verdict = ("OUT_OF_RANGE" if cr_only and len(cr_only) == 1
                       else "split:%d" % len(cr_only or []))
            results.append(("lone-CR file cannot produce an OK (numbering is loud)",
                            cr_err is None and len(cr_only or []) == 1,
                            "%s -> %s" % (len(cr_only or []), verdict)))
        except (IOError, OSError, IndexError) as exc:
            results.append(("newline twin harness", False, "error: %s" % exc))
    finally:
        for name in os.listdir(twin_dir):
            os.remove(os.path.join(twin_dir, name))
        os.rmdir(twin_dir)

    # The two views of one measurement: --report holds exactly one line per
    # citation occurrence, and no field carries a raw double quote.
    rep_dir = tempfile.mkdtemp(prefix="dca-report-")
    try:
        rep_findings = [by_name["login 373 names the function that is really there"],
                        by_name["a path that exists nowhere"],
                        by_name["fix2 a span judges its far end too"],
                        by_name["a quoted Persian string still prints as a safe snippet"]]
        quoted = by_name["a quoted Persian string still prints as a safe snippet"]
        results.append(("a quoted line really does put a double quote in the raw snippet",
                        '"' in repo.lines(quoted["target"])[quoted["line"] - 1],
                        "raw=%r" % repo.lines(quoted["target"])[
                            quoted["line"] - 1].strip()[:60]))
        rep_path = os.path.join(rep_dir, "report.txt")
        write_report(rep_path, rep_findings)
        with open(rep_path, "rb") as handle:
            blob = handle.read()
        data_lines = len(blob.decode("ascii", "replace").rstrip("\n").split("\n")) - 1
        field_counts = set(len(row.split("\t")) for row in
                           blob.decode("ascii", "replace").rstrip("\n").split("\n"))
        results.append(("report has one line per citation occurrence",
                        data_lines == len(rep_findings),
                        "report=%d indexed=%d" % (data_lines, len(rep_findings))))
        results.append(("report carries no raw double quote",
                        b'"' not in blob,
                        "%d quote(s)" % blob.count(b'"')))
        results.append(("every report line splits into the header's fields",
                        len(field_counts) == 1 and field_counts.pop()
                        == len(FINDING_HEADER.split("\t")),
                        "field counts=%s" % sorted(field_counts)))
    except (IOError, OSError) as exc:
        results.append(("report agreement harness", False, "error: %s" % exc))
    finally:
        for name in os.listdir(rep_dir):
            os.remove(os.path.join(rep_dir, name))
        os.rmdir(rep_dir)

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
        # These two rows must keep their place in the list: pin by name first, so
        # a reordering fails loudly instead of adjudicating the wrong citation.
        pinned_two = ("login 383 short path = same verdict via basename",
                      "scan 307 font size is not active = true")
        rows = [(case.row, case.match_in_row())
                for case in (SELFTEST_CASES[1], SELFTEST_CASES[3])]
        results.append(("known case rows are still the pinned two",
                        tuple(case.name for case in
                              (SELFTEST_CASES[1], SELFTEST_CASES[3])) == pinned_two,
                        "got %s" % ", ".join(repr(c.name) for c in
                                             (SELFTEST_CASES[1], SELFTEST_CASES[3]))))
        findings = [make_finding("SELFTEST.md", 1, row, match, repo)
                    for row, match in rows]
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

    agreement = None
    if args.report:
        try:
            write_report(args.report, findings)
            agreement = report_line_count(args.report)
        except (IOError, OSError) as exc:
            emit(sys.stderr, "error: %s" % exc)
            return 2
    if not args.quiet:
        print_console(findings, repo, doc_files, unused_known, sys.stdout)
    if agreement is not None:
        emit(sys.stdout, "report agreement: indexed %d citation occurrence(s), "
                        "%s has %d data line(s) -> %s"
             % (len(findings), args.report, agreement,
                "AGREE" if agreement == len(findings) else "DISAGREE"))

    unadjudicated = [f for f in findings
                     if f["class"] in NONOK_CLASSES]
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    if args.quiet:
        emit(sys.stdout, "doc_citation_audit counts: " + "  ".join(
            "%s=%d" % (cls, counts[cls]) for cls in CLASS_ORDER))
        emit(sys.stdout, "indexed: %d citation occurrence(s)" % len(findings))
    if unadjudicated:
        emit(sys.stdout, "FAIL %d unadjudicated citation(s) "
                         "(MISSING_FILE=%d BAD_LINE=%d OUT_OF_RANGE=%d "
                         "EMPTY_LINE=%d NO_COMMON_IDENTIFIER=%d)"
             % (len(unadjudicated), counts["MISSING_FILE"], counts["BAD_LINE"],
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
