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

  TABLE_SHAPE           a markdown table row does not carry as many cells as its
                        OWN nearest preceding header row (not a fixed column
                        count). Reported in both directions: extra cells usually
                        mean a literal pipe was written inside prose, which
                        silently shifts every cell to its right; missing cells
                        mean the row lost a column. This class is about rows,
                        not citations, so it is printed and counted separately
                        and never written into --report (see "The --report file").
                        It is not adjudicable: a waiver would hide the very
                        shape defect the check exists to find.

Pointer parsing (what counts as a citation)
-------------------------------------------
A pointer is ``<path>:<numbers>``. The numbers may be joined by a comma or by a
dash, and the dash class is deliberately wider than ASCII: the register writes
ranges with an en dash (U+2013) as often as with a hyphen, and revision 2
indexed such a range as its FIRST number only -- the second endpoint was never
judged and the row read OK. U+2010, U+2011,
U+2012, U+2013, U+2014 and U+2212 are separators now.

Two ways a pointer can be written badly are indexed anyway and flagged, because
a gate that omits a claim silently is worse than one that mis-flags it:

  nonconforming-pin     whitespace between the colon and the first number
                        (``LoginScreen.kt: 383``). Revision 2 did not index
                        these at all, so a past-the-end pointer simply vanished
                        from the count.
  truncated-pointer     the character right after the parsed number is still a
                        digit, a comma or a dash of any kind (including a dash
                        outside the separator class, or a dangling separator
                        with no number after it). The parse stopped mid-pointer;
                        whatever was written past it is not judged.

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
substring that is NOT a whole hump of a window word is not evidence:
``remember`` is not satisfied by ``remembers``, nor ``count`` by ``counted``,
nor ``return`` by ``returns`` - each of those was measured passing an ``OK`` in
revision 1 by collision with the row's own prose. Component matching is
case-insensitive; the matched word is printed with the flag (``clusterShift=
camel(cluster)``) so a pass that rests on a fragment is visible to whoever
adjudicates it.

Hump matching is TWO-DIRECTIONAL, and that is the honest limit of an OK. The
cited line's word only has to be one hump of a longer word in the window, so a
row naming ``BooleanState`` reads OK against a line holding ``granted:
Boolean,`` - the row never says anything about a Boolean, it just happens to
contain the word as a piece. Such a pass is labelled ``weak-camel``: on the
finding row itself (the ``pointer_flags`` column of --report and, on the
console, a dedicated ``weak-camel OK`` section printed after the findings), not
only in the aggregate count, because an aggregate count cannot be adjudicated
one row at a time. ``weak-camel`` is a label, not a class: it never turns a
passing citation into a finding and never removes one.

Line numbers of a row
---------------------
A row's id is read from its FIRST CELL only (the text between the leading pipe
and the next one, or the text before the first colon in a ledger line). Revision
2 took the leftmost id-shaped token ANYWHERE in the row, which is not the row's
id: measured on a step-ledger recipe line that has no id cell, the same row
reported ``w6-07`` before a prose edit and ``B-50`` after it, silently
un-matching its own adjudication. A row with no id cell reports ``-`` and an
adjudication can never match it -- silence has to name the row it excuses.

FIX 8 keeps that discipline and closes the hole it opened. A step-ledger TABLE row's first cell is
its step NUMBER, which is not id-shaped, so 22 findings in ``docs/STEPS.md`` were permanently
unadjudicable and two honest adjudications had to be retired (w6-10 sections 4 and 10). The number
is still the cell and not prose, so it now names the row as ``step-50``; register ids are matched
first, and a bullet line with no first cell of its own still reports ``-``. Six of the seven
out-of-range findings in this tree were step-ledger citations, which is how the cost of that hole
was measured rather than argued.

FIX 9 closes the next hole of the same kind, found by breaking the bare-pointer sweep on purpose. A
step note written as a BULLET has no first cell, so naming its pointer made the finding visible and
permanently unexcusable (``-``), while leaving it unnamed hid it from both tools. A bullet that opens
with the step word and its number states its own identity in the position a table row's first cell
occupies, so ``- **step 07** ...`` names its row as ``step-7``. An ordinary bullet that opens with
prose still reports ``-``, and the selftest holds both directions: the rule was broken twice -- once
by making every bullet claim no id (two checks went red) and once by making every bullet claim one
(twelve went red) -- so neither the hole nor the excuse behind it is unmeasured.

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
TAB-separated, and the delimiter is stated inside the file itself: the header's
first field is the comment ``#DELIMITER=TAB#class``, so a reader that never saw
this docstring still finds the delimiter in line 1. Data rows carry the class in
that field. One header line, then exactly one line per citation OCCURRENCE
(every class, including OK), so ``wc -l`` of the report minus its header equals
the ``indexed`` total the console prints. There is no de-duplication, no merging
of repeated citations, and no per-row collapsing: a citation written twice in
one row is two occurrences and two lines. TABLE_SHAPE rows are NOT written here
-- they are not citation occurrences, and adding a second line kind to a file
the controller parses would move the line count under a reader that does not
know about it.

