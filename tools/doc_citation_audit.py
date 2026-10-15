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
  OUT_OF_RANGE          file found, line number beyond its last line. For a
                        span the END of the window is the number that has to
                        exist; the interior is never invented
  EMPTY_LINE            a single-number pin onto a blank line, or a span whose
                        EVERY line inside the window is blank. Since gate-15 a
                        span is judged as the window it names, so a range that
                        opens on the blank line after a closing brace and holds
                        the named code two lines down is no longer reported as
                        "the cited line is blank". A pin onto a blank line is
                        still broken and still red -- see "Ranges and pins"
  NO_COMMON_IDENTIFIER  the cited line (pin) or the whole cited window (span)
                        holds identifier-looking tokens
                        ([A-Za-z_][A-Za-z0-9_]{3,}) and none of them appears in
                        the +/-200 character window of the citing row around
                        the citation - the code exists but does not hold what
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

Every number written in the citation is judged, not just the first: a list
``File.kt:367,378`` is split into members, each member is classified on its own,
and the finding carries the WORST verdict plus the per-unit list (see
``endpoints`` / ``endpoint_verdicts`` columns). A single-number citation behaves
exactly as it always did: one unit, one line.

Ranges and pins (gate-15)
-------------------------
A dash span is not two claims, it is one claim about a stretch of code, so
``File.kt:15-30`` is judged as the WINDOW of lines 15..30 rather than as two
independent lines:

  * ``EMPTY_LINE`` fires only when EVERY line in the window is blank;
  * the identifier test reads every line in the window, so the evidence may sit
    on any line inside it (the snippet printed is the line that carried it);
  * a span with no evidence anywhere in it is still ``NO_COMMON_IDENTIFIER`` --
    widening the window does not widen what counts as proof;
  * ``OUT_OF_RANGE`` still means the window does not exist: the END line must be
    there.

Measured reason, 2026-10-14: pointed at the eight top-level documents the gate
raised 31 findings as ``EMPTY_LINE``, and every one was a range opening on the
blank line after a closing brace while the code its sentence named sat inside the
window (``AppDatabase.kt:15-30`` entities at :20, ``MainViewModel.kt:512-519``
the six-server probe list). Adjudicating those would have written 31 permanent
"the code does not say this" rulings about code that says it two lines down.

A single-number pin keeps the old rule untouched: ``File.kt:15`` naming a blank
line is a broken pointer, and gate-15 deliberately did not soften that. Reversed
spans (``File.kt:30-15``) are read as the same window as ``15-30``.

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
that field. The ``endpoint_verdicts`` column prints one token per judged UNIT:
``367:OK,378:EMPTY_LINE`` for a list (a unit per number, as ever) and
``15-30:NO_COMMON_IDENTIFIER`` for a span judged as a window -- the dash inside
the token is what tells a reader that the verdict covers the lines between the
two numbers and not only the two of them. Field count, delimiter and quoting
rules are unchanged. One header line, then exactly one line per citation OCCURRENCE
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

Code comments -- the --comments mode (ledger step 75, register row B-87)
-----------------------------------------------------------------------
Until step 75 this gate read markdown only, and the register's own scope paragraph
said so: seven line numbers written inside code comments had rotted, four source
files were involved, and no check could see one of them. With ``--comments`` the
identical rules are applied to the comment lines of ``app/src/**/*.kt`` and of
``app/build.gradle.kts`` -- resolve the named file, judge the numbered line, fail on
a pointer that names nothing -- where the citing document is the source file itself
and the citing row is the whole comment line. The default walk is byte-for-byte
unchanged: the register's standing green claim is a claim about ``docs/``, and the
mode is off unless a caller asks for it. The run prints ``comments: N source file(s),
M citation(s)`` -- N is the number of files the comment walk actually opened, not the
number handed to it, and a corpus member that is missing from disk is named on the
same line and costs the run its green.

A pointer written on a NON-comment line of that same corpus -- inside a string body, an
assertion message, a dictionary key -- is counted, printed as the third number on that
line, and judged by nothing, because the sweep reads comment lines only. That is the
population where a rotted pin hides best: it names a file and a number, it reads as a
citation to anyone scanning the source, and no row of any document and no comment line
carries it, so nothing resolves it. Since step 79 lane B it is a blocking complaint rather
than a footnote. It is not adjudicable by ``--known`` either, for the same reason a comment
finding is not: a source-file row has no id cell. The author's road is to name the symbol
inside the string, move the pointer onto a comment line the sweep judges, or drop it.

A code-comment citation cannot be adjudicated by ``--known``, and that is a measured
outcome, not a preference. Two independent rules refuse it: the adjudication loader
rejects a key whose first field is not a ``.md`` document path (FIX 3, "a key that
matches every document is a standing waiver for documents nobody adjudicated"), and a
comment line has no id cell, so its row id is ``-`` and the loader rejects that too
(FIX 4, "a row with no id cell excuses nothing"). A malformed key aimed at a ``.kt``
file is printed as not applied and costs the run its green. So this mode is a witness,
not a waiver ledger: what it reports is re-pinned in the source comment -- the way row
B-87 itself closed its seven rows, by writing symbols instead of numbers.

Usage
-----
  python tools/doc_citation_audit.py [--root PATH] [--report OUT.txt]
                                     [--known KNOWN.txt] [--quiet] [--selftest] [--root-docs]
                                     [--comments]

Exit codes: 0 every non-OK citation and every table row is adjudicated and no
adjudication entry is idle, 1 at least one is not or a --known line excuses nothing
(row B-84: an entry that matches no finding is a live wildcard), 2 bad arguments or
unreadable input.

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


# The pointer the root-docs harness writes into its own temp corpus. It has to
# stay unresolvable: the guard judges WHICH DOCUMENTS were opened, never what a
# real line contains.
RD_DEAD = "GoneInSelftest.kt:7"

# The eight promise documents that live at the top of the repository. They describe the app in
# present tense, they carry hundreds of `File.kt:NNN` pointers, and until step 74 the walk above
# never opened one of them: the gate judged docs/ only. No count is pinned here on purpose -- a
# number in a code comment is checked by nothing (that is how row B-82's F-17 happened), so the
# live measurement is printed by `--root-docs` itself and recorded beside the step in
# docs/STEPS.md and docs/reports/raw/step-74-01-*.txt.
ROOT_DOCS = (
    "PRD.md",
    "SPEC.md",
    "TASKS.md",
    "TEST_PLAN.md",
    "README.md",
    "PROJECT.md",
    "DESIGN_SYSTEM.md",
    "TEST_INFRA.md",
)


def find_root_doc_files(root):
    # The root promise documents that exist, in ROOT_DOCS order. A name that is gone
    # from disk comes back in the second list and is printed by the caller: a silent skip
    # is exactly how a corpus looks clean.
    found = []
    missing = []
    for name in ROOT_DOCS:
        path = os.path.join(root, name)
        if os.path.isfile(path):
            found.append(path)
        else:
            missing.append(name)
    return found, missing


# --------------------------------------------------------- code-comment corpus --
#
# Ledger step 75, filed from register row B-87: no gate read the line numbers written
# inside code comments, so seven of them had rotted and the register's own scope
# paragraph was the only place that said so. The corpus below is exactly what B-87
# measured -- every .kt under app/src plus the module build script -- and a comment
# line is a line whose OWN text opens with //, * or /*, the three shapes a Kotlin
# comment takes. No count is pinned in this section on purpose: a number written in a
# comment is checked by nothing, which is how row B-82's F-17 happened, so the mode
# prints what it opened and the selftest builds its own corpus to judge it.

COMMENT_DIR = "app/src"
COMMENT_EXTRA = ("app/build.gradle.kts",)
COMMENT_PREFIXES = ("//", "*", "/*")


def is_comment_line(text):
    """True when the line's own stripped text opens with a comment marker."""
    stripped = text.strip()
    for prefix in COMMENT_PREFIXES:
        if stripped.startswith(prefix):
            return True
    return False


def find_comment_files(root):
    # The --comments corpus, in the same shape as find_root_doc_files: a member the
    # walk could not open comes back NAMED. A scan that quietly lost app/src/ or the
    # build script would print a clean count over a corpus it never opened, and that
    # is the measured failure step 74's part 2 closed for the promise documents.
    found = []
    missing = []
    src = os.path.join(root, *COMMENT_DIR.split("/"))
    if os.path.isdir(src):
        for dirpath, dirnames, filenames in os.walk(src):
            dirnames[:] = sorted(d for d in dirnames if d not in PRUNE_DIRS)
            for name in sorted(filenames):
                if name.endswith(".kt"):
                    found.append(os.path.join(dirpath, name))
    else:
        missing.append(COMMENT_DIR + "/")
    for rel in COMMENT_EXTRA:
        path = os.path.join(root, *rel.split("/"))
        if os.path.isfile(path):
            found.append(path)
        else:
            missing.append(rel)
    return sorted(found, key=lambda p: rel_posix(root, p)), missing


def audit_comments(repo, source_files):
    """Every citation written inside a comment line of every source file.

    The same resolution and judging machinery a document row goes through: the citing
    document is the source file itself and the citing row is the whole comment line, so
    the +/-200-character claim window, the identifier boundary test, the span-as-window
    rule and every pointer flag mean here exactly what they mean in the register. Table
    shape is NOT judged -- a source file holds no markdown table, and a row finding with
    no document to attach it to would inflate the mis-shaped count.

    Returns (findings, opened, not_judged). ``opened`` is the repo-relative path of
    every file this function read: the count printed to the caller is the number of
    files actually opened here, never the size of the list handed in. ``not_judged``
    counts the citations that sit on a NON-comment line of the same files -- they are
    reported so that the judged number is never mistaken for the whole population.
    Raises IOError on bad input.
    """
    findings = []
    opened = []
    not_judged = 0
    for path in source_files:
        rel = rel_posix(repo.root, path)
        lines, err = read_lines(path)
        if err:
            raise IOError("%s (%s)" % (err, rel))
        opened.append(rel)
        for row_no, row_text in enumerate(lines, 1):
            hits = list(CITATION_RE.finditer(row_text))
            if not hits:
                continue
            if not is_comment_line(row_text):
                # counted, not judged: code is not a claim written in a comment
                not_judged += len(hits)
                continue
            for match in hits:
                findings.append(
                    make_finding(rel, row_no, row_text, match, repo))
    return findings, opened, not_judged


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

    Every number the row writes, in the order written: a "-" span contributes
    both of its ends, a "," list contributes every member. FIX 1: the non-ASCII
    dash characters are folded onto "-" first, so a range written with an en dash
    judges both of its ends instead of quietly losing the second one. This is the
    LISTING column (``endpoints``); it is not the unit the verdict is taken on --
    see ``units_of``, which is what the classifier actually reads.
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


def units_of(line_field):
    """``113-121`` / ``367,378`` / ``991`` -> [(start, end), ...] windows to judge.

    A comma list is split and every member is a unit of its own; a dash span is
    ONE unit spanning its two ends, because the row makes one claim about a
    stretch of code and gate-15 measured 31 findings raised as "the cited line is
    blank" on ranges whose first line was the blank after a closing brace. A unit
    with start == end is a pin and is judged exactly as a line has always been
    judged. A chunk that is not exactly two dash parts (a bare number, or the
    malformed ``100-105-110``) falls back to one pin per number, so nothing is
    invented between numbers the row did not bracket. Ends are ordered, so a
    reversed span judges the same window as the forward one.
    """
    flat = line_field
    for char in RANGE_DASHES:
        flat = flat.replace(char, "-")
    units = []
    for chunk in flat.split(","):
        parts = [int(part) for part in chunk.split("-") if part]
        if len(parts) == 2:
            units.append((min(parts), max(parts)))
        else:
            units.extend((number, number) for number in parts)
    return units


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


def classify_unit(repo, rel, start, end, window):
    """One judged unit of one citation -> a dict.

    A PIN (``start == end``) is measured on its own line and behaves exactly as
    every revision of this gate before gate-15 measured it: a blank line is
    EMPTY_LINE, a line holding nothing the row names is NO_COMMON_IDENTIFIER.

    A SPAN is measured as the window the row names, lines ``start..end``:
    EMPTY_LINE only when EVERY line inside it is blank, and the identifier test
    reads every line inside it, reporting the line that carried the evidence.
    Widening the window never widens the evidence rule -- a span holding nothing
    the row names is still NO_COMMON_IDENTIFIER, and a past-the-end span is still
    OUT_OF_RANGE on its END line, because the interior is never invented.
    """
    unit = {"start": start, "end": end, "line": start, "class": "", "shared": [],
            "text": "", "ids": set()}
    if rel is None:
        unit["class"] = "MISSING_FILE"
        return unit
    if start < 1:
        # Checked before indexing: lines[0 - 1] is the LAST line of the file, so
        # without this a ":0" could read OK against a line nobody cited.
        unit["class"] = "BAD_LINE"
        return unit
    lines = repo.lines(rel)
    if end > len(lines):
        # OUT_OF_RANGE keeps its old meaning. For a span the number that has to
        # exist is the END of the window, and that is the number reported.
        unit["class"] = "OUT_OF_RANGE"
        unit["line"] = end
        return unit
    texts = [(start + offset, text)
             for offset, text in enumerate(lines[start - 1:end])]
    ids = set()
    for _, text in texts:
        ids.update(IDENT_RE.findall(text))
    if all(not text.strip() for _, text in texts):
        # Every line in the window is blank. For a pin this is the old EMPTY_LINE
        # rule with its meaning untouched.
        return {"start": start, "end": end, "line": start, "class": "EMPTY_LINE",
                "shared": [], "text": texts[0][1], "ids": ids}
    matches = shared_identifiers(ids, window)
    line_no, text = next((no, ln) for no, ln in texts if ln.strip())
    if matches:
        matched = {ident for ident, _, _ in matches}
        for no, ln in texts:
            if matched & set(IDENT_RE.findall(ln)):
                line_no, text = no, ln
                break
    return {"start": start, "end": end, "line": line_no,
            "class": "OK" if matches else "NO_COMMON_IDENTIFIER",
            "shared": matches, "text": text, "ids": ids}


def make_finding(doc_rel, row_no, row_text, match, repo):
    """One citation in one row -> one finding dict.

    Every unit the citation writes is classified -- one per number in a comma
    list, one per span for a range, which is judged as its whole window (see
    "Ranges and pins"); the finding carries the worst verdict and the verdict of
    each unit judged. ``flags`` records the
    ways the POINTER itself was written badly (F1 truncation, F2 whitespace
    after the colon) and the ways the PASS is weak (F5 weak-camel, F4 no id
    cell), so an adjudicator sees them on the row instead of in an aggregate.
    """
    token = match.group(0)
    path_part = match.group("path")
    line_part = match.group("lines")
    endpoints = endpoints_of(line_part)
    units = units_of(line_part)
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
    for u_start, u_end in units:
        judged.append(classify_unit(repo, rel, u_start, u_end, window))
    worst = min(judged, key=lambda j: CLASS_ORDER.index(j["class"]))
    cls = worst["class"]
    shared = worst["shared"]
    text = worst["text"]
    ids = worst["ids"]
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
    # Counted against the audited documents on 2026-10-15: "had pinned" appears in no sentence
    # anywhere in them (0 carriers), while the shape this register does write is "was pinned" (1:
    # "the chip-height half was pinned to the action row"). A premise phrase nobody uses can never be
    # satisfied, so it is not a premise check -- it is decoration on the list both gates read.
    "was pinned", "then-current", "at that revision",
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
    """One token per judged UNIT: ``367:OK,378:EMPTY_LINE`` / ``15-30:OK``.

    A span judged as a window prints its whole span, not two line verdicts, so a
    reader of the report can see that the verdict covered the lines between the
    numbers. Pins print as the single number they are, exactly as before gate-15.
    """
    return ",".join(
        "%d:%s" % (j["start"], j["class"]) if j["start"] == j["end"]
        else "%d-%d:%s" % (j["start"], j["end"], j["class"])
        for j in judged)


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
                  unusable_known, stream, comment_files=0):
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
    emit(stream, "doc_citation_audit  root=%s  doc_files=%d%s  citations=%d"
         % (rel_posix(repo.root, repo.root) or ".", len(doc_files),
            ("" if not comment_files else "  comment_files=%d" % comment_files),
            len(findings)))
    emit(stream, "counts: " + "  ".join("%s=%d" % (cls, counts[cls])
                                        for cls in CLASS_ORDER))
    emit(stream, "indexed: %d citation occurrence(s), one report line each -- "
                 "there is no de-duplication behind these counts"
         % len(findings))
    window_units = [j for f in findings for j in f["judged"]
                    if j["end"] > j["start"]]
    emit(stream, "endpoints: %d occurrence(s) name more than one line number; "
                 "total numbers judged = %d"
         % (multi, sum(len(f["endpoints"]) for f in findings)))
    # gate-15: a range is judged as its window, so say how many were and how much
    # code that read. A rule whose effect is not counted cannot be re-measured.
    emit(stream, "ranges: %d window unit(s) judged on every line between their "
                 "two numbers (gate-15), reading %d line(s) in total; pins are "
                 "judged on one line as ever"
         % (len(window_units), sum(j["end"] - j["start"] + 1
                                   for j in window_units)))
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


class FixtureError(Exception):
    """A selftest fixture could not be located. Never guessed around.

    gate-15, item 5: the cases below used to write line NUMBERS into real source
    files. That measures the tree's shape on the day you run it, not the rule. Two
    cases named ``ManualInputScreen.kt:168``; one KDoc line above it was deleted,
    168 became the statement underneath, the camel rule found ``intValue`` in that
    statement, and the case built to prove "remember" is NOT satisfied by
    "remembers" spent its time proving nothing -- while still printing a verdict
    either way. A fixture that is missing, or that matches twice, stops the
    selftest with its own name in the message.
    """


# A fixture line ending in "*" is matched as a PREFIX, which is how a line holding
# a Persian literal is anchored without putting non-ASCII bytes in this file.
PREFIX_MARK = "*"

# The files the cases are about. Named once, so a rename in the tree makes every
# fixture on it fail loudly instead of quietly judging another file.
F_LOGIN = "app/src/main/java/com/rialkhan/app/ui/screens/LoginScreen.kt"
F_SCAN = "app/src/main/java/com/rialkhan/app/ui/screens/ScanScreen.kt"
F_CAMERA = "app/src/main/java/com/rialkhan/app/ui/camera/ReceiptCameraPreview.kt"
F_MANUAL = "app/src/main/java/com/rialkhan/app/ui/screens/ManualInputScreen.kt"
F_VIEWMODEL = "app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt"

# The range specimens are BUILT here, not read out of the tree, for the reason this
# file already gives for its table fixtures: the controller edits source while this
# gate runs, and a fixture that leans on somebody else's blank lines goes red on
# their commit and teaches the reader to distrust the rule. The numbers are still
# found by the same content resolver, so the classifier under test reads real lines
# from a real file on disk -- only the shape of that file is guaranteed.
SPECIMEN_NAME = "RangeSpecimen.kt"
SPECIMEN_LINES = [
    "package com.rialkhan.gate15",
    "// gate-15 range specimen, written by the selftest itself.",
    "val rangeSpecimenNamed = mutableIntStateOf(0)",
    "",
    "",
    "",
    "val rangeSpecimenCode = guestScopeNoteFa",
]

# key -> (file, block of stripped line texts). The resolved line is the block's
# FIRST line. A block has more than one line when one line alone would match twice:
# an indentation twin elsewhere in the same file is exactly how an anchor with no
# neighbour has been measured hitting the wrong line before. Every block here was
# counted on the tree first, and every one of them hit once.
FIXTURE_SPECS = {
    "cancel": (F_LOGIN, ["GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle"]),
    "failed": (F_LOGIN, ["is GoogleIdentityOutcome.Failed -> NoticeTone.Blocked"]),
    "guest_def": (F_LOGIN, ["internal fun guestScopeNoteFa(route: RecogniserRoute): String ="]),
    "guest_body": (F_LOGIN, ["GUEST_SCOPE_LEAD_FA + recogniserRouteFa(route) + GUEST_DRIVE_NEEDS_SESSION_FA"]),
    "guest_lead": (F_LOGIN, ["private const val GUEST_SCOPE_LEAD_FA =%s" % PREFIX_MARK]),
    "pkg": (F_LOGIN, ["package com.rialkhan.app%s" % PREFIX_MARK]),
    "font22": (F_SCAN, ["fontSize = fs(22),"]),
    "cam_rot": (F_CAMERA, ["* receipt lying on its side.%s" % PREFIX_MARK]),
    "cam_bind": (F_CAMERA, ["* The camera is bound only while%s" % PREFIX_MARK]),
    "granted_param": (F_CAMERA, ["granted: Boolean,"]),
    "cluster_remember": (F_MANUAL, ["val clusterShift = remember%s" % PREFIX_MARK]),
    "vm_money": (F_VIEWMODEL, ["* printed an amount the user reads in Latin digits%s" % PREFIX_MARK]),
    "spec_named": (SPECIMEN_NAME, ["val rangeSpecimenNamed =%s" % PREFIX_MARK]),
    "spec_code": (SPECIMEN_NAME, ["val rangeSpecimenCode =%s" % PREFIX_MARK]),
}

MAIN_FIXTURE_KEYS = ("cancel", "failed", "guest_def", "guest_body", "guest_lead",
                     "pkg", "font22", "cam_rot", "cam_bind", "granted_param",
                     "cluster_remember", "vm_money")
SPECIMEN_FIXTURE_KEYS = ("spec_named", "spec_code")


def _line_matches(text, needle):
    if needle.endswith(PREFIX_MARK):
        return text.startswith(needle[:-1])
    return text == needle


def find_block(lines, block):
    """1-based numbers where BLOCK begins, matched on stripped line text."""
    stripped = [line.strip() for line in lines]
    span = len(block)
    return [index + 1 for index in range(len(stripped) - span + 1)
            if all(_line_matches(stripped[index + j], block[j])
                   for j in range(span))]


def fixture_number(repo, key):
    """Fixture KEY -> 1-based line number, located by content and asserted unique."""
    rel, block = FIXTURE_SPECS[key]
    lines = repo.lines(rel)
    hits = find_block(lines, block)
    if not hits:
        raise FixtureError("fixture '%s' not found in %s: no line is %r. Cases built on "
                           "it would judge whichever line the file happens to hold, "
                           "which is the failure this harness exists to stop."
                           % (key, rel, block[0]))
    if len(hits) > 1:
        raise FixtureError("fixture '%s' is ambiguous in %s: %d lines match %r (at %s). "
                           "Add a neighbour line to the block; do not pick one."
                           % (key, rel, len(hits), block[0],
                              ",".join(str(h) for h in hits[:6])))
    return hits[0]


def blank_run_above(repo, rel, anchor):
    """(first, last) of the blank lines immediately above line ``anchor``.

    A run of blanks has no content to search for, so it is anchored on the line
    beneath it -- the same neighbour trick the blocks use -- and the property it
    leans on is asserted: a run that turned out not to be blank raises, because a
    "blank window" fixture that quietly stopped being blank tests nothing at all.
    """
    lines = repo.lines(rel)
    last = anchor - 1
    if last < 1 or lines[last - 1].strip():
        raise FixtureError("the line above %s:%d is not blank, so there is no blank "
                           "window to cite there" % (rel, anchor))
    first = last
    while first - 1 >= 1 and not lines[first - 2].strip():
        first -= 1
    return first, last


def build_specimen_repo():
    """A temp dir holding one generated Kotlin file. -> (Repo, dir) or (None, None)."""
    import tempfile
    try:
        directory = tempfile.mkdtemp(prefix="dca-specimen-")
        with open(os.path.join(directory, SPECIMEN_NAME), "wb") as out:
            out.write(("\n".join(SPECIMEN_LINES) + "\n").encode("ascii"))
        return Repo(directory), directory
    except (IOError, OSError):
        return None, None