Quote-safe: no field ever contains a raw double quote, a TAB, a CR or a newline.
Double quotes from Kotlin/XML source lines are exported as single quotes
(``'``), because a quote-aware reader treats a raw ``"`` as the start of a quoted
field, swallows the following TABs and eats whole rows -- that is how about forty
register findings were lost from a TSV parsed with a comma reader this session,
and three published numbers were wrong because of it. Split on "\t" and the field
count is always the header's; the header names every column, so a reader that
splits on the wrong character gets a field count that disagrees with the header
instead of a silently merged row.

Usage
-----
  python tools/doc_citation_audit.py [--root PATH] [--report OUT.txt]
                                     [--known KNOWN.txt] [--quiet] [--selftest]

Exit codes: 0 every non-OK citation and every table row is adjudicated, 1 at
least one is not, 2 bad arguments or unreadable input.

The --known key is (doc path, citation exactly as the gate prints it, row id),
so an adjudication has to be copied from the finding line and can only excuse a
row in the document it names: ``LoginScreen.kt:383`` and
``app/src/main/java/.../LoginScreen.kt:383`` and ``LoginScreen.kt:383,373`` are
three different citations, each needing its own line, and one line in
``docs/ISSUES.md`` never silences the same pointer written in ``docs/STEPS.md``.
Case is folded, spelling is not. A line written without the doc path is not
applied at all: it is printed as a legacy adjudication and counted, because a
key that matches every document is a standing waiver for documents nobody
adjudicated. The run prints which rows each applied adjudication silenced, so an
entry that excuses more rows than its author meant is visible on the console.
"""

from __future__ import print_function

import argparse
import csv
import os
import re
import sys
import unicodedata

# ---------------------------------------------------------------- constants --

# FIX 1: the dash characters that join a line range, built from code points so
# this source stays pure ASCII. U+2010 HYPHEN, U+2011 NON-BREAKING HYPHEN,
# U+2012 FIGURE DASH, U+2013 EN DASH, U+2014 EM DASH, U+2212 MINUS SIGN.
RANGE_DASH_ORDS = (0x2010, 0x2011, 0x2012, 0x2013, 0x2014, 0x2212)
RANGE_DASHES = "".join(chr(ord_) for ord_ in RANGE_DASH_ORDS)

# Everything that may sit between two line numbers inside one pointer.
NUM_SEPARATORS = "-" + RANGE_DASHES + ","
NUM_SEP_CLASS = "[" + re.escape(NUM_SEPARATORS) + "]"

# A citation is a path-ish token, one of the audited extensions, colon, then
# EVERY number the row writes about it: a single line, a "-" span, a "," list,
# or a mix (``File.kt:100-105,140``). Revision 1 stopped at the first number, so
# 79 span/list citations in the docs were classified on one endpoint only.
#
# FIX 1 adds the non-ASCII dashes to the separator class. FIX 2 adds the
# optional whitespace after the colon and captures it as ``ws``: a pointer
# written ``LoginScreen.kt: 383`` used to be invisible to the gate (the
# reviewer's scratch held 6 pointers, the tool indexed 5, and the past-the-end
# one vanished), so it is indexed now and labelled nonconforming-pin.
CITATION_RE = re.compile(
    r"(?P<path>[A-Za-z0-9_./-]+\.(?:kt|kts|java|xml|py|gradle))"
    r":(?P<ws>[ \t]{0,8})(?P<lines>[0-9]+(?:%s[0-9]+)*)" % NUM_SEP_CLASS)

# Any path-shaped token, cited or not: the same body as CITATION_RE with the
# line suffix optional. Every one of these is masked out of the citing row
# before the overlap test, because a file name written in a row is a pointer,
# not a claim about the line under test. Revision 1 masked only the citation
# under test, so a sibling path in the same row could satisfy an identifier:
# row 106's ``MainViewModel.kt:645`` read OK on "Persian", a fragment of the
# unrelated ``PersianNumberUtil.kt:367,378`` two cells away. The suffix accepts
# the same wider separator class and the same optional whitespace, so a masked
# token and an indexed pointer cover the same characters.
PATH_TOKEN_RE = re.compile(
    r"[A-Za-z0-9_./-]*[A-Za-z0-9_./-]+\.(?:kt|kts|java|xml|py|gradle)"
    r"(?::[ \t]{0,8}[0-9]+(?:%s[0-9]+)*)?" % NUM_SEP_CLASS)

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

# A row's own id shape. The id must sit at the START of the row's first cell
# (see row_id_of), so this is only half of the rule.
ROW_ID_RE = re.compile(r"\b([A-Za-z]{1,3}[A-Za-z0-9]{0,3}-[0-9]{1,4})\b")
ROW_ID_AT_START = re.compile(r"[\s>*+-]*[*_]*\s*" + ROW_ID_RE.pattern)

# FIX 4 made prose-scraped ids impossible, and with them the step ledger's own rows: their first
# cell is a step NUMBER, which is not id-shaped, so 22 findings could never be excused and two
# honest adjudications had to be retired rather than re-keyed (w6-10 sections 4 and 10). A step
# number is exactly as stable as a register id -- it IS the first cell, not prose -- so it names
# the row as `step-50`. Built from codepoints because this file stays pure ASCII: a checker that
# cannot be printed on the host console cannot be audited on it either.
STEP_PAD_CHARS = "".join([chr(0x2705), chr(0x200F), chr(0x200E), chr(0x00A0), chr(0x2026)])
PERSIAN_DIGIT_TO_ASCII = dict((chr(0x06F0 + i), str(i)) for i in range(10))
PERSIAN_DIGIT_RUN = re.compile(r"^[0-9%s]{1,3}$" % "".join(PERSIAN_DIGIT_TO_ASCII))


def step_id_of(cell):
    """`step-N` when the first cell is a step number and nothing else, else None."""
    bare = "".join(ch for ch in cell if ch not in STEP_PAD_CHARS and ch not in " \t")
    bare = bare.strip("*_")
    if not bare or not PERSIAN_DIGIT_RUN.match(bare):
        return None
    digits = "".join(PERSIAN_DIGIT_TO_ASCII.get(ch, ch) for ch in bare)
    return "step-%d" % int(digits)


# FIX 9: a step note written as a BULLET rather than a table row. The bare-pointer sweep's own break
# probe measured what this leaves behind: a bullet carrying a bare number and no file name is dropped
# by the sweep (nothing to bind it to), and once the file is named the citation gate sees the finding
# but has no first cell to read an id from, so the row reports `-` and the finding cannot be excused
# honestly at all. A bullet that opens with the step word and its number states its own identity --
# as stable as the ledger's first cell, and in the same position -- so it names the row the same way.
QADAM_WORD = "".join(chr(c) for c in (0x0642, 0x062F, 0x0645))
BULLET_STEP = re.compile(r"^[\s>*+-]*[*_]*" + QADAM_WORD + r"\s*([0-9%s]{1,3})"
                         % "".join(PERSIAN_DIGIT_TO_ASCII))


def bullet_step_id_of(row_text):
    """`step-N` for a line that opens with the step word and a step number, else None."""
    hit = BULLET_STEP.match(row_text.strip())
    if not hit:
        return None
    digits = "".join(PERSIAN_DIGIT_TO_ASCII.get(ch, ch) for ch in hit.group(1))
    return "step-%d" % int(digits)

# FIX 7: markdown table shape. A cell break is a pipe that is not backslash
# escaped -- that is how a renderer counts, and it is exactly why an UNESCAPED
# literal pipe written inside prose shifts every cell to its right.
TABLE_PIPE_RE = re.compile(r"(?<!\\)\|")
TABLE_SEP_CELL_RE = re.compile(r"^:?-+:?$")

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
# and for the "first 40" cut. Lowest index wins. TABLE_SHAPE is a ROW finding,
# not a citation verdict: it never appears in an endpoint's judged list, and
# NONOK_CLASSES stays citation-only so the unadjudicated-citation count cannot
# be padded or diluted by table rows.
CLASS_ORDER = ("MISSING_FILE", "BAD_LINE", "OUT_OF_RANGE", "EMPTY_LINE",
               "NO_COMMON_IDENTIFIER", "TABLE_SHAPE", "KNOWN", "OK")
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


def cell_of(row_text, pos):
    """The pipe-delimited cell containing ``pos`` -- the scope a register label actually governs.

    A row is a handful of cells: the defect, where it stood, the fix, the acceptance. "This number
    is the state before the change" said at the head of one cell labels every pointer in that cell
    and none in the next, so that is the boundary a class (c) premise has to be checked against.
    """
    if "|" not in row_text:
        return row_text
    left = row_text.rfind("|", 0, pos)
    right = row_text.find("|", pos)
    if left < 0:
        left = 0
    return row_text[left + 1: right if right >= 0 else len(row_text)]


def first_cell_of(row_text):
    """The row's own first cell, or the whole line when it is not a table row.

    Register rows are ``| B-47 | ... |`` so the first cell is the text between
    the leading pipe and the next unescaped one. Ledger rows are ``B-47: ...``
    so the text before the first colon plays the same part; a row written with
    cells but no leading pipe (``B-900 | prose |``) is split on the first pipe.
    """
    stripped = row_text.strip()
    if stripped.startswith("|"):
        cells = table_cells(stripped)
        return cells[0] if cells else ""
    head = re.split(r"[:|]", stripped, maxsplit=1)[0]
    return head


def row_id_of(row_text):
    """The citing row's own id: read from its FIRST CELL only, else ``-``.

    FIX 4. Revision 2 took the leftmost id-shaped token anywhere in the row and
    its docstring called that the row's id. Measured counterexample: a step-ledger
    recipe line with no id cell reported ``w6-07`` before a prose edit and
    ``B-50`` after one, which silently un-matched its adjudication -- so an id
    found in prose is not the row's id, and a row with no id cell must say so.

    FIX 8. The same discipline then made the step ledger unadjudicable, because a ledger row's
    first cell is its step NUMBER. That is still the cell and not prose, so it names the row as
    ``step-50``; the register's ``B-16``-shaped ids are matched first and are unaffected.
    """
    cell = first_cell_of(row_text).strip()
    hit = ROW_ID_AT_START.match(cell)
    if hit:
        return hit.group(1)
    step = step_id_of(cell)
    if step:
        return step
    return bullet_step_id_of(row_text) or "-"


def table_cells(text):
    """Split a markdown table row into cells, or None when the line is not one.

    Cell breaks are unescaped pipes; an escaped ``\\|`` is prose inside a cell.
    Leading and trailing pipes are row delimiters, not empty cells.
    """
    stripped = text.strip()
    if not stripped.startswith("|"):
        return None
    body = stripped[1:]
    if body.endswith("|") and not body.endswith("\\|"):
        body = body[:-1]
    return TABLE_PIPE_RE.split(body)


def is_separator_row(cells):
    """True for the ``| :-- | :-- |`` row that makes a header a header."""
    if not cells or len(cells) < 2:
        return False
    return all(cell.strip() and TABLE_SEP_CELL_RE.match(cell.strip())
               for cell in cells)


def check_table_shape(doc_rel, lines):
    """FIX 7: every table row must carry as many cells as its OWN header.

    The nearest preceding header row is the one that governs a row, never a
    hard-coded column count: the register's B-section table has five columns and
    its C-section table has five, while the ledger has four, so a fixed number
    would "fix" healthy rows. The header stays in force across blank lines (a
    register row separated from its header by a blank line is still the same
    table for a human reader) but is dropped as soon as real prose or a heading
    appears, so prose two sections down is never judged against an old count.
    """
    out = []
    total = len(lines)
    header_cells, header_row = None, 0
    index = 0
    while index < total:
        cells = table_cells(lines[index])
        if cells is None:
            if lines[index].strip():            # prose, not padding: table over
                header_cells, header_row = None, 0
            index += 1
            continue
        ahead = table_cells(lines[index + 1]) if index + 1 < total else None
        if is_separator_row(cells):
            if header_cells is not None and len(cells) != header_cells:
                out.append(make_shape_finding(doc_rel, lines, index + 1,
                                              header_row, header_cells, cells))
            index += 1
            continue
        if ahead is not None and is_separator_row(ahead):
            header_row, header_cells = index + 1, len(cells)
            if len(ahead) != header_cells:      # the separator must match too
                out.append(make_shape_finding(doc_rel, lines, index + 2,
                                              header_row, header_cells, ahead))
            index += 2
            continue
        if header_cells is not None and len(cells) != header_cells:
            out.append(make_shape_finding(doc_rel, lines, index + 1,
                                          header_row, header_cells, cells))
        index += 1
    return out


def make_shape_finding(doc_rel, lines, row_no, header_row, header_cells, cells):
    """One badly shaped table row, reported in whichever direction it is wrong."""
    delta = len(cells) - header_cells
    text = lines[row_no - 1]
    return {
        "class": "TABLE_SHAPE",
        "doc": doc_rel,
        "row": row_no,
        "id": row_id_of(text),
        "citation": "-",
        "target": doc_rel,
        "resolve_note": "-",
        "line": 0,
        "endpoints": [],
        "judged": [],
        "snippet": to_ascii(text.strip()[:SNIPPET_CHARS]),
        "shared": [],
        "shared_kinds": ["-"],
        "line_ids": [],
        "wide_ok": False,
        "wide_shared": [],
        "known": False,
        "reason": "",
        "flags": ["cells-%+d" % delta, "header-at-%d" % header_row],
        "cells": len(cells),
        "header_cells": header_cells,
        "header_row": header_row,
        "delta": delta,
        "direction": "extra" if delta > 0 else "missing",
    }


def trailing_truncation(row_text, end):
    """FIX 1: the character that shows a pointer was cut short, or ``""``.

    Anything still pointing at more line numbers after the parsed number means
    the gate could not take the whole pointer: a dash outside the separator
    class (U+2015, or whatever gets pasted next month), a comma-space list the
    parser stopped at, a dangling separator with no number after it. Silent
    truncation is the failure mode this function exists to make loud.
    """
    if end >= len(row_text):
        return ""
    char = row_text[end]
    if char.isdigit() or char in NUM_SEPARATORS:
        return char
    if unicodedata.category(char) == "Pd":       # any dash punctuation
        return char
    return ""


# -------------------------------------------------------------- measurement  --

def endpoints_of(line_field):
    """``113-121`` / ``367,378`` / ``991`` -> the ordered list of numbers written.

    A "-" span contributes both of its ends, a "," list contributes every
    member; the interior of a span is not invented here because the contract
    says the endpoints are what the row asserts. FIX 1: the non-ASCII dash
    characters are folded onto "-" first, so a range written with an en dash
    judges both of its ends instead of quietly losing the second one.
    """
    flat = line_field
    for char in RANGE_DASHES:
        flat = flat.replace(char, "-")
    numbers = []
    for chunk in flat.split(","):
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
    worst verdict and the verdict of each endpoint judged. ``flags`` records the
    ways the POINTER itself was written badly (F1 truncation, F2 whitespace
    after the colon) and the ways the PASS is weak (F5 weak-camel, F4 no id
    cell), so an adjudicator sees them on the row instead of in an aggregate.
    """
    token = match.group(0)
    path_part = match.group("path")
    line_part = match.group("lines")
    endpoints = endpoints_of(line_part)
    rel, note = repo.resolve_noted(path_part)
    start, end = match.span()
    claim_text = row_text
    if MASK_CITATION_TOKEN:
        # Mask every path-shaped token in the row, not just the one under test,
        # so a sibling pointer cannot lend its own file name to the claim.
        claim_text = PATH_TOKEN_RE.sub(lambda m: " " * len(m.group(0)), row_text)
    window = claim_text[max(0, start - WINDOW_CHARS):end + WINDOW_CHARS]

    flags = []
    if match.group("ws"):
        flags.append("nonconforming-pin")
    residual = trailing_truncation(row_text, end)
    if residual:
        flags.append("truncated-pointer-u%04x" % ord(residual))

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
    shared_kinds = sorted({kind for (_, kind, _) in shared}) or ["-"]
    if cls == "OK" and shared_kinds != ["exact"]:
        # FIX 5: an OK with no whole-word evidence rests on a hump alone.
        flags.append("weak-camel")
    row_id = row_id_of(row_text)
    if row_id == "-":
        flags.append("no-id-cell")

    wide_shared = shared
    if cls == "NO_COMMON_IDENTIFIER":
        wide_shared = shared_identifiers(ids, claim_text)
    return {
        "class": cls,
        "doc": doc_rel,
        "row": row_no,
        "id": row_id,
        "citation": token,
        "path_written": path_part,
        "target": rel,
        "resolve_note": note,
        "endpoints": endpoints,
        "judged": judged,
        "line": worst["line"],
        "snippet": snippet_of(text),
        # the raw citing row, so an adjudication's own premise can be re-checked against it
        "row_text": row_text,
        # the same +/-200-character window the identifier test uses: a class (c) waiver's label
        # has to be here, because this is the clause the number is being read against
        "claim_window": window,
        # the cell the pointer sits in, which is the unit a register label actually governs: a
        # row's evidence cell may open with "before the correction" and every pointer inside that
        # cell is then labelled, while a phrase in some other cell says nothing about them
        "claim_cell": cell_of(row_text, start),
        "shared": format_shared(shared),
        "shared_kinds": shared_kinds,
        "line_ids": sorted(ids),
        # extra diagnostic, not part of the classification:
        "wide_ok": bool(wide_shared),
        "wide_shared": format_shared(wide_shared),
        "known": False,
        "reason": "",
        "flags": flags,
    }


def audit_docs(repo, doc_files):
    """Every citation in every doc row, plus every badly shaped table row.

    Returns (citation findings, table-shape findings). They are kept apart
    because the report file is defined as one line per citation occurrence, and
    because a shape finding has no citation to adjudicate against.
    Raises IOError on unreadable input.
    """
    findings = []
    shapes = []
    for path in doc_files:
        doc_rel = rel_posix(repo.root, path)
        lines, err = read_lines(path)
        if err:
            raise IOError("%s (%s)" % (err, doc_rel))
        shapes.extend(check_table_shape(doc_rel, lines))
        for row_no, row_text in enumerate(lines, 1):
            for match in CITATION_RE.finditer(row_text):
                findings.append(
                    make_finding(doc_rel, row_no, row_text, match, repo))
    return findings, shapes


# ------------------------------------------------------------- adjudication  --

def load_known(path):
    """Read an adjudication file. Returns (entries, unusable, err)."""
    entries = []
    if not path:
        return set(), [], None
    try:
        with open(path, "rb") as handle:
            raw = handle.read()
    except OSError as exc:
        return set(), [], "cannot read --known %s: %s" % (path, exc)
    return load_known_text(raw.decode("utf-8", "replace"))


def load_known_text(text):
    """Parse ``<doc> <citation> <row-id> [<reason>]`` lines.

    Returns (entries, unusable, err). FIX 3: the document path is part of the
    key, so one adjudication can never pre-waive the same pointer written in
    another document. A line without it is not applied at all -- it comes back in
    ``unusable`` with the reason and is printed on the console, because silently
    honouring a document-wide key is the bug being closed. FIX 4: a row id of
    ``-`` (a row with no id cell) is refused for the same reason.
    """
    entries = set()
    unusable = []
    for line in text.split("\n"):
        row = line.strip()
        if not row or row.startswith("#"):
            continue
        parts = row.split(None, 3)
        if not parts[0].lower().endswith(".md"):
            unusable.append((row, "first field must be the doc path (docs/ISSUES.md)"))
            continue
        if len(parts) < 3:
            unusable.append((row, "needs <doc> <citation> <row-id> [<reason>]"))
            continue
        doc, citation, row_id = parts[0], parts[1], parts[2]
        reason = parts[3] if len(parts) > 3 else ""
        if row_id == "-":
            unusable.append((row, "row id '-' excuses nothing: a row with no id "
                                  "cell has no identity to adjudicate"))
            continue
        entries.add((doc.lower(), citation.lower(), row_id.lower(), reason))
    return entries, unusable, None


CLASS_C_MARKERS = (
    # the register's own label for "this number is where it stood before the change", built from
    # codepoints so this file stays pure ASCII and no hand-typed RTL can carry a defect in
    "".join(chr(c) for c in (0x067E, 0x06CC, 0x0634, 0x0020, 0x0627, 0x0632, 0x0020,
                             0x0627, 0x0635, 0x0644, 0x0627, 0x062D)),
    "".join(chr(c) for c in (0x067E, 0x06CC, 0x0634, 0x0020, 0x0627, 0x0632, 0x0020,
                             0x0627, 0x06CC, 0x0646)),
    "".join(chr(c) for c in (0x067E, 0x06CC, 0x0634, 0x200C, 0x062A, 0x0631)),
    # the register's other two words for "this number was re-read and is the older state":
    # "it was stale" and "re-read"
    "".join(chr(c) for c in (0x06A9, 0x0647, 0x0646, 0x0647, 0x0020, 0x0628, 0x0648,
                             0x062F)),
    "".join(chr(c) for c in (0x0628, 0x0627, 0x0632, 0x062E, 0x0648, 0x0627, 0x0646, 0x06CC)),
    "".join(chr(c) for c in (0x0627, 0x0632, 0x0020, 0x062F, 0x0631, 0x062E, 0x062A,
                             0x0020, 0x0628, 0x06CC, 0x0631, 0x0648, 0x0646, 0x0020,
                             0x0631, 0x0641, 0x062A)),
    "pre-correction", "before the correction", "before the fix", "before it was fixed",
    "closed by removal", "superseded", "retracted", "was rotted",
    "had pinned", "then-current", "at that revision",
)
# Deliberately absent: the bare Persian for "was deleted", and English "no longer". Both occur in
# cells for unrelated reasons, and a premise met by accident is not a premise check -- measured here,
# where one of them let a class (c) waiver pass on a cell whose deletion sentence was about a
# different component entirely.
# Deliberately NOT included: "no longer" and the bare Persian for "was deleted". Both appear in
# cells for unrelated reasons, and a marker that can be met by accident is not a premise check --
# measured on this tree, where one of them let a waiver pass on a cell whose deletion sentence was
# about a different component altogether.


def row_marks_pre_correction(row_text):
    """Does the citing row itself call this number the state before a change?

    The words are written as escapes in a deliberately ASCII file: they are compared, never
    displayed, and a hand-typed RTL needle is exactly how a spelling defect once entered the
    checker that was supposed to catch it.
    """
    low = row_text.lower()
    for marker in CLASS_C_MARKERS:
        if marker in row_text or marker in low:
            return True
    return False


def apply_known(findings, entries):
    """Tag adjudicated citations KNOWN (they still print).

    Returns (unused keys, silenced map). The key is (doc, citation, row id), so
    an entry that excuses more rows than its author meant is printed as a list
    of rows rather than as a silent count. A finding from a row with no id cell
    is never matched: F4 makes that refusal loud instead of leaving it to
    whoever notices the waiver.

    A ``class (c)`` waiver asserts a fact about the citing row -- that the row
    itself calls the number the state before a change. That premise used to be
    checked only by the script that wrote the key, which lives outside the
    repository and so could not fire again for anyone else: three keys were
    measured saying "the row labels this pre-correction" of rows that carry no
    such label. The check now lives here, and a refused key simply does not
    apply -- the finding stays red and the key is reported unused.
    """
    by_key = {}
    for doc, citation, row_id, reason in entries:
        by_key.setdefault((doc, citation, row_id), reason)
    used = set()
    silenced = {}
    for finding in findings:
        if finding["class"] == "OK":
            continue
        if finding["id"] == "-":
            continue
        key = (finding["doc"].lower(), finding["citation"].lower(),
               finding["id"].lower())
        reason = by_key.get(key)
        if reason is None:
            continue
        if reason.lower().startswith("class (c)") and not row_marks_pre_correction(
                finding.get("claim_cell") or finding.get("row_text", "")):
            finding["c_refused"] = True
            continue
        finding["class"] = "KNOWN"
        finding["known"] = True
        finding["reason"] = reason
        used.add(key)
        silenced.setdefault(key, []).append("%s:%d" % (finding["doc"],
                                                       finding["row"]))
    return {(doc, cit, rid) for (doc, cit, rid) in by_key
            if (doc, cit, rid) not in used}, silenced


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
    """Tab-separated machine-readable fields, all citation classes.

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
        ",".join(finding["flags"]) or "-",
    ])


# FIX 6: the delimiter is written INTO the file, in the first header field, so a
# reader that never saw the docstring still learns how to split the line. The
# comment lives inside a field (not on a line of its own) so the report stays
# exactly one header line plus one line per citation occurrence -- the promise
# the agreement check and every external ``wc -l`` depend on.
REPORT_DELIMITER_NOTE = "#DELIMITER=TAB#class"

FINDING_HEADER = "\t".join([
    REPORT_DELIMITER_NOTE, "doc", "row", "id", "citation", "target",
    "resolve_note", "line", "endpoints", "endpoint_verdicts",
    "shared_ids_with_boundary", "cited_line_ids", "whole_row_diagnostic",
    "known_reason", "cited_line60", "pointer_flags"])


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


def flags_text(finding):
    """``flags=weak-camel`` for a console line, or ```` when there is nothing."""
    return (" flags=%s" % ",".join(finding["flags"])) if finding["flags"] else ""


def print_console(findings, shapes, repo, doc_files, unused_known, silenced,
                  unusable_known, stream):
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    counts["TABLE_SHAPE"] = len(shapes)
    wide_rescued = sum(1 for f in findings
                       if f["class"] == "NO_COMMON_IDENTIFIER" and f["wide_ok"])
    multi = sum(1 for f in findings if len(f["endpoints"]) > 1)
    camel_only_ok = sum(1 for f in findings
                        if f["class"] == "OK" and "camel" in f["shared_kinds"]
                        and "exact" not in f["shared_kinds"])
    rebinds = [f for f in findings if f["resolve_note"].startswith("rebind")]
    nonconf = [f for f in findings if "nonconforming-pin" in f["flags"]]
    truncated = [f for f in findings
                 if any(fl.startswith("truncated-pointer") for fl in f["flags"])]
    no_id = [f for f in findings if "no-id-cell" in f["flags"]]
    weak = [f for f in findings if "weak-camel" in f["flags"]]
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
                 "not a whole-word one; all %d are labelled weak-camel on their own "
                 "line (see pointer_flags)"
         % (camel_only_ok, len(weak)))
    # F1/F2/F4: pointers the parser had to stretch to catch, and rows whose
    # identity is missing. Printed even at zero so a silence is always a fact
    # about the docs, never about which lines the summary happens to mention.
    emit(stream, "nonconforming pin: %d pointer(s) written with whitespace after "
                 "the colon -- indexed anyway, flagged in pointer_flags"
         % len(nonconf))
    emit(stream, "truncated pointer: %d occurrence(s) still carry a digit, comma "
                 "or dash after the last number parsed (see truncated-pointer-uXXXX)"
         % len(truncated))
    emit(stream, "no id cell: %d occurrence(s) cite from a row with no id cell; "
                 "an adjudication can never match these" % len(no_id))
    emit(stream, "table shape: %d row(s) do not match their own header row"
         % len(shapes))
    if rebinds:
        emit(stream, "note: %d citation(s) wrote a directory the resolved file is "
                     "not under; the target is printed after each one"
             % len(rebinds))
    for key in sorted(silenced):
        rows = silenced[key]
        emit(stream, "adjudication %s %s %s silenced %d row(s): %s"
             % (key[0], key[1], key[2], len(rows), ", ".join(sorted(set(rows)))))
    if unused_known:
        emit(stream, "note: %d --known entries matched nothing (stale adjudication): %s"
             % (len(unused_known), "; ".join(sorted("%s %s %s" % k
                                                    for k in unused_known))))
    for row, why in unusable_known:
        emit(stream, "note: --known line not applied (%s): %s"
             % (to_ascii(why), to_ascii(row[:70])))
    if wide_rescued:
        emit(stream, "note: %d of the NO_COMMON_IDENTIFIER findings would read OK "
                     "if the window were the whole row instead of +/-200 chars"
             % wide_rescued)
    bad = sorted([f for f in findings if f["class"] != "OK"], key=sort_key)
    if bad:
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
            emit(stream, "  %s:%d %s %s %s%s%s | %s"
                 % (finding["doc"], finding["row"], finding["id"],
                    finding["citation"], finding["class"],
                    where_resolved(finding), flags_text(finding),
                    display_snippet(finding)))
            shown += 1
    elif not shapes:
        emit(stream, "no findings")
    if shapes:
        # F7 printed as its own section, AFTER the citation findings, so it can
        # never push a false witness off the console under the 40-line cap.
        emit(stream, "")
        emit(stream, "TABLE_SHAPE (%d)" % len(shapes))
        for finding in sorted(shapes, key=sort_key)[:MAX_CONSOLE_FINDINGS]:
            emit(stream, "  %s:%d %s %d cell(s) vs header %d at line %d (%s %d)%s"
                 % (finding["doc"], finding["row"], finding["id"],
                    finding["cells"], finding["header_cells"],
                    finding["header_row"], finding["direction"],
                    abs(finding["delta"]),
                    "  | " + finding["snippet"][:40] if finding["snippet"] else ""))
        if len(shapes) > MAX_CONSOLE_FINDINGS:
            emit(stream, "  ... %d more table-shape row(s)"
                 % (len(shapes) - MAX_CONSOLE_FINDINGS))
    if weak:
        # F5: a pass that rests on a hump alone is printed for adjudication, in
        # its own capped section, so listing it never costs a real finding a slot.
        emit(stream, "")
        emit(stream, "weak-camel OK (%d) -- passing only because a word on the "
                     "cited line is a piece of a longer word in the row" % len(weak))
        for finding in sorted(weak, key=sort_key)[:MAX_CONSOLE_FINDINGS]:
            emit(stream, "  %s:%d %s %s %s%s"
                 % (finding["doc"], finding["row"], finding["id"],
                    finding["citation"], ",".join(finding["shared"]) or "-",
                    flags_text(finding)))
        if len(weak) > MAX_CONSOLE_FINDINGS:
            emit(stream, "  ... %d more weak-camel OK(s) (use --report)"
                 % (len(weak) - MAX_CONSOLE_FINDINGS))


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
    # FIX 1: a range joined by a non-ASCII dash. Before the fix the pointer was
    # indexed as its FIRST number, so this case did not even exist for the
    # harness -- CITATION_RE could not recover the citation from its own row.
    Case("fix1 an en dash range judges both endpoints",
         "LoginScreen.kt:373" + chr(0x2013) + "383",
         "B-940 | `guestScopeNoteFa` is defined across `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix1 a dash outside the separator class truncates loudly",
         "LoginScreen.kt:373",
         "B-941 | `guestScopeNoteFa` is defined at @@" + chr(0x2015)
         + "374 and further |",
         "OK"),
    Case("fix1 a dangling separator with no number after it is flagged",
         "LoginScreen.kt:373",
         "B-942 | `guestScopeNoteFa` is defined at @@- and onward |",
         "OK"),
    Case("fix1 a comma-space list is flagged as truncated",
         "LoginScreen.kt:373",
         "B-943 | `guestScopeNoteFa` is defined at @@, 374 |",
         "OK"),
    # FIX 2: a pointer with whitespace after the colon used to be invisible.
    Case("fix2 a space pin past the last line is indexed",
         "LoginScreen.kt: 9999",
         "B-944 | anything at `@@` |",
         "OUT_OF_RANGE"),
    Case("fix2 a space pin still needs the same evidence to pass",
         "LoginScreen.kt: 373",
         "B-945 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    # FIX 5: an OK that rests on a hump alone must say so on its own row.
    Case("fix5 a hump-only OK is labelled weak-camel",
         "ReceiptCameraPreview.kt:130",
         "B-946 | the row names `BooleanState` at `@@` |",
         "OK"),
    Case("fix5 NEGATIVE a whole-word OK is not weak-camel",
         "ReceiptCameraPreview.kt:130",
         "B-947 | the row names `granted` at `@@` |",
         "OK"),
    # FIX 4: an id found in prose is not the row's id.
    Case("fix4 an id written in prose does not become the row id",
         "LoginScreen.kt:373",
         "- [ ] the recipe says w6-07 supersedes B-50, see `@@` for "
         "`guestScopeNoteFa`",
         "OK"),
    Case("fix4 a table row without an id cell reports no id",
         "LoginScreen.kt:373",
         "| cites the file as `@@` | prose naming B-16 in a later cell |",
         "NO_COMMON_IDENTIFIER"),
]

# FIX 1/2/4/5: the ways a POINTER or a PASS are weak have to be readable on the
# finding row, so they are asserted as flags, not as classes. Each pair is
# (case name, flag or flag prefix); every one of these was absent in revision 2.
PINNED_POINTER_FLAGS = [
    ("fix1 an en dash range judges both endpoints", "no-truncation"),
    ("fix1 a dash outside the separator class truncates loudly",
     "truncated-pointer"),
    ("fix1 a dangling separator with no number after it is flagged",
     "truncated-pointer"),
    ("fix1 a comma-space list is flagged as truncated", "truncated-pointer"),
    ("fix2 a space pin past the last line is indexed", "nonconforming-pin"),
    ("fix2 a space pin still needs the same evidence to pass",
     "nonconforming-pin"),
    ("fix5 a hump-only OK is labelled weak-camel", "weak-camel"),
    ("fix5 NEGATIVE a whole-word OK is not weak-camel", "not-weak-camel"),
    ("fix4 an id written in prose does not become the row id", "no-id-cell"),
    ("fix4 a table row without an id cell reports no id", "no-id-cell"),
]

# FIX 4: the row id comes from the first cell, always. These are pinned straight
# against row_id_of so a regression names the row shape that broke.
PINNED_ROW_IDS = [
    ("| B-16 ? | cites AdvancedInvoiceCard.kt:541 for the display rule |",
     "B-16"),
    ("| **T-16** ? | a | b | c | d |", "T-16"),
    ("B-900 | the row claims `guestScopeNoteFa` somewhere |", "B-900"),
    ("B-40: the ledger step that cites LoginScreen.kt:373", "B-40"),
    ("| cites AdvancedInvoiceCard.kt:541 like B-16 | more prose |", "-"),
    ("- [ ] verify the recipe cites w6-07 and B-50 in the same sentence", "-"),
    ("| 2026-10-11 | a row whose first cell is a date, not an id |", "-"),
]

# FIX 7: table-shape fixtures are BUILT here, never read from docs/, because the
# controller edits docs/ISSUES.md while this gate runs and a real-docs assertion
# would go red on someone else's commit and teach the reader to distrust a rule
# that works. Each case is (name, doc text, expected deltas sorted).
TABLE_FIXTURES = [
    ("healthy five-column table",
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- | :-- |\n"
     "| B-1 x | a | b | c | d |\n"
     "| B-2 x | a | b | c | d |\n",
     []),
    ("one row carries an extra column",
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- | :-- |\n"
     "| B-1 x | a | b | c | d |\n"
     "| B-2 x | a | b | words.all | words.sum | d |\n",
     [1]),
    ("one row is missing a column",
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- | :-- |\n"
     "| B-1 x | a | b | c | d |\n"
     "| B-3 x | a | b | d |\n",
     [-1]),
    ("each table is judged against its own header",
     "| # | what | who | state |\n"
     "|---|---|---|---|\n"
     "| T-1 x | a | b | c |\n"
     "### next section\n"
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- | :-- |\n"
     "| C-1 x | a | b | c | d |\n"
     "| C-2 x | a | b | c | d |\n",
     []),
    ("an escaped pipe inside prose is not a cell break",
     "| # | what | where | status |\n"
     "|---|---|---|---|\n"
     "| B-4 x | the filter is `a \\| b` in prose | c | d |\n",
     []),
    ("a separator row that disagrees with its header",
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- |\n"
     "| B-5 x | a | b | c | d |\n",
     [-1]),
    ("a row detached from its header by a blank line is still judged",
     "| # | what | where | why | status |\n"
     "| :-- | :-- | :-- | :-- | :-- |\n"
     "| B-6 x | a | b | c | d |\n"
     "\n"
     "| B-7 x | a | b | c | d | extra |\n",
     [1]),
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
    # number the row wrote, in the order written. FIX 1 adds the non-ASCII dash
    # forms, so an en dash span and a minus sign span are parsed like a hyphen.
    parsed = [endpoints_of("991"), endpoints_of("113-121"),
              endpoints_of("367,378"), endpoints_of("100-105,140"),
              endpoints_of("373" + chr(0x2013) + "383"),
              endpoints_of("100" + chr(0x2212) + "105" + chr(0x2014) + "110")]
    results.append(("endpoints parsed from span, list and mixed",
                    parsed == [[991], [113, 121], [367, 378], [100, 105, 140],
                               [373, 383], [100, 105, 110]],
                    "%s" % parsed))

    # FIX 1/2/4/5: pointer and pass weaknesses asserted on the finding itself.
    for name, want_flag in PINNED_POINTER_FLAGS:
        finding = by_name.get(name)
        if finding is None:
            results.append(("flag " + want_flag + " on " + name, False,
                            "case %r did not run" % name))
            continue
        got = finding["flags"]
        if want_flag == "no-truncation":
            hit = not any(fl.startswith("truncated-pointer") for fl in got)
        elif want_flag == "not-weak-camel":
            hit = "weak-camel" not in got
        else:
            hit = any(fl == want_flag or fl.startswith(want_flag)
                      for fl in got)
        results.append(("flag " + want_flag + " on " + name, hit,
                        "flags=%s" % (",".join(got) or "-")))

    # FIX 4: the row id is the first cell's, never the row's prose.
    for row_text, want_id in PINNED_ROW_IDS:
        got = row_id_of(row_text)
        results.append(("row id of %s" % to_ascii(row_text[:34]),
                        got == want_id, "got=%s want=%s" % (got, want_id)))
    prose_case = by_name.get("fix4 an id written in prose does not become the "
                             "row id")
    results.append(("a prose id does not carry an adjudication any more",
                    prose_case is not None and prose_case["id"] == "-",
                    "id=%s" % (prose_case and prose_case["id"])))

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

    # A class (c) waiver asserts something about the citing cell, so the cell has to be able to
    # contradict it. Both cases cite the same blank line, which cannot pass on its own.
    if blank:
        c_row = "B-909 | cites `%s:%d`" % ("LoginScreen.kt", blank)
        labelled = "B-909 | " + CLASS_C_MARKERS[0] + " cites `%s:%d`" % ("LoginScreen.kt", blank)
        entries_c, _, _ = load_known_text(
            "SELFTEST.md %s:%d B-909 class (c): the cell says so beside it\n"
            % ("LoginScreen.kt", blank))
        bare_finding = make_finding("SELFTEST.md", 1, c_row, CITATION_RE.search(c_row), repo)
        labelled_finding = make_finding("SELFTEST.md", 1, labelled,
                                        CITATION_RE.search(labelled), repo)
        apply_known([bare_finding], entries_c)
        apply_known([labelled_finding], entries_c)
        results.append(("class (c) refused when the cell carries no label",
                        bare_finding["class"] != "KNOWN" and bare_finding.get("c_refused"),
                        "class=%s refused=%s" % (bare_finding["class"],
                                                 bool(bare_finding.get("c_refused")))))
        results.append(("class (c) applies when the cell says it",
                        labelled_finding["class"] == "KNOWN",
                        "class=%s" % labelled_finding["class"]))
    else:
        results.append(("class (c) premise cases", False, "no blank line found"))

    # Exit-code logic: an adjudication silences only the citation it names.
    known_err = None
    known_path = None
    try:
        import tempfile
        handle, known_path = tempfile.mkstemp(suffix=".txt", prefix="known-")
        with os.fdopen(handle, "wb") as out:
            out.write(b"# comment line is ignored\n")
            out.write(b"SELFTEST.md LoginScreen.kt:383 B-900 re-pinned by controller\n")
        entries, known_unusable, known_err = load_known(known_path)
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
        unused, silenced = apply_known(findings, entries)
        classes = [f["class"] for f in findings]
        unadjudicated = [f for f in findings if f["class"] != "OK"
                         and not f["known"]]
        results.append(("known silences exactly one citation",
                        classes == ["KNOWN", "NO_COMMON_IDENTIFIER"]
                        and len(unadjudicated) == 1,
                        "classes=%s" % ",".join(classes)))
        # FIX 3: the doc path is part of the key, so the same pointer plus the
        # same id written in ANOTHER document is not pre-waived by this entry.
        other = make_finding("docs/OTHER.md", 1, rows[0][0], rows[0][1], repo)
        apply_known([other], entries)
        results.append(("adjudication does not cross documents",
                        other["class"] == "NO_COMMON_IDENTIFIER"
                        and not other["known"],
                        "class=%s known=%s" % (other["class"],
                                               other["known"])))
        # FIX 3: an entry that excuses several rows has to say which ones. This is
        # the measured B-16 shape: one key, two register rows on one citation.
        fan = [make_finding("SELFTEST.md", n, rows[0][0], rows[0][1], repo)
               for n in (97, 216)]
        _fan_unused, fan_silenced = apply_known(fan, entries)
        excused = {row for key in fan_silenced for row in fan_silenced[key]}
        results.append(("adjudication prints every row it silenced",
                        excused == {"SELFTEST.md:97", "SELFTEST.md:216"},
                        "silenced=%s" % ",".join(sorted(excused))))
        # FIX 3: a line that names no document is refused and reported, not
        # honoured as the all-document key revision 2 treated it as.
        legacy_entries, legacy_unusable, _err = load_known_text(
            "LoginScreen.kt:383 B-900 old format, no document named\n")
        legacy = make_finding("SELFTEST.md", 1, rows[0][0], rows[0][1], repo)
        apply_known([legacy], legacy_entries)
        results.append(("a legacy adjudication line is refused, not honoured",
                        legacy["class"] == "NO_COMMON_IDENTIFIER"
                        and not legacy["known"] and len(legacy_unusable) == 1,
                        "class=%s unusable=%d" % (legacy["class"],
                                                  len(legacy_unusable))))
        # FIX 4: a row with no id cell can never be excused silently.
        noid_entries, noid_unusable, _err = load_known_text(
            "SELFTEST.md LoginScreen.kt:383 - no id cell here\n")
        noid_row = "| cites `LoginScreen.kt:383` only | prose naming B-900 |"
        noid = make_finding("SELFTEST.md", 1, noid_row,
                            CITATION_RE.search(noid_row), repo)
        apply_known([noid], noid_entries)
        results.append(("no adjudication can match a row with no id cell",
                        noid["id"] == "-" and not noid["known"]
                        and len(noid_unusable) == 1 and not noid_entries,
                        "id=%s known=%s unusable=%d entries=%d"
                        % (noid["id"], noid["known"], len(noid_unusable),
                           len(noid_entries))))
        results.append(("a doc-qualified adjudication parses to one entry",
                        len(entries) == 1 and not known_unusable,
                        "entries=%d unusable=%d" % (len(entries),
                                                    len(known_unusable))))
        # FIX 8: a ledger row's step NUMBER names it. Built from codepoints because
        # this file is pure ASCII by contract.
        fifty = chr(0x06F5) + chr(0x06F0)                       # 50 in Persian digits
        fifty_one = chr(0x06F5) + chr(0x06F1)                  # 51
        closed36 = chr(0x2705) + " " + chr(0x06F3) + chr(0x06F6)  # check mark + 36
        for cell, want in ((fifty, "step-50"), (closed36, "step-36"),
                           ("45", "step-45"), ("B-16 x", "B-16"),
                           ("1,000,000", "-"), ("", "-")):
            probe = "| %s | cites `LoginScreen.kt:383` and historyRowMatches |" % cell
            got = row_id_of(probe)
            results.append(("first cell %-12r yields id %s" % (cell, want),
                            got == want, "got=%s" % got))
        step_entries, step_unusable, _step_err = load_known_text(
            "SELFTEST.md LoginScreen.kt:383 step-50 step ids are adjudicable\n")
        step_row_hit = ("| %s | cites `LoginScreen.kt:383` and historyRowMatches |" % fifty)
        step_row_miss = ("| %s | cites `LoginScreen.kt:383` and historyRowMatches |" % fifty_one)
        f_hit = make_finding("SELFTEST.md", 1, step_row_hit,
                             CITATION_RE.search(step_row_hit), repo)
        f_miss = make_finding("SELFTEST.md", 2, step_row_miss,
                              CITATION_RE.search(step_row_miss), repo)
        apply_known([f_hit, f_miss], step_entries)
        results.append(("a step key excuses only the row whose number it names",
                        f_hit["known"] and not f_miss["known"] and not step_unusable,
                        "hit=%s miss=%s unusable=%d" % (f_hit["known"], f_miss["known"],
                                                        len(step_unusable))))
        # FIX 9: a step note written as a bullet names itself with the step word plus its number.
        seven = chr(0x06F0) + chr(0x06F7)                    # 07 in Persian digits
        nine = chr(0x06F0) + chr(0x06F9)                     # 09
        bullet7 = ("- **%s %s** (2026-10-07) -- the register claim `LoginScreen.kt:383` was stale"
                   % (QADAM_WORD, seven))
        bullet9 = ("- **%s %s** (2026-10-07) -- `LoginScreen.kt:383` again" % (QADAM_WORD, nine))
        plain = "- an ordinary bullet cites `LoginScreen.kt:383` and nothing else"
        results.append(("a bullet step note yields its step id",
                        row_id_of(bullet7) == "step-7", "got=%s" % row_id_of(bullet7)))
        results.append(("a bullet that opens with prose still reports no id",
                        row_id_of(plain) == "-", "got=%s" % row_id_of(plain)))
        b_entries, b_unusable, _b_err = load_known_text(
            "SELFTEST.md LoginScreen.kt:383 step-7 bullet step notes are adjudicable\n")
        b_hit = make_finding("SELFTEST.md", 1, bullet7, CITATION_RE.search(bullet7), repo)
        b_miss = make_finding("SELFTEST.md", 2, bullet9, CITATION_RE.search(bullet9), repo)
        b_plain = make_finding("SELFTEST.md", 3, plain, CITATION_RE.search(plain), repo)
        apply_known([b_hit, b_miss, b_plain], b_entries)
        results.append(("a step-7 key excuses that bullet only, not its neighbours",
                        b_hit["known"] and not b_miss["known"] and not b_plain["known"]
                        and not b_unusable,
                        "hit=%s miss=%s plain=%s unusable=%d" % (b_hit["known"], b_miss["known"],
                                                                 b_plain["known"], len(b_unusable))))
        os.remove(known_path)
    except Exception as exc:                       # noqa: BLE001 - selftest
        if known_path and os.path.exists(known_path):
            os.remove(known_path)
        results.append(("adjudication harness", False, "harness error: %s" % exc))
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
    known_entries, unusable_known, known_err = load_known(args.known)
    if known_err:
        emit(sys.stderr, "error: %s" % known_err)
        return 2
    try:
        findings, shapes = audit_docs(repo, doc_files)
    except (IOError, OSError) as exc:
        emit(sys.stderr, "error: unreadable input: %s" % exc)
        return 2

    unused_known, silenced = apply_known(findings, known_entries)

    refused = [f for f in findings if f.get("c_refused")]
    if refused:
        emit(sys.stdout, "%d class (c) adjudication(s) REFUSED: the citing row never calls the "
                         "number the state before a change, so the waiver's own premise is false"
             % len(refused))
        for f in refused[:8]:
            emit(sys.stdout, "  %s:%s %s  %s" % (f["doc"], f["row"], f["id"], f["citation"]))
        if len(refused) > 8:
            emit(sys.stdout, "  ... %d more" % (len(refused) - 8))

    agreement = None
    if args.report:
        try:
            write_report(args.report, findings)
            agreement = report_line_count(args.report)
        except (IOError, OSError) as exc:
            emit(sys.stderr, "error: %s" % exc)
            return 2
    if not args.quiet:
        print_console(findings, shapes, repo, doc_files, unused_known, silenced,
                      unusable_known, sys.stdout)
    if agreement is not None:
        emit(sys.stdout, "report agreement: indexed %d citation occurrence(s), "
                        "%s has %d data line(s) -> %s"
             % (len(findings), args.report, agreement,
                "AGREE" if agreement == len(findings) else "DISAGREE"))
        emit(sys.stdout, "report format: %d fields per line, split on one TAB "
                         "(stated in the header's first field); no field holds a "
                         "double quote, TAB, CR or newline"
             % len(FINDING_HEADER.split("\t")))

    unadjudicated = [f for f in findings
                     if f["class"] in NONOK_CLASSES]
    # F7: a mis-shaped row is a finding and it is NOT adjudicable -- the fix is
    # to repair the row, so every one of them counts toward the verdict.
    shape_open = [s for s in shapes if s["class"] == "TABLE_SHAPE"]
    counts = dict((cls, 0) for cls in CLASS_ORDER)
    for finding in findings:
        counts[finding["class"]] += 1
    counts["TABLE_SHAPE"] = len(shape_open)
    if args.quiet:
        emit(sys.stdout, "doc_citation_audit counts: " + "  ".join(
            "%s=%d" % (cls, counts[cls]) for cls in CLASS_ORDER))
        emit(sys.stdout, "indexed: %d citation occurrence(s)" % len(findings))
        emit(sys.stdout, "nonconforming pin=%d  truncated pointer=%d  "
                         "no id cell=%d  weak-camel OK=%d"
             % (sum(1 for f in findings if "nonconforming-pin" in f["flags"]),
                sum(1 for f in findings
                    if any(fl.startswith("truncated-pointer")
                           for fl in f["flags"])),
                sum(1 for f in findings if "no-id-cell" in f["flags"]),
                sum(1 for f in findings if "weak-camel" in f["flags"])))
    if unadjudicated or shape_open:
        emit(sys.stdout, "FAIL %d unadjudicated citation(s) + %d mis-shaped "
                         "table row(s) (MISSING_FILE=%d BAD_LINE=%d "
                         "OUT_OF_RANGE=%d EMPTY_LINE=%d NO_COMMON_IDENTIFIER=%d "
                         "TABLE_SHAPE=%d)"
             % (len(unadjudicated), len(shape_open), counts["MISSING_FILE"],
                counts["BAD_LINE"], counts["OUT_OF_RANGE"], counts["EMPTY_LINE"],
                counts["NO_COMMON_IDENTIFIER"], counts["TABLE_SHAPE"]))
        emit(sys.stdout, "verdict: adjudicate them in --known or re-pin the rows. "
                         "Lowering the rule is not a fix. A mis-shaped row is "
                         "repaired in the doc, never waived.")
        return 1
    emit(sys.stdout, "PASS %d citations, %d adjudicated as KNOWN"
         % (len(findings), counts["KNOWN"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