def build_fixtures(repo, specimen_repo):
    """Every number a selftest case cites, found by content. -> (numbers, errors).

    ``errors`` is a list of (key, message) for fixtures that could not be located:
    each one is printed as its own failed result and the cases that need it fail
    with it. A missing fixture that reported nothing would be the same trap.
    """
    numbers = {
        "login": F_LOGIN, "loginb": F_LOGIN.rsplit("/", 1)[-1],
        "scan": F_SCAN, "scanb": F_SCAN.rsplit("/", 1)[-1],
        "camera": F_CAMERA, "camerab": F_CAMERA.rsplit("/", 1)[-1],
        "manual": F_MANUAL, "manualb": F_MANUAL.rsplit("/", 1)[-1],
        "viewmodel": F_VIEWMODEL, "specimen": SPECIMEN_NAME,
    }
    errors = []

    def resolve(which, source):
        for key in which:
            try:
                numbers[key] = fixture_number(source, key)
            except (FixtureError, KeyError) as exc:
                errors.append((key, str(exc)))

    resolve(MAIN_FIXTURE_KEYS, repo)
    if specimen_repo is not None:
        resolve(SPECIMEN_FIXTURE_KEYS, specimen_repo)

    # Derived numbers. Each still asserts the property it leans on.
    try:
        numbers["past_end"] = len(repo.lines(F_LOGIN)) + 1
    except (IOError, OSError) as exc:
        errors.append(("past_end", "cannot count the lines of %s: %s" % (F_LOGIN, exc)))
    try:
        numbers["blank"] = next(no for no, text in enumerate(repo.lines(F_LOGIN), 1)
                                if not text.strip())
    except (IOError, OSError, StopIteration):
        errors.append(("blank", "no blank line at all in %s, so no pin can be "
                                "pointed at one" % F_LOGIN))
    try:
        numbers["guest_blank"] = blank_run_above(repo, F_LOGIN,
                                                 numbers["guest_lead"])[0]
    except (KeyError, FixtureError) as exc:
        errors.append(("guest_blank", "derived fixture: %s" % exc))
    try:
        first, last = blank_run_above(specimen_repo, SPECIMEN_NAME,
                                      numbers["spec_code"])
        if last - first + 1 < 2:
            raise FixtureError("the specimen's blank window is one line wide, so a "
                               "range inside it cannot be cited")
        numbers["spec_blank_first"], numbers["spec_blank_last"] = first, last
    except (KeyError, TypeError, FixtureError) as exc:
        errors.append(("spec_blank_window", "derived fixture: %s" % exc))
    return numbers, errors


class Case(object):
    """One selftest case. Its citation carries FIXTURE KEYS where the numbers go.

    ``{cancel}`` in a citation template is filled with the line that
    ``FIXTURE_SPECS`` resolves for "cancel" when the selftest runs, so no case can
    name a line that has moved out from under it.
    """

    def __init__(self, name, citation_tmpl, row_text, expect, specimen=False):
        self.name = name
        self.citation_tmpl = citation_tmpl
        # The synthetic citing row: the citation embedded in ASCII prose that
        # makes the claim named by the contract.
        self.row_text = row_text
        self.expect = expect      # class name, or "!EMPTY_LINE" for "not X"
        # True for the cases about the generated specimen file, which is a repo of
        # its own: it is not under the tree the gate audits, and a case that fell
        # back to the real repo would read MISSING_FILE and look like a rule failure.
        self.specimen = specimen

    def materialize(self, numbers):
        """-> ResolvedCase, or raise FixtureError naming the fixture that is gone."""
        try:
            citation = self.citation_tmpl.format(**numbers)
        except KeyError as exc:
            raise FixtureError("cites fixture %s, which was not located"
                               % exc.args[0])
        return ResolvedCase(self.name, self.expect, citation,
                            self.row_text.replace("@@", citation), self.specimen)


class ResolvedCase(object):
    """A case whose fixture numbers have been located on disk."""

    def __init__(self, name, expect, citation, row, specimen=False):
        self.name = name
        self.citation = citation
        self.row = row
        self.expect = expect
        self.specimen = specimen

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
    # Every number in every citation below is a FIXTURE KEY resolved by content when
    # the selftest runs (see FIXTURE_SPECS). A case that wrote the number itself is a
    # case that judges whatever line the file holds at that address today, and gate-15
    # measured two of those quietly judging a different statement after one comment
    # line was deleted above them.
    Case("login branch-line long path = deleted function claim",
         "{login}:{cancel}",
         "B-900 | the row claims `guestScopeNoteFa(Boolean)` sits at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("login branch-line short path = same verdict via basename",
         "{loginb}:{cancel}",
         "B-900 | the row claims `guestScopeNoteFa(Boolean)` sits at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("login guest-fun line names the function that is really there",
         "{loginb}:{guest_def}",
         "B-901 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    Case("scan fontSize line is not active = true",
         "{scan}:{font22}",
         "B-902 | the row claims `active = true` is set at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("camera rotation-KDoc line is not the bind trigger",
         "{camera}:{cam_rot}",
         "B-903 | the `bind` trigger gated on `active` and `granted` lives at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("camera bind-KDoc line on active and granted is the real spot",
         "{camera}:{cam_bind}",
         "B-903 | the `bind` trigger gated on `active` and `granted` lives at `@@` |",
         "OK"),
    Case("camera granted-param line is not enableTorch",
         "{camerab}:{granted_param}",
         "B-904 | the row claims `enableTorch` is a parameter at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("NEGATIVE camera granted-param naming granted is not flagged",
         "{camerab}:{granted_param}",
         "B-905 | camera binds only while `granted` holds, see `@@` |",
         "OK"),
    Case("login past-the-last-line is out of range",
         "{loginb}:{past_end}",
         "B-906 | anything at `@@` |",
         "OUT_OF_RANGE"),
    Case("login package line is real text, not blank",
         "{loginb}:{pkg}",
         "B-908 | the `package` line at `@@` |",
         "!EMPTY_LINE"),
    # Number-pinned on purpose, and it cannot be otherwise: there is no file here to
    # search, so "a path that exists nowhere" is only ever its own spelling.
    Case("a path that exists nowhere",
         "NoSuchFile.kt:12",
         "B-907 | cites `@@` |",
         "MISSING_FILE"),
    # Pins the +/-200 window: the same citation with the same name written
    # further away must flip to NO_COMMON_IDENTIFIER, and nearer must stay OK.
    Case("a name written past 200 chars from the pointer does not count",
         "{loginb}:{guest_def}",
         "B-910 | " + "x" * 400 + " guestScopeNoteFa " + "y" * 300
         + " cites `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("the same name written inside 200 chars does count",
         "{loginb}:{guest_def}",
         "B-911 | " + "x" * 400 + " guestScopeNoteFa " + "y" * 50
         + " cites `@@` |",
         "OK"),
    # FIX 1 -- identifier boundaries, and every path in the row masked.
    # Each of these three was measured reading OK in revision 1.
    Case("fix1 remember is not satisfied by the word remembers",
         "{manual}:{cluster_remember}",
         "B-920 | the screen remembers the value, see `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix1 a sibling path no longer lends its own file name",
         "{viewmodel}:{vm_money}",
         "B-921 | the money sweep lists `PersianNumberUtil.kt:367,378` and then "
         "points at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    Case("fix1 NEGATIVE a whole-word name in prose still counts",
         "{manual}:{cluster_remember}",
         "B-922 | the row names `clusterShift` itself, see `@@` |",
         "OK"),
    Case("fix1 a camelCase component counts, so rotation is found by "
         "rotationDegrees",
         "{camera}:{cam_rot}",
         "B-923 | the row claims the `rotationDegrees` value is taken at `@@` |",
         "OK"),
    # FIX 2 judged every number the row wrote; gate-15 added the part it missed: a
    # dash span is one claim about a STRETCH of code, so it is judged as its window.
    # Worst verdict still wins across the units of a mixed citation.
    Case("fix2 a list judges the past-the-end member",
         "{loginb}:{guest_def},{past_end}",
         "B-925 | `guestScopeNoteFa` is defined at `@@` |",
         "OUT_OF_RANGE"),
    Case("gate15 a span ending on a blank line with code inside reads OK",
         "{loginb}:{guest_def}-{guest_blank}",
         "B-926 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    Case("gate15 a span whose ends are both named is OK",
         "{loginb}:{guest_def}-{guest_body}",
         "B-927 | `guestScopeNoteFa` returns `GUEST_SCOPE_LEAD_FA` at `@@` |",
         "OK"),
    Case("gate15 a span holding nothing the row names is still reported",
         "{loginb}:{guest_def}-{guest_lead}",
         "B-924 | the row claims `NoticeTone` is returned at `@@` |",
         "NO_COMMON_IDENTIFIER"),
    # FIX 3 -- line numbers below 1, and a visible basename rebind.
    Case("fix3 line zero is a finding, not the last line of the file",
         "{loginb}:0",
         "B-928 | anything at `@@` |",
         "BAD_LINE"),
    Case("fix3 a span starting at zero is a finding",
         "{loginb}:0-{guest_def}",
         "B-929 | `guestScopeNoteFa` at `@@` |",
         "BAD_LINE"),
    Case("fix3 a directory that is wrong is resolved AND reported",
         "app/src/main/java/com/wrong/dir/LoginScreen.kt:{guest_def}",
         "B-930 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    # A real quoted string on a real line: its snippet carries double quotes and
    # non-ASCII, which is exactly what the report must not export raw.
    Case("a quoted Persian string still prints as a safe snippet",
         "{login}:{guest_lead}",
         "B-931 | the row cites `@@` only |",
         "NO_COMMON_IDENTIFIER"),
    # FIX 1: a range joined by a non-ASCII dash. Before the fix the pointer was
    # indexed as its FIRST number, so this case did not even exist for the
    # harness -- CITATION_RE could not recover the citation from its own row.
    Case("fix1 an en dash range is judged as a window",
         "{loginb}:{guest_def}" + chr(0x2013) + "{cancel}",
         "B-940 | `guestScopeNoteFa` is defined across `@@` |",
         "OK"),
    Case("fix1 a dash outside the separator class truncates loudly",
         "{loginb}:{guest_def}",
         "B-941 | `guestScopeNoteFa` is defined at @@" + chr(0x2015)
         + "374 and further |",
         "OK"),
    Case("fix1 a dangling separator with no number after it is flagged",
         "{loginb}:{guest_def}",
         "B-942 | `guestScopeNoteFa` is defined at @@- and onward |",
         "OK"),
    Case("fix1 a comma-space list is flagged as truncated",
         "{loginb}:{guest_def}",
         "B-943 | `guestScopeNoteFa` is defined at @@, 374 |",
         "OK"),
    # FIX 2: a pointer with whitespace after the colon used to be invisible.
    Case("fix2 a space pin past the last line is indexed",
         "{loginb}: {past_end}",
         "B-944 | anything at `@@` |",
         "OUT_OF_RANGE"),
    Case("fix2 a space pin still needs the same evidence to pass",
         "{loginb}: {guest_def}",
         "B-945 | `guestScopeNoteFa` is defined at `@@` |",
         "OK"),
    # FIX 5: an OK that rests on a hump alone must say so on its own row.
    Case("fix5 a hump-only OK is labelled weak-camel",
         "{camerab}:{granted_param}",
         "B-946 | the row names `BooleanState` at `@@` |",
         "OK"),
    Case("fix5 NEGATIVE a whole-word OK is not weak-camel",
         "{camerab}:{granted_param}",
         "B-947 | the row names `granted` at `@@` |",
         "OK"),
    # FIX 4: an id found in prose is not the row's id.
    Case("fix4 an id written in prose does not become the row id",
         "{loginb}:{guest_def}",
         "- [ ] the recipe says w6-07 supersedes B-50, see `@@` for "
         "`guestScopeNoteFa`",
         "OK"),
    Case("fix4 a table row without an id cell reports no id",
         "{loginb}:{guest_def}",
         "| cites the file as `@@` | prose naming B-16 in a later cell |",
         "NO_COMMON_IDENTIFIER"),
    # gate-15, item 3: BOTH directions of the range rule, so neither half can rot
    # quietly. The dirty direction is the one that must survive the widening: a
    # window with no code in it at all is still a broken pointer. These four run
    # against RangeSpecimen.kt, a file the selftest writes itself (see SPECIMEN_LINES)
    # because a blank run borrowed from production code goes red on whoever edits it
    # next, and a fixture that has to be excused is a fixture that stopped testing.
    Case("gate15 a window of nothing but blank lines is still EMPTY_LINE",
         "{specimen}:{spec_blank_first}-{spec_blank_last}",
         "B-950 | the row names `rangeSpecimenCode` at `@@` |",
         "EMPTY_LINE", specimen=True),
    Case("gate15 a pin onto a blank line inside that window is EMPTY_LINE",
         "{specimen}:{spec_blank_first}",
         "B-951 | the row names `rangeSpecimenCode` at `@@` |",
         "EMPTY_LINE", specimen=True),
    Case("gate15 a window opening on a blank line with code inside is OK",
         "{specimen}:{spec_blank_first}-{spec_code}",
         "B-952 | the row names `rangeSpecimenCode` at `@@` |",
         "OK", specimen=True),
    Case("gate15 a window holding nothing the row names is still reported",
         "{specimen}:{spec_blank_first}-{spec_code}",
         "B-953 | the row claims `torchOn` is set at `@@` |",
         "NO_COMMON_IDENTIFIER", specimen=True),
    # The same two directions on production code, so the rule is not measured only
    # against a file this harness wrote: LoginScreen.kt's blank line above the
    # GUEST_SCOPE_LEAD_FA constant, located by the constant's own text.
    Case("gate15 a real range opening on a blank line reads OK",
         "{loginb}:{guest_blank}-{guest_lead}",
         "B-954 | the row names `GUEST_SCOPE_LEAD_FA` at `@@` |",
         "OK"),
]

# FIX 1/2/4/5: the ways a POINTER or a PASS are weak have to be readable on the
# finding row, so they are asserted as flags, not as classes. Each pair is
# (case name, flag or flag prefix); every one of these was absent in revision 2.
PINNED_POINTER_FLAGS = [
    ("fix1 an en dash range is judged as a window", "no-truncation"),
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
# against row_id_of so a regression names the row shape that broke. They are NOT
# tree fixtures: the line numbers inside them are prose in a row that is never
# judged against a file, which is why they stay written out.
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
    ("login guest-fun line names the function that is really there",
     "guestScopeNoteFa=exact"),
    ("fix1 NEGATIVE a whole-word name in prose still counts",
     "clusterShift=exact"),
    ("fix1 a camelCase component counts, so rotation is found by rotationDegrees",
     "rotation=camel(rotationDegrees)"),
]

# The rebind case must carry the resolved target and say which fallback moved it.
PINNED_RESOLVE = ("fix3 a directory that is wrong is resolved AND reported",
                  F_LOGIN,
                  "rebind")

# Zero must never print the last line of the file as its snippet.
PINNED_ZERO = "fix3 line zero is a finding, not the last line of the file"

# (fixture key, expected stripped text of that line). The fixture's own block already
# had to match exactly once for the number to exist at all, so what this adds is the
# measurement the resolver cannot make on its own: the line INDEX is right. A CR left
# on the end, or a split that ate a line, still goes red here -- and unlike the table
# this replaced, it can no longer go red because somebody edited above the anchor.
PINNED_SNIPPETS = [
    ("cancel", "GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle"),
    ("guest_def", "internal fun guestScopeNoteFa(route: RecogniserRoute): String ="),
    ("guest_body", "GUEST_SCOPE_LEAD_FA + recogniserRouteFa(route) + "
                   "GUEST_DRIVE_NEEDS_SESSION_FA"),
    ("font22", "fontSize = fs(22),"),
    ("granted_param", "granted: Boolean,"),
    ("cluster_remember", "val clusterShift = remember { mutableIntStateOf(0) }"),
    ("failed", "is GoogleIdentityOutcome.Failed -> NoticeTone.Blocked"),
]

# The line the CRLF guard reads, written out with its indentation because the guard is
# about the stored bytes and not a stripped view of them.
PINNED_CRLF_KEY = "cancel"
PINNED_CRLF_FILE = F_LOGIN
PINNED_CRLF_TEXT = "    GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle"

# gate-15: this used to pin LoginScreen.kt's line COUNT at 386, which is a fact about
# the tree on the day it was measured -- exactly the trap. Pinned instead as the
# distance from a content anchor to the end of the file: still what a bad read_lines()
# split would break, and it does not move when a line is added or removed above it.
PINNED_EOF_DISTANCE = ("failed", F_LOGIN, 1)   # key, file, lines from anchor to EOF


# STEP 75, item 2: the corpus the --comments guards build themselves. Two reasons this
# is written into a temp root and never read from today's tree, both already measured in
# this file: the controller edits source while this gate runs, and a guard judged against
# whatever app/src happens to hold today measures the shape of the tree, not the rule.
CM_DOC = ("# Probe document\n"
          "This document cites no line number at all.\n")

# (repo-relative path, lines). Every citation here sits in a comment line except the one
# written inside a val, which is the probe that the walk reads comments only. Gamma.kt
# carries no comment citation at all on purpose: it is opened, so it belongs in the
# printed corpus count, and it must not be mistaken for a file that produced a finding.
CM_CORPUS = (
    ("app/src/main/Alpha.kt",
     ["package com.rialkhan.cmprobe",
      "// the marker betaMarkerNamed is defined at Gamma.kt:4",
      "val alphaUnused = 0",
      "val alphaCodeNotComment = \"Gamma.kt:6\""]),
    ("app/src/main/Beta.kt",
     ["package com.rialkhan.cmprobe",
      "// the blank-line claim points at Gamma.kt:6",
      "// the gone-file claim points at NowhereAtAll.kt:3",
      "// the claim torchOnSwitch lives at Gamma.kt:5",
      "val betaNamed = 0"]),
    ("app/src/androidTest/Gamma.kt",
     ["package com.rialkhan.cmprobe",
      "// a comment that cites nothing at all",
      "",
      "val betaMarkerNamed = 42",
      "val gammaSecond = 7",
      "",
      "val gammaThird = 8"]),
    ("app/build.gradle.kts",
     ["// the gradle-side claim names betaMarkerNamed at Gamma.kt:4",
      "plugins { }"]),
    ("app/src/main/Zeta.kt",
     ["package com.rialkhan.cmprobe",
      "/**",
      " * the KDoc-continuation claim points at NowhereAtAll.kt:5",
      " */",
      "val zetaNamed = 1"]),
    ("app/src/main/Eta.kt",
     ["package com.rialkhan.cmprobe",
      "/* the block-comment claim points at Gamma.kt:3 */",
      "val etaNamed = 2"]),
)

# Deliberately OUTSIDE the corpus: a .kt outside app/src and a .java inside it, each
# carrying a comment citation. A walk that reaches past its own scope shows up in the
# printed numbers instead of quietly judging more than the flag says it judges.
CM_OUTSIDE = (
    ("other/Delta.kt", ["// the outside-tree claim points at NowhereAtAll.kt:9"]),
    ("app/src/main/Epsilon.java", ["// the java claim points at NowhereAtAll.kt:11"]),
)

# Expectations are LITERALS, never derived from the tuples above -- RD_GUARDS[5] had to be
# retired for grading its own homework. Six files opened, seven comment citations: one OK
# from Alpha.kt, one OK from the build script, Beta.kt's three rotten pins, one MISSING_FILE
# on the KDoc-continuation shape and one EMPTY_LINE on the block-comment shape. Those last
# two are the guard: a walker that only knows `//` loses them and the counts go red.
CM_EXPECT_FILES = 6
CM_EXPECT_CITATIONS = 7

# One citation in the corpus sits inside a val, outside every comment: Alpha.kt's line
# "val alphaCodeNotComment = \"Gamma.kt:6\"". The guard below pins that the walker says 1,
# and step 79 lane B charges that 1 as a blocking complaint.
CM_EXPECT_NOT_JUDGED = 1

# STEP 79 lane B: Alpha.kt again with that same string-body pointer taken out of it. It
# is kept as a whole-file replacement rather than a line edit so the two trees the non-
# comment guards build differ by exactly this one line, and a run that goes red on one
# of them can be charged to the pointer and to nothing else in the corpus.
CM_NJ_ALPHA_CLEAN = ["package com.rialkhan.cmprobe",
                     "// the marker betaMarkerNamed is defined at Gamma.kt:4",
                     "val alphaUnused = 0",
                     "val alphaCodeNotComment = 0"]

# The three files of CM_CORPUS whose comment pins are rotten by design, so dropping them
# leaves a corpus with nothing wrong but the pointer inside Alpha.kt's val.
CM_NJ_SKIP = ("app/src/main/Beta.kt", "app/src/main/Zeta.kt", "app/src/main/Eta.kt")

# The clean partial corpus: the same tree with Beta.kt's three bad pins and the build
# script both taken away, so the only thing that can make that run red is the corpus
# member that is missing from disk.
CM_CLEAN_SKIP = ("app/src/main/Beta.kt", "app/build.gradle.kts", "app/src/main/Zeta.kt", "app/src/main/Eta.kt")


def run_selftest(root):
    """Assertion loop over the contract's measured cases. Returns exit code.

    Every case now runs against lines FOUND BY CONTENT (see FIXTURE_SPECS), never
    against a number somebody remembered. A fixture that cannot be located, or that
    matches twice, is printed as a failure of its own and every case built on it
    fails with it. That is gate-15's second half, and the half that keeps this
    harness from drifting into measuring the tree instead of measuring the rule.
    """
    repo = _selftest_repo(root)
    if repo is None:
        emit(sys.stderr, "selftest: no docs/ under root %s" % root)
        return 2
    results = []
    by_name = {}
    specimen_repo, specimen_dir = build_specimen_repo()
    if specimen_repo is None:
        results.append(("generated range specimen file", False,
                        "could not write %s, so the cases that need it cannot run "
                        "and no range direction is being measured" % SPECIMEN_NAME))
    numbers, fixture_errors = build_fixtures(repo, specimen_repo)
    for key, message in fixture_errors:
        results.append(("fixture %s" % key, False, message))
    cases = []
    cases_by_name = {}
    for case in SELFTEST_CASES:
        try:
            resolved = case.materialize(numbers)
        except FixtureError as exc:
            results.append((case.name, False, "FIXTURE MISSING: %s" % exc))
            by_name[case.name] = None
            continue
        cases.append(resolved)
        cases_by_name[resolved.name] = resolved
    for case in cases:
        if case.specimen and specimen_repo is None:
            results.append((case.name, False, "no specimen repo to cite"))
            by_name[case.name] = None
            continue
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
            finding = make_finding("SELFTEST.md", 1, case.row, match,
                                   specimen_repo if case.specimen else repo)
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

    # gate-15: the UNIT split, pinned straight, because it decides what "the cited
    # window" means and no class check below can notice it being wrong. A comma list
    # stays one unit per number, a dash span becomes ONE window unit, a chunk that is
    # not a clean two-number span falls back to pins rather than inventing a window,
    # and a reversed span reads as the same window as the forward one.
    units = [units_of("991"), units_of("113-121"), units_of("367,378"),
             units_of("100-105,140"), units_of("373" + chr(0x2013) + "383"),
             units_of("100" + chr(0x2212) + "105" + chr(0x2014) + "110"),
             units_of("383-373")]
    results.append(("window units split from span, list, mixed and reversed",
                    units == [[(991, 991)], [(113, 121)],
                              [(367, 367), (378, 378)],
                              [(100, 105), (140, 140)], [(373, 383)],
                              [(100, 100), (105, 105), (110, 110)],
                              [(373, 383)]],
                    "%s" % units))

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
    # because the snippet text at the fixture's line must match what the contract
    # measured on disk. The number comes from build_fixtures, so a comment added
    # above an anchor moves its guard with it instead of breaking it - and a
    # fixture that was not located is reported as a failed guard, never skipped.
    for key, expected in PINNED_SNIPPETS:
        rel = FIXTURE_SPECS[key][0]
        lineno = numbers.get(key)
        if lineno is None:
            results.append(("pinned text '%s' (%s)" % (key, rel), False,
                            "fixture not located, so this guard cannot run"))
            continue
        try:
            actual = repo.lines(rel)[lineno - 1].strip()
        except (IOError, IndexError, KeyError) as exc:
            results.append(("pinned text '%s' (%s:%d)" % (key, rel, lineno), False,
                            "unreadable: %s" % exc))
            continue
        results.append(("pinned text '%s' (%s:%d)" % (key, rel, lineno),
                        actual == expected,
                        "got '%s' want '%s'" % (actual[:70], expected[:70])))

    # CRLF guard, asserted on the stored line and not on a stripped view of it:
    # if the trailing carriage return were left in, this goes red. It also
    # checks the file really is CRLF on disk, otherwise the guard proves nothing.
    crel = PINNED_CRLF_FILE
    clno = numbers.get(PINNED_CRLF_KEY)
    # Exact stored text, indentation included.
    cexpected = PINNED_CRLF_TEXT
    # B-82 - each guard in this section reports on its own line. Before, the CRLF-on-disk
    # result was appended INSIDE the try that then indexed the stored line by the fixture
    # number, so an unlocatable fixture raised first and that guard left the run with no
    # line of its own. A vanished guard reads greener than a red one, which is the failure
    # mode this harness exists to refuse; the witness is making the needle unlocatable and
    # counting the results the selftest prints.
    try:
        with open(os.path.join(repo.root, *crel.split("/")), "rb") as handle:
            raw = handle.read()
    except (IOError, OSError) as exc:
        raw = None
        emit(sys.stderr, 'selftest: guard file %s unreadable: %s' % (crel, exc))
    results.append(("guard file is really CRLF on disk", bool(raw) and b"\r\n" in raw,
                    "found %d CRLF line(s)" % (raw or b"").count(b"\r\n")))

    if clno is None:
        results.append(("trailing CR stripped before indexing", False,
                        "fixture '%s' not located, so this guard cannot run"
                        % PINNED_CRLF_KEY))
    else:
        try:
            stored = repo.lines(crel)[clno - 1]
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
    TWIN_GUARDS = (
        "LF twin of the CRLF file gives the same line count",
        "LF twin indexes the SAME line number for the same text",
        "one lone-LF line does not shift the numbering",
        "BOM is dropped, not glued onto line 1",
        "lone-CR file cannot produce an OK (numbering is loud)",
    )
    reached = set()

    def twin_append(triple):
        # B-82: append one twin guard AND remember that it ran. The five guards below share a
        # single try, so the first exception used to collapse them into one generic red and a
        # run could lose four guards while still printing a tally that looks clean. Anything
        # the run did not reach is reported as a failure of its own, just below.
        reached.add(triple[0])
        results.append(triple)

    twin_dir = None
    try:
        twin_dir = tempfile.mkdtemp(prefix="dca-twins-")
        try:
            with open(os.path.join(repo.root, *crel.split("/")), "rb") as handle:
                crraw = handle.read()
            lf_path = os.path.join(twin_dir, "twin-lf.kt")
            with open(lf_path, "wb") as out:
                out.write(crraw.replace(b"\r\n", b"\n"))
            lf_lines, lf_err = read_lines(lf_path)
            crlf_lines = repo.lines(crel)
            twin_append(("LF twin of the CRLF file gives the same line count",
                            lf_err is None and len(lf_lines) == len(crlf_lines),
                            "lf=%d crlf=%d %s" % (len(lf_lines or []),
                                                  len(crlf_lines), lf_err or "")))
            same_text = (lf_err is None and clno <= len(lf_lines)
                         and lf_lines[clno - 1] == crlf_lines[clno - 1])
            twin_append(("LF twin indexes the SAME line number for the same text",
                            same_text,
                            "line %d lf='%s'" % (clno, to_ascii(
                                (lf_lines or [""])[clno - 1])[:50])))
            mixed = crraw.replace(b"\r\n", b"\n", 1)      # one lone-LF in a CRLF file
            mx_path = os.path.join(twin_dir, "twin-mixed.kt")
            with open(mx_path, "wb") as out:
                out.write(mixed)
            mx_lines, mx_err = read_lines(mx_path)
            twin_append(("one lone-LF line does not shift the numbering",
                            mx_err is None and len(mx_lines) == len(crlf_lines)
                            and mx_lines[clno - 1] == crlf_lines[clno - 1],
                            "got %d lines want %d" % (len(mx_lines or []),
                                                      len(crlf_lines))))
            bom_path = os.path.join(twin_dir, "twin-bom.kt")
            with open(bom_path, "wb") as out:
                out.write(b"\xef\xbb\xbf" + crraw.replace(b"\r\n", b"\n"))
            bom_lines, bom_err = read_lines(bom_path)
            twin_append(("BOM is dropped, not glued onto line 1",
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
            twin_append(("lone-CR file cannot produce an OK (numbering is loud)",
                            cr_err is None and len(cr_only or []) == 1,
                            "%s -> %s" % (len(cr_only or []), verdict)))
        except (IOError, OSError, IndexError, TypeError) as exc:
            results.append(("newline twin harness", False, "error: %s" % exc))
    except OSError as exc:
        # B-82: mkdtemp used to sit OUTSIDE this try, so a temp-directory failure
        # ended the whole selftest with a traceback - the very death this file was
        # repaired to finish.
        results.append(("newline twin harness", False,
                        "no temp directory: %s" % exc))
    finally:
        if twin_dir:
            try:
                    for name in os.listdir(twin_dir):
                        os.remove(os.path.join(twin_dir, name))
                    os.rmdir(twin_dir)
            except OSError as exc:
                emit(sys.stderr, 'selftest: could not clean the twin directory: %s' % exc)


    for gname in TWIN_GUARDS:
        if gname not in reached:
            results.append((gname, False,
                            "the twin harness did not reach this guard"))
    # The two views of one measurement: --report holds exactly one line per
    # citation occurrence, and no field carries a raw double quote.
    rep_dir = None
    try:
        rep_dir = tempfile.mkdtemp(prefix="dca-report-")
        rep_cases = ["login guest-fun line names the function that is really there",
                     "a path that exists nowhere",
                     "fix2 a list judges the past-the-end member",
                     "a quoted Persian string still prints as a safe snippet"]
        missing = [nm for nm in rep_cases if by_name.get(nm) is None]
        if missing:
            results.append(("report agreement harness", False,
                            "no finding to write for: %s -- a renamed or failing case "
                            "would otherwise shrink this harness in silence"
                            % ", ".join(missing)))
        else:
            rep_findings = [by_name[nm] for nm in rep_cases]
            quoted = by_name[rep_cases[-1]]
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
    except OSError as exc:
        # B-82: same reason as the twin harness - a missing temp directory is a
        # red line, never a traceback that ends the run before the counts print.
        results.append(("report agreement harness", False,
                        "no temp directory: %s" % exc))
    finally:
        if rep_dir:
            try:
                    for name in os.listdir(rep_dir):
                        os.remove(os.path.join(rep_dir, name))
                    os.rmdir(rep_dir)
            except OSError as exc:
                emit(sys.stderr, 'selftest: could not clean the report directory: %s' % exc)

    # gate-15's other half: the end-of-file guard is a DISTANCE from a content
    # anchor, not a remembered line count, so adding a line above the anchor moves
    # the guard with it. It still goes red on a bad read_lines() split, which is
    # the only thing the old pinned count ever proved.
    dkey, drel, dwant = PINNED_EOF_DISTANCE
    dno = numbers.get(dkey)
    try:
        got = (len(repo.lines(drel)) - dno) if dno is not None else -1
    except (IOError, KeyError) as exc:
        got = -1
        emit(sys.stderr, "selftest: %s unreadable: %s" % (drel, exc))
    results.append(("lines from fixture '%s' to EOF in %s" % (dkey, drel),
                    got == dwant,
                    "got %d want %d (this is a DISTANCE to end-of-file, so adding "
                    "a line at the end of the pinned file is a real change that "
                    "must update the number here; it is no claim about any doc" % (got, dwant)))

    # A blank line must classify EMPTY_LINE. Found dynamically so that the case
    # survives edits to the file.
    try:
        lines = repo.lines(drel)
        blank = next(n for n, text in enumerate(lines, 1) if not text.strip())
    except (IOError, StopIteration, KeyError):
        blank = None
    if blank:
        row = "B-909 | cites `%s:%d`" % (os.path.basename(drel), blank)
        finding = make_finding("SELFTEST.md", 1, row, CITATION_RE.search(row), repo)
        results.append(("blank line is EMPTY_LINE",
                        finding["class"] == "EMPTY_LINE",
                        "%s:%d -> %s" % (os.path.basename(drel), blank,
                                         finding["class"])))
    else:
        results.append(("blank line is EMPTY_LINE", False, "no blank line found"))

    # A class (c) waiver asserts something about the citing cell, so the cell has to be able to
    # contradict it. Both cases cite the same blank line, which cannot pass on its own.
    if blank:
        c_row = "B-909 | cites `%s:%d`" % (os.path.basename(drel), blank)
        labelled = "B-909 | " + CLASS_C_MARKERS[0] + " cites `%s:%d`" % (os.path.basename(drel), blank)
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
        # These two rows must keep being THE two: picked by name out of the
        # resolved cases, so a reordering of the list or a renamed case fails
        # loudly instead of adjudicating some other citation.
        wanted_two = ("login branch-line short path = same verdict via basename",
                      "scan fontSize line is not active = true")
        picked_two = [cases_by_name[nm] for nm in wanted_two if nm in cases_by_name]
        results.append(("known case rows are still the pinned two",
                        len(picked_two) == 2,
                        "got %s" % ", ".join(repr(c.name) for c in picked_two)))
        rows = [(c.row, c.match_in_row()) for c in picked_two]
        handle, known_path = tempfile.mkstemp(suffix=".txt", prefix="known-")
        with os.fdopen(handle, "wb") as out:
            out.write(b"# comment line is ignored\n")
            # The adjudication names the citation the picked row actually holds,
            # which since gate-15 is a content-resolved number, not a remembered 383.
            out.write(("SELFTEST.md %s B-900 re-pinned by controller\n"
                       % rows[0][1].group(0)).encode("utf-8"))
        entries, known_unusable, known_err = load_known(known_path)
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
    # STEP 74: the root-document flag has to change what is JUDGED, not only print a
    # sentence about it. A temp root holding one docs/ row and the eight promise
    # documents, every one of them citing a pointer that exists nowhere, shows both
    # states. The expectations below were copied from a measured run of that corpus,
    # so a red guard means the flag stopped doing what it was shown doing -- not that
    # somebody reworded a summary line.
    import io as _io                    # the module needs no stream outside this guard
    RD_GUARDS = (
        "root-docs: off by default and on with the flag, both states printed",
        "root-docs: the flag judges every promise document exactly once",
        "root-docs: a promise document missing from disk is named, not skipped",
        "root-docs: a missing promise document is named in the printed report",
        "root-docs: a missing promise document costs the verdict its green",
        "root-docs: the promise list itself is pinned to a literal, not to itself",
    )
    rd_reached = set()

    def rd_append(guard, ok, detail):
        rd_reached.add(guard)
        results.append((guard, ok, detail))

    rd_dir = None
    try:
        rd_dir = tempfile.mkdtemp(prefix="dca-rootdocs-")
        os.mkdir(os.path.join(rd_dir, "docs"))
        rd_row = "See `" + RD_DEAD + "` for the rule.\n"
        with open(os.path.join(rd_dir, "docs", "row.md"), "w", encoding="ascii") as out:
            out.write(rd_row)
        for name in ROOT_DOCS:
            with open(os.path.join(rd_dir, name), "w", encoding="ascii") as out:
                out.write(rd_row)

        def rd_run(extra):
            # main() writes its whole report through sys.stdout, so the two states are
            # compared on the printed text -- the only thing a caller can see.
            buf = _io.StringIO()
            old = sys.stdout
            try:
                sys.stdout = buf
                main(["--root", rd_dir] + extra)
            finally:
                sys.stdout = old
            return buf.getvalue()

        plain = rd_run([])
        widened = rd_run(["--root-docs"])
        want_files = "doc_files=%d" % (len(ROOT_DOCS) + 1)
        rd_append(RD_GUARDS[0],
                  "doc_files=1" in plain and want_files in widened
                  and not any(nm + ":1" in plain for nm in ROOT_DOCS),
                  "plain doc_files=1=%s, widened '%s'=%s, plain names a promise "
                  "document=%s" % ("doc_files=1" in plain, want_files,
                                   want_files in widened,
                                   any(nm + ":1" in plain for nm in ROOT_DOCS)))
        judged = set()
        for row in widened.split("\n"):
            if row.startswith("  ") and RD_DEAD in row:
                judged.add(row.strip().split(":")[0])
        wanted = set(ROOT_DOCS) | set(["docs/row.md"])
        rd_append(RD_GUARDS[1], judged == wanted,
                  "judged=%d wanted=%d missing=%s extra=%s"
                  % (len(judged), len(wanted),
                     ",".join(sorted(wanted - judged)) or "-",
                     ",".join(sorted(judged - wanted)) or "-"))
        # The missing-name direction, on a smaller corpus inside the same temp tree.
        part = os.path.join(rd_dir, "partial")
        os.mkdir(part)
        for name in ROOT_DOCS[:2]:
            with open(os.path.join(part, name), "w", encoding="ascii") as out:
                out.write(rd_row)
        found, absent = find_root_doc_files(part)
        full_absent = find_root_doc_files(rd_dir)[1]
        rd_append(RD_GUARDS[2],
                  len(found) == 2 and sorted(absent) == sorted(list(ROOT_DOCS)[2:])
                  and full_absent == [],
                  "found=%s absent=%s full-corpus-absent=%s"
                  % (",".join(os.path.basename(p) for p in found) or "-",
                     ",".join(absent) or "-", ",".join(full_absent) or "-"))
        # Reviewer of part 1, finding 1 (major): this guard used to read the return
        # value of find_root_doc_files, so deleting only the PRINTED complaint left all
        # 107 checks green. These two run the printed report instead, under --quiet on
        # purpose, because a complaint the caller cannot see is not a complaint.
        bare = os.path.join(rd_dir, "bare")
        os.mkdir(bare)
        for _name in ROOT_DOCS[:2]:
            with open(os.path.join(bare, _name), "w", encoding="ascii") as out:
                out.write("A document with no pointer at all.\n")

        def rd_run_root(which, extra):
            buf = _io.StringIO()
            old = sys.stdout
            try:
                sys.stdout = buf
                rc = main(["--root", which] + extra)
            finally:
                sys.stdout = old
            return rc, buf.getvalue()

        rc_bare, text_bare = rd_run_root(bare, ["--root-docs", "--quiet"])
        named = [nm for nm in list(ROOT_DOCS)[2:] if nm in text_bare]
        rd_append(RD_GUARDS[3],
                  named == list(ROOT_DOCS)[2:] and "missing:" in text_bare,
                  "named %d of %d missing in the printed report; line='%s'"
                  % (len(named), len(ROOT_DOCS) - 2,
                     (text_bare.split("\n")[0] if text_bare.strip() else "-")[:70]))
        rd_append(RD_GUARDS[4],
                  rc_bare == 1 and "promised document" in text_bare
                  and not any(l.startswith("PASS ") for l in text_bare.split("\n")),
                  "exit=%d refuses=%s last='%s'"
                  % (rc_bare, "promised document" in text_bare,
                     text_bare.strip().split("\n")[-1][:70]))
        # Reviewer of part 1, finding 2 (major): the corpus guard built its expectation
        # from ROOT_DOCS itself, so removing a name from the list graded its own
        # homework -- seven documents opened and everything stayed green. Pinned to a
        # literal list, which is the only way a list can be audited by anything else.
        rd_append(RD_GUARDS[5],
                  list(ROOT_DOCS) == ["PRD.md", "SPEC.md", "TASKS.md", "TEST_PLAN.md",
                                      "README.md", "PROJECT.md", "DESIGN_SYSTEM.md",
                                      "TEST_INFRA.md"],
                  "ROOT_DOCS=%s" % ",".join(ROOT_DOCS))

    except (IOError, OSError) as exc:
        rd_append("root-docs harness", False, "error: %s" % exc)
    finally:
        for guard in RD_GUARDS:
            if guard not in rd_reached:
                results.append((guard, False,
                                "the root-docs harness did not reach this guard"))
        if rd_dir:
            try:
                for leaf in os.listdir(rd_dir):
                    path = os.path.join(rd_dir, leaf)
                    if os.path.isdir(path):
                        for inner in os.listdir(path):
                            os.remove(os.path.join(path, inner))
                        os.rmdir(path)
                    else:
                        os.remove(path)
                os.rmdir(rd_dir)
            except OSError as exc:
                emit(sys.stderr, "selftest: could not clean the root-docs directory: %s"
                     % exc)

    # B-84: a waiver is a claim about a finding, so a waiver that matches no finding is
    # a lie waiting for a victim. Measured the day it fired: the default walk printed
    # "1 --known entries matched nothing (stale adjudication)" and still said PASS 491,
    # because the entry had gone inert -- the citation it waived had started passing on
    # its own after the vision lane moved. The corpus below is built whole in a temp
    # root so the guards measure the RULE and not today's tree: one citation that is
    # genuinely OK (the target file is written here and names the same identifier), one
    # finding that a live waiver silences, and then the entry that silences nothing.
    KV_GUARDS = (
        "a corpus with no stale waiver still reaches the green verdict",
        "a waiver that silences nothing costs the green verdict",
        "a malformed adjudication line costs the green verdict",
    )
    kv_reached = set()

    def kv_append(guard, ok, detail):
        kv_reached.add(guard)
        results.append((guard, ok, detail))

    def kv_passed(text):
        # A verdict is a LINE, not a substring: the tool's own advice sentence about a
        # stale waiver contains the word PASS, so searching the text would read green
        # out of a run that just said red.
        return any(l.startswith("PASS ") for l in text.split("\n"))

    kv_dir = None
    try:
        kv_dir = tempfile.mkdtemp(prefix="dca-knownverdict-")
        os.mkdir(os.path.join(kv_dir, "docs"))
        kv_rel = "app/src/KvProbe.kt"
        os.makedirs(os.path.join(kv_dir, "app", "src"))
        with open(os.path.join(kv_dir, kv_rel), "w", encoding="ascii") as out:
            out.write("val kvProbeMarker = 7\n")
        # Row one passes on its own; row two is a finding, waived by a live entry.
        with open(os.path.join(kv_dir, "docs", "row.md"), "w",
                  encoding="ascii") as out:
            out.write("| B-900 | cites `%s:1` and kvProbeMarker | ok |\n" % kv_rel)
            out.write("| B-901 | cites `" + RD_DEAD + "` for a rule that is not here"
                      " | open |\n")
        live = "docs/row.md " + RD_DEAD + " B-901 a waiver aimed at the finding\n"
        inert = "docs/row.md " + RD_DEAD + " B-902 a waiver aimed at nothing\n"
        malformed = RD_DEAD + " B-901 no document named\n"

        def kv_run(key_text):
            key_path = os.path.join(kv_dir, "keys.txt")
            with open(key_path, "w", encoding="ascii") as out:
                out.write(key_text)
            buf = _io.StringIO()
            old = sys.stdout
            try:
                sys.stdout = buf
                rc = main(["--root", kv_dir, "--known", key_path, "--quiet"])
            finally:
                sys.stdout = old
            return rc, buf.getvalue()

        rc_ok, text_ok = kv_run(live)
        kv_append(KV_GUARDS[0],
                  rc_ok == 0 and kv_passed(text_ok) and "adjudication entr" not in text_ok,
                  "exit=%d PASS=%s stale=%s" % (rc_ok, kv_passed(text_ok),
                                                "adjudication entr" in text_ok))
        # Same corpus, one extra entry that excuses nothing: the only thing that can
        # make this red is the stale line itself, because every citation in the tree
        # is still either OK or waived by the live entry above.
        rc_inert, text_inert = kv_run(live + inert)
        kv_append(KV_GUARDS[1],
                  rc_inert == 1 and "adjudication entr" in text_inert
                  and not kv_passed(text_inert),
                  "exit=%d stale=%s PASS=%s last='%s'"
                  % (rc_inert, "adjudication entr" in text_inert,
                     kv_passed(text_inert),
                     text_inert.strip().split("\n")[-1][:60]))
        rc_bad, text_bad = kv_run(live + malformed)
        kv_append(KV_GUARDS[2],
                  rc_bad == 1 and "adjudication entr" in text_bad
                  and not kv_passed(text_bad),
                  "exit=%d stale=%s PASS=%s" % (rc_bad,
                                                "adjudication entr" in text_bad,
                                                kv_passed(text_bad)))
    except (IOError, OSError) as exc:
        kv_append("adjudication verdict harness", False, "error: %s" % exc)
    finally:
        for guard in KV_GUARDS:
            if guard not in kv_reached:
                results.append(
                    (guard, False, "the adjudication verdict harness did not reach this guard"))
        if kv_dir:
            def kv_rm(where):
                # Two levels deep here (app/src/, docs/), so a single listdir loop
                # would leave the tree behind and the next run would see a stale file.
                for leaf in os.listdir(where):
                    path = os.path.join(where, leaf)
                    if os.path.isdir(path):
                        kv_rm(path)
                    else:
                        os.remove(path)
                os.rmdir(where)
            try:
                kv_rm(kv_dir)
            except OSError as exc:
                emit(sys.stderr, "selftest: could not clean the verdict directory: %s"
                     % exc)

    # STEP 75, item 2: the --comments flag, judged against a corpus this harness writes
    # itself and never against today's tree. Three claims the flag has to survive being
    # tested on, kept apart so a break names the claim it broke: the flag changes WHAT IS
    # JUDGED and not only what is printed about it; the corpus count the print reports is
    # the corpus the walk actually opened; and a pointer that names nothing becomes a
    # finding instead of being skipped. The last two guards cover the corpus itself: a
    # member that is not on disk has to be named, and it has to cost the green even when
    # every citation the walk did open reads OK -- the two halves step 74's reviewer
    # demanded of the promise documents, where a printed complaint nobody read left 107
    # checks green over a corpus that had quietly lost a document.
    import io as _io                    # the module needs no stream outside this guard
    # The advice half of the verdict row is part of what these guards hold. A complaint that
    # stops telling the author what to do has been weakened, not left working, so the reader
    # below refuses to recognise it and every guard built on the verdict goes red.
    _CM_ADVICE = "Writing a key is not a way"

    CM_GUARDS = (
        "comments: off by default and on with the flag, both states judged",
        "comments: the printed corpus count is the corpus actually opened",
        "comments: a pointer that names nothing lands as a finding, not a skip",
        "comments: a corpus member missing from disk is named, not skipped",
        "comments: a corpus member missing from disk costs the green verdict",
        "comments: the verdict says a comment finding cannot be waived",
        "comments: the skipped-citation count comes from the corpus it walked",
        "comments: no --known key can reach a comment citation, in three ways",
        "comments: one run prints every blocking complaint instead of the first one",
        "comments: a pointer on a non-comment line is a complaint, not a denominator",
        "comments: a corpus with no non-comment pointer still passes with the flag on",
        "comments: no --known entry can reach a non-comment citation either",
        "comments: the non-comment complaint charges the count the corpus line printed",
    )
    cm_reached = set()

    def cm_append(guard, ok, detail):
        cm_reached.add(guard)
        results.append((guard, ok, detail))

    def cm_write_tree(base, skip, swap=None):
        """Build the comment corpus under BASE, leaving out every path named in SKIP.

        SWAP is a {path: lines} map applied to what is written: step 79 lane B needs two
        trees that differ by the one line carrying a pointer and by nothing else, which a
        skip cannot express because that line shares its file with a good citation.
        """
        docs = os.path.join(base, "docs")
        os.mkdir(docs)
        with open(os.path.join(docs, "row.md"), "w", encoding="ascii") as out:
            out.write(CM_DOC)
        swap = swap or {}
        for rel, lines in list(CM_CORPUS) + list(CM_OUTSIDE):
            if rel in skip:
                continue
            target = os.path.join(base, *rel.split("/"))
            parent = os.path.dirname(target)
            if not os.path.isdir(parent):
                os.makedirs(parent)
            with open(target, "w", encoding="ascii") as out:
                out.write("\n".join(swap.get(rel, lines)) + "\n")

    def cm_rm(where):
        # Three directories deep under app/src, so a single listdir loop would leave the
        # tree behind and the next run would judge somebody else's stale file.
        for leaf in os.listdir(where):
            path = os.path.join(where, leaf)
            if os.path.isdir(path):
                cm_rm(path)
            else:
                os.remove(path)
        os.rmdir(where)

    def cm_run(base, extra):
        # main() writes its whole report through sys.stdout, so the two states of the
        # flag are compared on the printed text -- the only thing a caller can see.
        buf = _io.StringIO()
        old = sys.stdout
        try:
            sys.stdout = buf
            rc = main(["--root", base] + extra)
        finally:
            sys.stdout = old
        return rc, buf.getvalue()

    def cm_corpus_line(text):
        """The printed corpus claim, read as a LINE with its two numbers parsed.

        A substring search for the digit 4 would be satisfied by any sentence that
        happens to carry it, so the line is found by its own prefix and the counts are
        taken out of it. A line that lost either number comes back as None and every
        guard built on it goes red rather than borrowing a number from elsewhere.
        """
        for row in text.split("\n"):
            if row.startswith("comments: "):
                hit = re.match(r"^comments: ([0-9]+) source file\(s\), ([0-9]+)"
                               r" citation\(s\)", row)
                if not hit:
                    return None, None, row
                return int(hit.group(1)), int(hit.group(2)), row
        return None, None, ""

    def counts_row_of(text):
        return next((row for row in text.split("\n") if row.startswith("counts: ")), "")

    def nj_complaint_of(text):
        """The non-comment blocking complaint, read as its two printed rows.

        A substring search for "non-comment" would be satisfied by the corpus line, which
        states the same number while charging nobody for it -- that line is precisely the
        behaviour these guards replace, so the complaint is found by the sentence only it
        says ("non-comment line of the source corpus" / "non-comment citation") and by its
        own FAIL / verdict prefix. A run that lost either row comes back with a None count
        or an empty verdict list, and every guard built on it goes red.
        """
        fail = next((row for row in text.split("\n")
                     if row.startswith("FAIL ")
                     and "non-comment line of the source corpus" in row), "")
        hit = re.match(r"^FAIL ([0-9]+) citation\(s\) sit on a non-comment line", fail)
        verdict = next((row for row in text.split("\n")
                        if row.startswith("verdict:")
                        and "non-comment citation" in row
                        and _CM_ADVICE in row), "")
        return (int(hit.group(1)) if hit else None), verdict

    def blocking_total_of(text):
        """The final tally line's own number, or None when no blocking line was printed."""
        hit = re.search(r"verdict: ([0-9]+) blocking complaint\(s\)", text)
        return int(hit.group(1)) if hit else None

    def fail_row_count(text):
        return len([row for row in text.split("\n") if row.startswith("FAIL ")])

    def passed_row(text):
        return any(row.startswith("PASS ") for row in text.split("\n"))

    cm_dirs = []
    try:
        cm_dir = tempfile.mkdtemp(prefix="dca-comments-")
        cm_dirs.append(cm_dir)
        cm_write_tree(cm_dir, ())
        rc_plain, plain = cm_run(cm_dir, [])
        rc_flag, flagged = cm_run(cm_dir, ["--comments"])
        cm_append(CM_GUARDS[0],
                  "comments:" not in plain and "comments:" in flagged
                  and "doc_files=1" in plain and "doc_files=1" in flagged
                  and ("comment_files=%d" % CM_EXPECT_FILES) in flagged
                  and "no findings" in plain and "app/src/main/Beta.kt:4" in flagged
                  and rc_plain == 0 and rc_flag == 1,
                  "plain doc_files=1=%s comments=%s exit=%d 'no findings'=%s | flag "
                  "comments=%s comment_files=%d in flagged=%s exit=%d comment finding printed=%s"
                  % ("doc_files=1" in plain, "comments:" in plain, rc_plain,
                     "no findings" in plain, "comments:" in flagged, CM_EXPECT_FILES,
                     ("comment_files=%d" % CM_EXPECT_FILES) in flagged, rc_flag,
                     "app/src/main/Beta.kt:4" in flagged))
        files_n, cites_m, cm_line = cm_corpus_line(flagged)
        cm_append(CM_GUARDS[1],
                  files_n == CM_EXPECT_FILES and cites_m == CM_EXPECT_CITATIONS,
                  "printed=(%s, %s) wanted=(%d, %d) line='%s'"
                  % (files_n, cites_m, CM_EXPECT_FILES, CM_EXPECT_CITATIONS,
                     cm_line[:80]))
        nj_hit = re.search(r", ([0-9]+) citation\(s\) on a non-comment line", flagged)
        cm_append(CM_GUARDS[6],
                  nj_hit is not None and int(nj_hit.group(1)) == CM_EXPECT_NOT_JUDGED,
                  "not-judged=%s wanted=%d line='%s'"
                  % (nj_hit.group(1) if nj_hit else "absent", CM_EXPECT_NOT_JUDGED,
                     cm_line[:80]))
        kw_dir = tempfile.mkdtemp(prefix="dca-commentskw-")
        cm_dirs.append(kw_dir)
        cm_write_tree(kw_dir, ())
        with open(os.path.join(kw_dir, "known.txt"), "w", encoding="ascii") as kw_out:
            kw_out.write("app/src/main/Beta.kt Gamma.kt:6 B-900 a .kt first field\n"
                         "docs/row.md Gamma.kt:6 B-901 aimed at a comment pin\n"
                         "docs/row.md Gamma.kt:4 - a row with no id cell\n")
        rc_kw, kw_text = cm_run(kw_dir, ["--comments", "--known",
                                         os.path.join(kw_dir, "known.txt")])
        kw_pass = any(row.startswith("PASS ") for row in kw_text.split("\n"))
        cm_append(CM_GUARDS[7],
                  rc_kw == 1 and "must be the doc path" in kw_text
                  and "excuses nothing" in kw_text
                  and "matched nothing" in kw_text
                  and "app/src/main/Beta.kt:4" in kw_text and not kw_pass,
                  "exit=%d kt_field_refused=%s dash_refused=%s stale_noted=%s "
                  "finding_survives=%s PASS=%s"
                  % (rc_kw, "must be the doc path" in kw_text,
                     "excuses nothing" in kw_text, "matched nothing" in kw_text,
                     "app/src/main/Beta.kt:4" in kw_text, kw_pass))
        both_dir = tempfile.mkdtemp(prefix="dca-commentsboth-")
        cm_dirs.append(both_dir)
        cm_write_tree(both_dir, ("app/build.gradle.kts",))
        rc_both, both_text = cm_run(both_dir, ["--comments", "--root-docs"])
        both_fails = [row for row in both_text.split("\n") if row.startswith("FAIL ")]
        cm_append(CM_GUARDS[8],
                  rc_both == 1 and len(both_fails) >= 3
                  and any("promised --comments corpus member" in row for row in both_fails)
                  and any("named by ROOT_DOCS are not on disk" in row
                          for row in both_fails)
                  and "list is complete" in both_text,
                  "exit=%d fails=%d comment_named=%s docs_named=%s completeness=%s"
                  % (rc_both, len(both_fails),
                     any("promised --comments corpus member" in row
                         for row in both_fails),
                     any("named by ROOT_DOCS are not on disk" in row
                         for row in both_fails),
                     "list is complete" in both_text))
        want_bad = [("app/src/main/Beta.kt:2", "EMPTY_LINE"),
                    ("app/src/main/Beta.kt:3", "MISSING_FILE"),
                    ("app/src/main/Beta.kt:4", "NO_COMMON_IDENTIFIER"),
                    ("app/src/main/Zeta.kt:3", "MISSING_FILE"),
                    ("app/src/main/Eta.kt:2", "EMPTY_LINE")]
        misses = []
        for where, cls in want_bad:
            if not any(row.startswith("  " + where + " ") and (" " + cls + " ") in row
                       for row in flagged.split("\n")):
                misses.append("%s as %s" % (where, cls))
        cm_append(CM_GUARDS[2],
                  not misses and "OK=2" in counts_row_of(flagged)
                  and "FAIL 5 unadjudicated citation(s)" in flagged
                  and rc_flag == 1,
                  "missing=%s counts='%s' verdict='%s'"
                  % (";".join(misses) or "-", counts_row_of(flagged)[:110],
                     next((row for row in flagged.split("\n")
                           if row.startswith("FAIL")), "-")[:60]))
        part_dir = tempfile.mkdtemp(prefix="dca-comments2-")
        cm_dirs.append(part_dir)
        cm_write_tree(part_dir, ("app/build.gradle.kts",))
        rc_abs, text_abs = cm_run(part_dir, ["--comments", "--quiet"])
        abs_line = cm_corpus_line(text_abs)[2]
        cm_append(CM_GUARDS[3],
                  "missing: app/build.gradle.kts" in abs_line and rc_abs == 1
                  and "promised --comments corpus" in text_abs,
                  "exit=%d named=%s promised=%s line='%s'"
                  % (rc_abs, "missing: app/build.gradle.kts" in abs_line,
                     "promised --comments corpus" in text_abs, abs_line[:80]))
        clean_dir = tempfile.mkdtemp(prefix="dca-comments3-")
        cm_dirs.append(clean_dir)
        cm_write_tree(clean_dir, CM_CLEAN_SKIP)
        rc_cost, text_cost = cm_run(clean_dir, ["--comments", "--quiet"])
        cost_files, cost_cites, cost_line = cm_corpus_line(text_cost)
        # Two files opened, one citation, every one of them OK: nothing about the
        # citations can make this run red, so the only thing that does is the corpus
        # member that is not on disk.
        cm_append(CM_GUARDS[4],
                  rc_cost == 1 and not any(row.startswith("PASS ")
                                           for row in text_cost.split("\n"))
                  and cost_files == 2 and cost_cites == 1
                  and "promised --comments corpus" in text_cost,
                  "exit=%d PASS=%s printed=(%s, %s) line='%s'"
                  % (rc_cost, any(row.startswith("PASS ") for row in
                                  text_cost.split("\n")), cost_files, cost_cites,
                     cost_line[:80]))
        cm_append(CM_GUARDS[5],
                  any(row.startswith("verdict:") and "code comment" in row
                      and "no --known entry" in row
                      for row in flagged.split("\n")),
                  "comment-route verdict printed=%s verdicts=%s"
                  % (any(row.startswith("verdict:") and "code comment" in row
                         for row in flagged.split("\n")),
                     " | ".join(row for row in flagged.split("\n")
                                if row.startswith("verdict:"))[:150]))
        # STEP 79 lane B: the same tree written twice, one line apart. NJ_DIR keeps
        # Alpha.kt's pointer inside the string body; NJC_DIR swaps that one line for the
        # same declaration with no pointer in it. Both skip the three files whose COMMENT
        # pins are rotten by design and both keep the build script on disk, so the corpus
        # is neither narrower nor different in the two runs -- the only thing that can
        # make the first red and the second green is the complaint this step added, and
        # the blocking tally has to move with it. Measured before the rule existed: the
        # first run came back exit 0 with the number printed and nobody charged for it.
        nj_dir = tempfile.mkdtemp(prefix="dca-commentsnj-")
        cm_dirs.append(nj_dir)
        cm_write_tree(nj_dir, CM_NJ_SKIP)
        rc_nj, nj_text = cm_run(nj_dir, ["--comments", "--quiet"])
        nj_count, nj_verdict = nj_complaint_of(nj_text)
        nj_pair = cm_corpus_line(nj_text)[:2]
        cm_append(CM_GUARDS[9],
                  rc_nj == 1 and not passed_row(nj_text)
                  and nj_count == CM_EXPECT_NOT_JUDGED
                  and "--known" in nj_verdict and "id cell" in nj_verdict
                  and blocking_total_of(nj_text) == 1
                  and fail_row_count(nj_text) == 1,
                  "exit=%d complaint=%s wanted=%d tally=%s fail_rows=%d PASS=%s "
                  "verdict='%s'" % (rc_nj, nj_count, CM_EXPECT_NOT_JUDGED,
                                    blocking_total_of(nj_text), fail_row_count(nj_text),
                                    passed_row(nj_text), nj_verdict[:70]))
        njc_dir = tempfile.mkdtemp(prefix="dca-commentsnjclean-")
        cm_dirs.append(njc_dir)
        cm_write_tree(njc_dir, CM_NJ_SKIP,
                      swap={"app/src/main/Alpha.kt": CM_NJ_ALPHA_CLEAN})
        rc_njc, njc_text = cm_run(njc_dir, ["--comments", "--quiet"])
        # A rule that fails every --comments run is not this rule: take the pointer out
        # and the same corpus has to go green again, over the same two files and the same
        # two judged citations, with no complaint line and no tally printed at all.
        cm_append(CM_GUARDS[10],
                  rc_njc == 0 and passed_row(njc_text)
                  and cm_corpus_line(njc_text)[:2] == nj_pair
                  and "non-comment line of the source corpus" not in njc_text
                  and blocking_total_of(njc_text) is None,
                  "exit=%d PASS=%s corpus=%s of_red=%s tally=%s"
                  % (rc_njc, passed_row(njc_text), cm_corpus_line(njc_text)[:2],
                     nj_pair, blocking_total_of(njc_text)))
        nk_dir = tempfile.mkdtemp(prefix="dca-commentsnk-")
        cm_dirs.append(nk_dir)
        cm_write_tree(nk_dir, CM_NJ_SKIP)
        with open(os.path.join(nk_dir, "known.txt"), "w", encoding="ascii") as nk_out:
            nk_out.write("app/src/main/Alpha.kt Gamma.kt:6 B-900 a key aimed at the "
                         "pointer written inside the string body\n")
        rc_nk, nk_text = cm_run(nk_dir, ["--comments", "--known",
                                         os.path.join(nk_dir, "known.txt"), "--quiet"])
        nk_count, nk_verdict = nj_complaint_of(nk_text)
        # The refusal has to arrive in the same pass as the complaint it cannot reach:
        # the key names the source file, so the loader turns it away, and the tally is
        # two -- this complaint plus the idle entry -- printed side by side.
        cm_append(CM_GUARDS[11],
                  rc_nk == 1 and nk_count == CM_EXPECT_NOT_JUDGED
                  and "must be the doc path" in nk_text
                  and "excuses nothing" in nk_text and not passed_row(nk_text)
                  and blocking_total_of(nk_text) == 2,
                  "exit=%d complaint=%s key_refused=%s idle_noted=%s tally=%s PASS=%s "
                  "verdict='%s'" % (rc_nk, nk_count, "must be the doc path" in nk_text,
                                    "excuses nothing" in nk_text,
                                    blocking_total_of(nk_text), passed_row(nk_text),
                                    nk_verdict[:70]))
        flag_nj, flag_verdict = nj_complaint_of(flagged)
        denom_hit = re.search(r", ([0-9]+) citation\(s\) on a non-comment line", flagged)
        # Whole corpus, every bad pin left in: the charged number and the printed
        # denominator are the SAME number, read off the two lines separately, so a lane
        # that later prints a second denominator cannot disagree with this one -- and the
        # tally equals the FAIL rows, which is what "counts into blocking" has to mean.
        cm_append(CM_GUARDS[12],
                  flag_nj is not None and denom_hit is not None
                  and flag_nj == int(denom_hit.group(1)) == CM_EXPECT_NOT_JUDGED
                  and blocking_total_of(flagged) == fail_row_count(flagged)
                  and blocking_total_of(flagged) == 2 and "--known" in flag_verdict,
                  "charged=%s printed=%s wanted=%d tally=%s fail_rows=%s verdict='%s'"
                  % (flag_nj, denom_hit.group(1) if denom_hit else "absent",
                     CM_EXPECT_NOT_JUDGED, blocking_total_of(flagged),
                     fail_row_count(flagged), flag_verdict[:70]))
    except (IOError, OSError, ValueError, KeyError) as exc:
        cm_append("comments harness", False, "error: %s" % exc)
    finally:
        for guard in CM_GUARDS:
            if guard not in cm_reached:
                results.append((guard, False,
                                "the comments harness did not reach this guard"))
        for base in cm_dirs:
            try:
                cm_rm(base)
            except OSError as exc:
                emit(sys.stderr, "selftest: could not clean the comments directory: %s"
                     % exc)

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
    parser.add_argument("--root-docs", action="store_true",
                        help="also judge the eight top-level promise documents; off by default")
    parser.add_argument("--comments", action="store_true",
                        help="also judge the line numbers written inside code comments: "
                             "every //, * or /* line of app/src/**/*.kt and of "
                             "app/build.gradle.kts. Off by default, so the standing docs/ "
                             "verdict is untouched. NOT adjudicable by --known, measured "
                             "rather than assumed: the adjudication loader refuses a key "
                             "whose first field is not a .md document path, and a comment "
                             "line has no id cell, so its row id is '-' and apply_known "
                             "refuses to match a finding with no identity. Run this mode "
                             "WITHOUT --known and re-pin what it reports in the source -- "
                             "a rotted comment pin is repaired in the comment, never "
                             "waived, because a waiver here would silence the only gate "
                             "that reads code comments at all.")
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)      # argparse exits 2 on bad arguments

    root = os.path.abspath(args.root)
    if args.selftest and args.root_docs:
        # The selftest's root-docs guards build a corpus of their own, so the flag
        # would change nothing here -- and a caller who passed both would believe the
        # probe had been widened. Refused loudly instead of honoured silently.
        emit(sys.stderr, "error: --root-docs has no effect with --selftest; the guards "
                         "already judge the flag against a corpus they build themselves")
        return 2
    if args.selftest and args.comments:
        # The same refusal for the same reason: the comments guards write their own
        # corpus, so passing both would leave the caller believing the scan had been
        # widened over the tree when it had not been widened at all.
        emit(sys.stderr, "error: --comments has no effect with --selftest; the guards "
                         "already judge the flag against a corpus they build themselves")
        return 2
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
    absent_docs = []
    if args.root_docs:
        extra, absent_docs = find_root_doc_files(root)
        doc_files = doc_files + extra
        # Printed under --quiet too: a corpus narrower than its own promise list is not
        # decoration to be silenced, it is the reason the count is lower.
        emit(sys.stdout, "root-docs: %d promise document(s) added%s" % (
            len(extra), (", missing: " + ", ".join(absent_docs)) if absent_docs else ""))
    if not doc_files:
        emit(sys.stderr, "error: no docs/*.md under %s" % root)
        return 2
    comment_files, comment_missing = [], []
    if args.comments:
        try:
            comment_files, comment_missing = find_comment_files(root)
        except OSError as exc:
            emit(sys.stderr, "error: cannot list %s/: %s" % (COMMENT_DIR, exc))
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
    comment_findings, comment_opened, comment_judged = [], [], 0
    # Step 79 lane B: the not-judged denominator is charged as a complaint below, not
    # only printed above, so the verdict section has to see the SAME number the corpus
    # line carries. Declared here, on the same footing as comment_judged, so a run with
    # the flag off reads 0 instead of reading nothing at all.
    comment_not_judged = 0
    if args.comments:
        # Off by default, and the lines above run untouched when it is: the register's
        # standing green claim is a claim about docs/, and a control session reads it.
        try:
            comment_findings, comment_opened, comment_not_judged = audit_comments(repo, comment_files)
        except (IOError, OSError) as exc:
            emit(sys.stderr, "error: unreadable input: %s" % exc)
            return 2
        before = len(findings)
        findings.extend(comment_findings)
        # Printed under --quiet as well, because the caller cannot read a count over a
        # corpus it has not been told the size of. M is counted out of the JUDGED set,
        # not out of what the audit returned: a count that promised citations the verdict
        # never saw is the same false witness this gate exists to refuse, and the break
        # that empties the extend is measured by the corpus guard because of it.
        comment_judged = len(findings) - before
        emit(sys.stdout, "comments: %d source file(s), %d citation(s) judged by the same "
                         "rules as a document row -- the citing document is the source "
                         "file, the citing row is the whole comment line, %d citation(s) "
                         "on a non-comment line of these files are counted but NOT judged%s"
             % (len(comment_opened), len(comment_findings), comment_not_judged,
                (", missing: " + ", ".join(comment_missing)) if comment_missing else ""))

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
                      unusable_known, sys.stdout, comment_files=len(comment_opened))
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
    # Step 75: a --comments corpus that lost a member is a NARROWER scan, not a clean
    # one, and it costs the run its green even when every citation the walk did open
    # reads OK -- the same rule step 74's reviewer enforced for the promise documents.
    # Every complaint below blocks the run, but none of them may hide the others:
    # a caller who fixes the first thing printed would still be standing on a stale
    # waiver or a promise document that left disk. Collect, print all, then decide once.
    blocking = 0
    if comment_missing:
        emit(sys.stdout, "FAIL %d promised --comments corpus member(s) are not on disk: "
                         "%s" % (len(comment_missing), ", ".join(comment_missing)))
        emit(sys.stdout, "verdict: the scan opened %d source file(s) and %d comment "
                         "citation(s). Restore the missing member or drop the flag -- a "
                         "count taken after a corpus shrank is evidence of nothing."
             % (len(comment_opened), comment_judged))
        blocking += 1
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
        # A comment finding has no waiver road at all, and a caller who is told
        # otherwise spends an hour writing keys the loader throws away. Measured:
        # --comments --known on the real tree leaves every comment citation red.
        if args.comments:
            in_comments = [f for f in comment_findings
                           if f["class"] != "OK" and not f["known"]]
            if in_comments:
                emit(sys.stdout, "verdict: %d of those sit in a code comment, where no "
                                 "--known entry can reach them: a comment row has no id "
                                 "cell, and a key whose first field is a source file is "
                                 "refused. Repair those in the comment itself -- name the "
                                 "symbol, not the number." % len(in_comments))
        blocking += 1
    # STEP 79 lane B: the number this run prints as a denominator used to be judged by
    # nobody. A pointer written on a NON-comment line -- inside a string body, an
    # assertion message, a dictionary key -- is counted, reported, and then never
    # resolved against the file it names, because the sweep that reads this corpus
    # judges comment lines only. That population is where a rotted pin hides best: it
    # names a file and a number, it reads as a citation to anyone scanning the source,
    # and no gate resolves it -- the shape of the find that emptied the comment lines in
    # the first place. A class that has been cleaned out cannot be left to refill
    # silently, so the count is a complaint now -- the same number the corpus line above
    # prints, reused here, never recounted, so the two can never disagree.
    if args.comments and comment_not_judged:
        emit(sys.stdout, "FAIL %d citation(s) sit on a non-comment line of the source "
                         "corpus -- inside a string body, an assertion message, a "
                         "dictionary key -- where no row of any document and no comment "
                         "line of any source file carries them: the sweep counted them "
                         "and judged none of them" % comment_not_judged)
        emit(sys.stdout, "verdict: no --known entry can reach a non-comment citation, "
                         "for the same reason none can reach a comment finding -- a "
                         "source-file row has no id cell to adjudicate against. Name "
                         "the symbol the pointer means inside the string, or move the "
                         "pointer onto a comment line this sweep judges; dropping the "
                         "pointer is a third way. Writing a key is not a way at all.")
        blocking += 1
    # B-84: a waiver that excuses nothing is not a harmless line in a text file. It
    # is a live wildcard: the next finding written at that same address is silenced by
    # an entry nobody wrote for it. Measured the day it fired -- the default walk
    # printed "1 --known entries matched nothing (stale adjudication)" and still said
    # PASS 491, and the entry had gone inert because the citation it waived started
    # passing on its own. A green gate cannot carry a note that means "this line does
    # not do what it looks like it does".
    # Step 74, part 2: with the flag on, a promise document that is simply gone has to
    # cost the run its green. Measured by the reviewer of part 1: deleting a name from
    # ROOT_DOCS, or a document from disk, left every guard green and the walk opened
    # fewer documents than the tool claims to judge.
    if absent_docs:
        emit(sys.stdout, "FAIL %d promised document(s) named by ROOT_DOCS are not on "
                         "disk: %s -- the walk judged %d document(s) while calling itself "
                         "a judge over %d"
             % (len(absent_docs), ", ".join(absent_docs), len(doc_files),
                len(doc_files) + len(absent_docs)))
        blocking += 1
    stale = ["%s %s %s" % k for k in unused_known]
    stale += ["%s (%s)" % (row[:70], why) for row, why in unusable_known]
    if stale:
        emit(sys.stdout, "FAIL %d adjudication entr%s that excuses nothing, with every "
                         "citation otherwise in order: %s"
             % (len(stale), "" if len(stale) == 1 else "y", "; ".join(
                to_ascii(s) for s in sorted(stale))))
        emit(sys.stdout, "verdict: an entry is retired by DELETING it (with a # RETIRED "
                         "line saying why), or a malformed one by fixing its form. A "
                         "PASS that carries a stale waiver is not a green gate: tomorrow's "
                         "finding at that address would be excused by a line no one owns.")
        blocking += 1
    if blocking:
        emit(sys.stdout, "verdict: %d blocking complaint(s) above, and this run found every "
                         "one of them in the same pass -- the list is complete, nothing "
                         "behind it was skipped."
             % blocking)
        return 1
    emit(sys.stdout, "PASS %d citations, %d adjudicated as KNOWN"
         % (len(findings), counts["KNOWN"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
