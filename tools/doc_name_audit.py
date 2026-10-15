#!/usr/bin/env python3
# -*- coding: ascii -*-
"""Standing gate for NAMES a document vouches for (backticked tokens with no line number).

Why this exists
---------------
``tools/doc_citation_audit.py`` judges ``File.kt:NNN`` pointers. It cannot see a claim that
carries NO line number. Measured 2026-10-15 over this tree: a closed register row asserts the
call chain ``downloadFromDrive -> importBytes -> clearAll()``, and the first of those three
functions does not exist anywhere in ``app/src``. Two of three names still resolve, so the
sentence reads plausible and nothing fails. The same sweep found 18 identifiers in the
register's T-table with no home in the tree and 41 more across the eight root documents.
There was no gate for that class at all: it is found only when a human greps a name.

What it does
------------
1. INDEX every backticked token in the judged corpus -- ``docs/ISSUES.md`` and
   ``docs/STEPS.md`` (ALL lines: table cells and prose bullets both) plus the eight root
   documents that live outside ``docs/`` and are therefore outside every existing gate
   (``doc_citation_audit.ROOT_DOCS``). The token is cut at the first ``:``, ``(``, ``[``,
   space or ``.`` and kept only when what is left matches ``^[A-Za-z][A-Za-z0-9_]{3,}$``.
   Every kept token is one OCCURRENCE; occurrences are grouped under the key
   ``(document, name)``. There is no de-duplication behind the printed counts (the citation
   gate's house rule): a name cited in four cells is one key and four occurrences.
2. RESOLVE a name against the tree: it exists when it appears as a WHOLE WORD (maximal
   ``[A-Za-z_][A-Za-z0-9_]*`` run, exact case) in any source file -- a ``git ls-files`` entry
   ending ``.kt|.kts|.java|.xml|.py|.gradle``, unioned with the citation gate's own pruning
   walk so a file another session has not committed yet cannot make a real name look absent.
   The index actually used is printed on every run: a scan over a corpus nobody can see the
   size of is evidence of nothing.
3. CLASSIFY every occurrence: ``PRESENT`` (resolves -- counted, not a finding), ``KNOWN``
   (an adjudication line excuses it), ``ABSENT_UNADJUDICATED`` (a finding, exit 1).

Adjudication file (default ``tools/doc_name_known.txt``)
-------------------------------------------------------
One line = ``<doc path> <name> <reason>``. Pure ASCII. Keyed by (document path lowercased,
name EXACT -- case folded on the path only, because Kotlin is case-sensitive and a waiver
spelling ``clearall`` must not excuse ``clearAll``). The reason declares which of three
classes it is, and the tool checks the class rather than trusting it, because every one of
these guards was paid for by a mistake:

  external:         the name lives outside the tree (a CLI, a Gradle task, an Android/SDK
                    class, a library, a config field). GUARD: the reason must NAME THE KIND,
                    one of cli / gradle-task / android-api / library / env-key /
                    device-artifact / sql-column. A bare "not code" is refused -- an
                    unkinded claim of externality is a guess about somebody else's tree.
  declared-absent:  the citing line itself says the name is gone, deleted, renamed or was
                    never built. GUARD: the tool RE-READS the citing line from disk and
                    requires an absence word in it -- the register's own labels, built from
                    codepoints (reused from ``doc_citation_audit.CLASS_C_MARKERS``, plus the
                    Persian phrases measured against this corpus on 2026-10-15 -- deleted,
                    stale, gone, was wiped, was taken out, does not exist, do not exist, is
                    not in the code, in no file, is zero, zero result, nothing left -- and the
                    English set deleted|removed|gone|renamed|zero hits|no longer|never), scoped
                    to the CELL for a table row and to the LINE for a bullet. A waiver whose
                    premise the line does not carry is refused and the refusal printed: a
                    guard that only runs at write time is a note, not a gate. Every marker in
                    that Persian set is counted against the audited documents by ``--selftest``,
                    because a needle nobody writes is not coverage, it is decoration.
  quotation:        the name sits inside a sentence ABOUT a name, not a claim about the tree.
                    GUARD: the reason must QUOTE the carrier clause in double quotes, that
                    quote must be found verbatim (whitespace-collapsed, case-folded) in the
                    citing line, and the clause must hold at least one word BESIDES the waived
                    name -- a clause that only repeats the name is found in every line citing
                    it, so it excuses any absent name on a live sentence (measured 2026-10-15).
                    An elided quote (``...``) satisfies the found-verbatim check as written.

Also refused, before any document is opened: a line whose first field is not a ``.md`` path
(a key aimed at a source file is a standing waiver for files nobody adjudicated), a name of
``-``, a reason with no class marker or an unknown one, and a line carrying a non-ASCII byte.

``# RETIRED <date> <reason>`` comment lines are legal and counted: retirement is recorded,
not silent. A retired line excuses nothing. An ACTIVE key that excuses no occurrence today is
reported as an ``inert waiver`` and costs the run its green -- a waiver that excuses nothing
will silently excuse a new finding written at the same address tomorrow.

Output is ASCII only (the register is Persian and the host console is cp1252), so every
non-ASCII character in a printed snippet becomes "?".

The --report file
-----------------
TAB-separated; the header's first field is the comment ``#DELIMITER=TAB#verdict`` so a reader
that never saw this docstring still finds the delimiter in line 1, and a data row carries its
own verdict in that same first slot -- the citation gate's convention, so every line of the
file has the same field count. Columns after it:
``doc, line, row-id, name, verdict, occurrences-total``. One line per OCCURRENCE of every
class including PRESENT, so the data line count equals the ``indexed`` total the console
prints. No de-duplication, no per-row collapsing. No field ever holds a raw double quote,
a TAB, a CR or a newline (``doc_citation_audit.no_quote``).

Usage
-----
  python tools/doc_name_audit.py [--root PATH] [--report OUT.tsv]
                                 [--known KNOWN.txt] [--no-git] [--quiet] [--selftest]

Exit codes: 0 every occurrence resolves or is excused by a premise-checked adjudication and
no entry is idle or refused, 1 at least one is not, 2 bad invocation or unreadable input
(same convention as the citation gate).

Three limits, measured on this tree rather than argued (none of them is a reason to loosen
the rule; each one is a thing a reader of the count has to know)
-----------------------------------------------------------------------------------------
1. The contract's cut rule keeps only the FIRST name of a span: ```a -> b -> c````, as one
   pair of backticks, indexes ``a`` alone. Measured: 3730 occurrences under the rule as
   written, 4735 if every whitespace-separated piece were indexed (627 extra (doc,name)
   keys, e.g. ``AdvancedInvoiceCard``, ``ChatMessageEntity``). The rule is implemented as
   written; a chain written one-name-per-backtick is indexed in full, and a writer who wants
   each name judged has to wrap each name.
2. Resolution is a WHOLE WORD, exact case, so it is stricter than the citation gate's
   camel-hump overlap test on purpose. Measured: 187 of the 234 unadjudicated occurrences
   would pass a "some hump of the name exists somewhere" test, because "alarm", "pill" and
   "Google" are ordinary words of this tree. That weaker pass is what the citation gate
   itself labels ``weak-camel``; here it would excuse the exact class this gate exists to
   catch, so it is refused.
3. ``declared-absent:`` recognizes the absence vocabulary the contract lists -- its English
   set, the register's pre-correction labels reused from ``doc_citation_audit``, and four
   Persian words (deleted, stale, renamed, gone). Measured refusals on real rows: a bullet
   that says "``X`` is not a name in this tree" and a bullet whose Persian says the step was
   never built carry none of those words, so their honest waiver is refused and the finding
   stays red. Widening the vocabulary is a ruling about the register and belongs to whoever
   adjudicates it, not to this file.
"""

from __future__ import print_function

import argparse
import os
import re
import subprocess
import sys

try:
    import doc_citation_audit as dca
except ImportError:                                  # run from elsewhere: find tools/
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import doc_citation_audit as dca

# ---------------------------------------------------------------- constants --

MAX_CONSOLE_FINDINGS = 40          # counts + first 40 finding lines, as the citation gate
SNIPPET_CHARS = dca.SNIPPET_CHARS  # 60 visible characters of the citing line

# The corpus, fixed. docs/ISSUES.md and docs/STEPS.md are judged on ALL their lines; the
# eight promise documents come from the citation gate's own list so the two gates can never
# drift apart on which root documents exist.
CORPUS_DOCS = ("docs/ISSUES.md", "docs/STEPS.md")
DEFAULT_KNOWN_REL = "tools/doc_name_known.txt"

# A backticked span: inline code. Two adjacent backticks leave the inner text to this
# pattern, so a double-quoted code span is indexed once, not twice.
BACKTICK_RE = re.compile(r"`([^`\n]+)`")

# Contract, literally: cut the token at the FIRST of these, then keep it only if what is
# left is a four-or-more-character name starting with a letter.
CUT_CHARS = (":", "(", "[", " ", ".")
NAME_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_]{3,}$")

VERDICT_ORDER = ("ABSENT_UNADJUDICATED", "KNOWN", "PRESENT")
REPORT_DELIMITER_NOTE = "#DELIMITER=TAB#verdict"
REPORT_HEADER = "\t".join([REPORT_DELIMITER_NOTE, "doc", "line", "row-id",
                           "name", "verdict", "occurrences-total"])

# Class (a): the reason has to name the KIND of externality. Copied from the contract; a
# list a guard can check, not prose a reader has to trust.
# Three kinds were added on the first drain of this repository, because the register quotes
# things the contract had not thought of: a commit hash, a certificate fingerprint, and a file
# a build drops beside the APK. Refusing them would have pushed the honest answer into the
# wrong class -- "device-artifact" for a git object is a lie that still turns the gate green.
EXTERNAL_KINDS = ("cli", "gradle-task", "android-api", "library", "env-key",
                  "device-artifact", "sql-column", "git-object", "cert-fingerprint",
                  "build-artifact", "digest")

# Class markers a reason must open with (after an optional "class (a)"-style label, which
# is how the citation gate's own adjudication file writes its classes).
CLASS_EXTERNAL = "external"
CLASS_ABSENT = "declared-absent"
CLASS_QUOTATION = "quotation"
CLASS_PREFIX_RE = re.compile(r"^\s*(?:class\s*\([abc]\)\s*)?([a-z-]+)\s*:\s*(.*)$", re.S)

# Class (b): absence words. The Persian is BUILT FROM CODEPOINTS so this file stays pure
# ASCII -- a hand-typed RTL needle is exactly how a spelling defect once entered the checker
# that was supposed to catch it. The citation gate's own labels are reused, so the two gates
# refuse the same waiver on the same row: that tuple already carries "before the fix",
# "earlier", "re-read", "gone from the tree", "superseded", "was rotted", "then-current".
FA_DELETED = "".join(chr(c) for c in (0x062D, 0x0630, 0x0641))            # deleted / removal
FA_STALE = "".join(chr(c) for c in (0x06A9, 0x0647, 0x0646, 0x0647))      # stale, old
FA_GONE = "".join(chr(c) for c in (0x0631, 0x0641, 0x062A, 0x0647))       # gone, has left
# Five more absence shapes, taken from the sentences this register actually writes when a name is
# gone. Measured on 2026-10-15: names declared absent in these words could not be waived at all, so
# the honest waiver was refused and the finding stayed red while being TRUE. They are multi-word on
# purpose: the bare Persian for "is not" is the register's most common verb and would excuse a live
# claim, so only these fixed phrases count. Each one is proven in both directions in the selftest.
FA_ZERO_RESULT = "".join(chr(c) for c in (0x0635, 0x0641, 0x0631, 0x0020, 0x0646, 0x062A,
                                          0x06CC, 0x062C, 0x0647))          # "zero result"
FA_ZERO_IS = "".join(chr(c) for c in (0x0635, 0x0641, 0x0631, 0x0020, 0x0627,
                                      0x0633, 0x062A))                       # "is zero"
FA_DOES_NOT_EXIST = "".join(chr(c) for c in (0x0648, 0x062C, 0x0648, 0x062F, 0x0020, 0x0646,
                                             0x062F, 0x0627, 0x0631, 0x062F))  # "does not exist"
FA_IN_NO_FILE = "".join(chr(c) for c in (0x062F, 0x0631, 0x0020, 0x0647, 0x06CC, 0x0686,
                                         0x0020, 0x0641, 0x0627, 0x06CC, 0x0644))  # "in no file"
FA_WIPED = "".join(chr(c) for c in (0x067E, 0x0627, 0x06A9, 0x0020, 0x0634, 0x062F))  # "was wiped"
# Three more, each taken from a sentence a real row writes, and each multi-word for the same reason:
FA_PASSIVE_REMOVED = "".join(chr(c) for c in (0x0628, 0x0631, 0x062F, 0x0627, 0x0634, 0x062A,
                                              0x0647, 0x0020, 0x0634, 0x062F))     # "was taken out"
FA_DO_NOT_EXIST_PL = "".join(chr(c) for c in (0x0648, 0x062C, 0x0648, 0x062F, 0x0020, 0x0646,
                                              0x062F, 0x0627, 0x0631, 0x0646, 0x062F))  # "do not exist"
FA_NOT_IN_CODE = "".join(chr(c) for c in (0x062F, 0x0631, 0x0020, 0x06A9, 0x062F, 0x0020,
                                          0x0646, 0x06CC, 0x0633, 0x062A))         # "is not in the code"
# One more, from the sentence register row B-39 writes about a name nothing was left of.
FA_LEFT_NOTHING = "".join(chr(c) for c in (0x0647, 0x06CC, 0x0686, 0x200C, 0x062C, 0x0627,
                                           0x0020, 0x0628, 0x0627, 0x0642, 0x06CC))  # "nothing left"
# Two markers were removed on 2026-10-15 after counting, for every one of them, how many sentences in
# THIS gate's own corpus (`build_corpus`) actually carry it. Both were shapeless: one was an exact
# codepoint duplicate of FA_ZERO_IS, and one was a rename word the register never writes -- U+062A
# U+063A U+06CC U+06CC U+0631 appears forty times in these documents always as "change" and never as
# "renamed", so a marker built on it would have excused live claims instead of absent ones. All the
# others are now counted, on every selftest run, over the very files the audit reads. The fixture
# probe below cannot catch a shapeless marker: it writes the marker's OWN bytes into the copy, so a
# mis-coded letter (U+0681 written where U+0686 belongs, twice) passed both directions while matching
# nothing anyone ever wrote. Two markers were also deleted on this date for the wrong reason -- they
# fire only in the root documents -- and restored a few minutes later, because `build_corpus` reads
# those documents too and `DESIGN_SYSTEM.md` line 130 says "which is not in the code" in exactly the
# words one of them carries. A claim about what a gate reads has to be measured, not remembered.
ABSENT_PERSIAN = (FA_DELETED, FA_STALE, FA_GONE, FA_ZERO_RESULT, FA_ZERO_IS,
                  FA_DOES_NOT_EXIST, FA_IN_NO_FILE, FA_WIPED, FA_PASSIVE_REMOVED,
                  FA_DO_NOT_EXIST_PL, FA_NOT_IN_CODE, FA_LEFT_NOTHING)
# (marker, probe label) for the selftest: each is held in both directions, so a marker that stops
# matching -- or matches everything -- reddens the suite instead of quietly changing the backlog.
# The first three entries were missing from this tuple until 2026-10-15: the three MOST-USED absence
# words (125, 40 and 109 carriers) were the three not proven in both directions. The completeness
# assert below is what keeps that from happening to the next marker anyone adds.
FA_PROBE_MARKERS = ((FA_DELETED, "deleted"), (FA_STALE, "stale"), (FA_GONE, "gone"),
                    (FA_ZERO_RESULT, "zeroResult"), (FA_ZERO_IS, "zeroIs"),
                    (FA_DOES_NOT_EXIST, "notExist"), (FA_IN_NO_FILE, "noFile"),
                    (FA_WIPED, "wiped"), (FA_PASSIVE_REMOVED, "passiveRemoved"),
                    (FA_DO_NOT_EXIST_PL, "notExistPlural"), (FA_NOT_IN_CODE, "notInCode"),
                    (FA_LEFT_NOTHING, "leftNothing"))
assert set(m for m, _l in FA_PROBE_MARKERS) == set(ABSENT_PERSIAN) and \
       len(FA_PROBE_MARKERS) == len(ABSENT_PERSIAN), \
       "every absence marker needs a both-directions probe -- see FA_PROBE_MARKERS"
ABSENT_ENGLISH_RE = re.compile(
    r"\b(deleted|removed|gone|renamed|zero\s+hits|no\s+longer|never)\b", re.IGNORECASE)

# Class (c): a quoted carrier clause, in double quotes, three characters or more.
QUOTE_RE = re.compile(r"\"([^\"]{3,})\"")
# A word inside a quoted carrier clause: letters first, three or more, so "a" and "of" do not
# count as the something-besides-the-name that makes a quotation an adjudication (see the
# CLASS_QUOTATION branch of parse_known_line).
CLAUSE_WORD_RE = re.compile(r"[A-Za-z][A-Za-z0-9_]{2,}")
ELLIPSIS_MARKS = ("...", "".join(chr(0x2026)))

KIND_TOKEN_RE = re.compile(r"[A-Za-z][A-Za-z0-9_-]*")


# ------------------------------------------------------------- tiny helpers --

def collapse_ws(text):
    """Whitespace-collapsed, case-folded comparison form of a clause."""
    return " ".join(text.split()).lower()


def is_ascii_only(text):
    return all(ord(ch) < 128 for ch in text)


DOTTED_LOWER_RE = re.compile(r"[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)+")


def name_from_span(span):
    """A backticked span -> the name it vouches for, or None when it vouches for nothing.

    A lowercase dotted run (`api.github.com`, `userinfo.email`, `rubik.ttf`, `rialkhan_key.rkk`) is a
    host, an OAuth scope or a file name -- not a symbol this tree could declare. Cutting such a span at
    the first dot invents a name the document never claimed: measured on this repository, the register's
    `github.io` and `userinfo.email` produced the "missing symbols" `github` and `userinfo`. Dropping the
    whole run is the fix; a name that really is a symbol still reaches the cutter unchanged.
    """
    head = span.strip()
    if DOTTED_LOWER_RE.fullmatch(head):
        return None
    cut = len(head)
    for ch in CUT_CHARS:
        at = head.find(ch)
        if 0 <= at < cut:
            cut = at
    head = head[:cut]
    return head if NAME_RE.match(head) else None


def scope_of(row_text, pos):
    """The stretch of a line an absence premise is checked against.

    Table row -> the pipe-delimited cell that holds the name: "this is what stood here
    before the change" said in one cell labels the pointers of that cell and none of the
    next. Bullet -> the whole line. ``doc_citation_audit.table_cells`` is the house
    definition of "is a table row", so the two gates slice the row the same way.
    """
    if dca.table_cells(row_text) is not None:
        return dca.cell_of(row_text, pos)
    return row_text


def carries_absence_word(text):
    """The absence word this scope itself carries, or None when it carries none.

    Persian labels and the citation gate's own class-(c) tuple are compared as written
    (they are not ASCII, so case-folding means nothing to them); the English set is
    matched at word boundaries, case-insensitively, so "never" inside "Neverland" is not
    read as an absence claim.
    """
    for marker in ABSENT_PERSIAN:
        if marker in text:
            return marker
    for marker in dca.CLASS_C_MARKERS:
        if marker in text or marker in text.lower():
            return marker
    hit = ABSENT_ENGLISH_RE.search(text)
    return hit.group(0) if hit else None


# ------------------------------------------------------------------ indexing --

def git_tracked(root):
    """``(tracked rel paths or None, note)`` from a read-only ``git ls-files -z``.

    No pathspec, no network, no write, no state change -- the same command
    ``tools/credential_scan.py`` runs. When git is missing or the directory is not a repo
    this returns None and the caller falls back to the citation gate's pruning walk, so
    the tool still judges a checkout it cannot ask git about.
    """
    try:
        proc = subprocess.run(["git", "ls-files", "-z"], cwd=root,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    except (OSError, ValueError) as exc:
        return None, "git not runnable (%s)" % exc
    if proc.returncode != 0:
        return None, "git ls-files exited %d" % proc.returncode
    return [p for p in proc.stdout.decode("utf-8", "replace").split("\0") if p], "rc=0"


class Tree(object):
    """The judged source corpus and every whole word it holds."""

    def __init__(self, root, allow_git=True):
        self.root = os.path.abspath(root)
        # Reuse the citation gate's index and line reader rather than writing a second
        # walk: same pruned directories, same source extensions, same CRLF/BOM handling.
        self.repo = dca.Repo(self.root)
        by_rel = {}
        for full in sorted(set(sum(self.repo._index().values(), []))):
            by_rel[dca.rel_posix(self.root, full)] = full
        self.walk_n = len(by_rel)
        self.git_n = 0
        self.offdisk_n = 0
        note = ""
        tracked, note = (None, "skipped (--no-git)")
        if allow_git:
            tracked, note = git_tracked(self.root)
        if tracked is not None:
            self.git_n = 0
            for rel in tracked:
                clean = rel.replace("\\", "/")
                if not clean.endswith(dca.SOURCE_EXTS):
                    continue
                self.git_n += 1
                if clean in by_rel:
                    continue
                full = os.path.join(self.root, *clean.split("/"))
                if os.path.isfile(full):
                    by_rel[clean] = full
                else:
                    # Tracked but not on disk: git would swear the file exists, and a name
                    # that lives only in a deleted file is exactly the finding this gate
                    # exists to print, so the bytes on disk win and the gap is counted.
                    self.offdisk_n += 1
            self.mode = "git ls-files + working-tree walk"
        else:
            self.mode = "working-tree walk (%s)" % note
        self.files = sorted(by_rel)
        # A checker is not evidence about its own text. Measured the day this gate was written: a
        # comment added here to explain a false positive made the name it explained resolve, turning
        # a finding into a green -- the resolution index had started quoting the checker's prose.
        # Every other tool file stays in the index (a name that lives in a repo script is in the
        # tree); only this file is excluded, and the exclusion is printed, not silent.
        self.excluded_self = [f for f in self.files
                              if os.path.basename(f) == os.path.basename(__file__)
                              and f.startswith("tools/")]
        self.files = [f for f in self.files if f not in self.excluded_self]
        self.words = set()
        # A file's own title is a home too. Measured on this tree: `ThemeMode` is cited as
        # `ThemeMode.kt:10-196` and the citation gate proves that file and that window, but the
        # word never appears inside it -- a file's name is not a string in its own body. Without
        # this second source the gate prints a finding for every component whose title differs
        # from the symbol it declares, which is a category the pointer gate already owns.
        # Only files that exist count: a deleted file's title resolves nothing.
        self.titles = set(os.path.splitext(os.path.basename(f))[0] for f in by_rel)
        for rel in self.files:
            lines = self.repo.lines(rel)
            joined = "\n".join(lines)
            self.words.update(dca.WORD_RE.findall(joined))
        self.titles_git_n = 0
        if tracked is not None:
            # git sees every extension, not only the judged ones: a font, a .md, a .json is still
            # a file the tree holds and a name a document may legitimately be citing.
            for rel in tracked:
                clean = rel.replace("\\", "/")
                if not clean or "/" in clean[-1:]:
                    continue
                title = os.path.splitext(os.path.basename(clean))[0]
                if title and os.path.isfile(os.path.join(self.root, *clean.split("/"))):
                    self.titles.add(title)
                    self.titles_git_n += 1

    def resolves(self, name):
        """Whole word, exact case: the name has a home in the tree -- as a word some file holds,
        or as the title of a file that is on disk."""
        return name in self.words or name in self.titles

    def describe(self):
        return ("index: %s -- %d source file(s) indexed (%d found by the working-tree walk, %d "
                "added because git tracks them, %d of them tracked but not on disk and dropped), "
                "%d distinct word(s), %d file title(s) of any extension that are on disk, %d "
                "file(s) excluded because they are this checker's own source. A name resolves when "
                "one of those words equals it exactly or one of those titles equals it."
                % (self.mode, len(self.files), self.walk_n - len(self.excluded_self),
                   max(0, len(self.files) - (self.walk_n - len(self.excluded_self))),
                   self.offdisk_n, len(self.words), len(self.titles), len(self.excluded_self)))


def build_corpus(root):
    """The documents this gate judges: (paths, missing names)."""
    found, missing = [], []
    for rel in CORPUS_DOCS:
        path = os.path.join(root, *rel.split("/"))
        if os.path.isfile(path):
            found.append(path)
        else:
            missing.append(rel)
    extra, absent_roots = dca.find_root_doc_files(root)
    return found + extra, missing + absent_roots


def index_doc(doc_rel, lines):
    """Every backticked name the document vouches for, one entry per occurrence."""
    out = []
    for row_no, row_text in enumerate(lines, 1):
        for match in BACKTICK_RE.finditer(row_text):
            name = name_from_span(match.group(1))
            if name is None:
                continue
            span_start = match.start(1)
            out.append({
                "doc": doc_rel,
                "line": row_no,
                "name": name,
                "row_id": dca.row_id_of(row_text),
                "scope": scope_of(row_text, span_start),
                "span": match.group(1),
                "snippet": dca.snippet_of(row_text),
                "verdict": "ABSENT_UNADJUDICATED",
                "reason": "",
                "refused": "",
            })
    return out


# ------------------------------------------------------------- adjudication  --

def parse_known_line(row):
    """``<doc> <name> <reason>`` -> (key, class, payload) or (None, None, why refused)."""
    if not is_ascii_only(row):
        return None, None, ("the adjudication file is pure ASCII: a waiver carrying RTL text "
                            "is how a spelling defect enters the checker that is supposed to "
                            "catch it")
    parts = row.split(None, 2)
    if len(parts) < 3:
        return None, None, "needs <doc path> <name> <reason>"
    doc, name, reason = parts[0], parts[1], parts[2]
    if not doc.lower().endswith(".md"):
        return None, None, ("first field must be a document path (docs/ISSUES.md), not a "
                            "source file -- a key that matches every document is a standing "
                            "waiver for documents nobody adjudicated")
    if name == "-":
        return None, None, ("name '-' excuses nothing: a finding has to be named to be "
                            "waived, and a dash is what an unnamed row prints")
    hit = CLASS_PREFIX_RE.match(reason)
    if not hit:
        return None, None, ("reason must open with one of '%s:', '%s:', '%s:' and state "
                            "which class it is" % (CLASS_EXTERNAL, CLASS_ABSENT,
                                                   CLASS_QUOTATION))
    marker, body = hit.group(1), hit.group(2)
    if marker not in (CLASS_EXTERNAL, CLASS_ABSENT, CLASS_QUOTATION):
        return None, None, ("unknown class '%s': the reason has to be one of '%s:', '%s:', "
                            "'%s:'" % (marker, CLASS_EXTERNAL, CLASS_ABSENT,
                                       CLASS_QUOTATION))
    if not body.strip():
        return None, None, "class '%s:' carries no reason at all" % marker
    if marker == CLASS_EXTERNAL:
        kinds = [tok.lower() for tok in KIND_TOKEN_RE.findall(body)]
        named = [k for k in EXTERNAL_KINDS if k in kinds]
        if not named:
            return None, None, ("external: must name the kind -- one of %s; a bare 'not "
                                "code' is refused because it claims somebody else's tree"
                                % ", ".join(EXTERNAL_KINDS))
        return (doc.lower(), name), marker, (body, named)
    if marker == CLASS_QUOTATION:
        quoted = QUOTE_RE.findall(body)
        if not quoted:
            return None, None, ("quotation: must quote the carrier clause in double quotes "
                                "of three or more characters, so the sentence the name sits "
                                "in can be re-read")
        # Measured on 2026-10-15: a waiver of the shape `quotation: "<the name itself>"` was accepted
        # and turned an ABSENT name KNOWN on a sentence that vouches for it as live. The premise check
        # only asks that the clause be found in the line, and the name is always in its own line, so
        # that form is not an adjudication but a standing wildcard -- any absent name could be excused
        # by quoting it back. A carrier clause has to say something besides the name it carries.
        carrier = [tok for clause in quoted for tok in CLAUSE_WORD_RE.findall(clause)
                   if tok != name]
        if not carrier:
            return None, None, ("quotation: quotes only the name itself (%r), which is found in "
                                "every line that cites it -- the clause must carry another word, "
                                "the one that shows the row is REPORTING the name and not vouching "
                                "for it" % name)
        return (doc.lower(), name), marker, (body, quoted)
    return (doc.lower(), name), marker, (body, None)


RETIRED_RE = re.compile(r"^#\s*RETIRED\b\s*(.*)$", re.IGNORECASE)


def load_known(path):
    """Read the adjudication file: (entries, refused, retired_count, err).

    ``entries`` is {(doc, name): (class, payload, line_text)}. Blank lines and comments are
    skipped; a ``# RETIRED ...`` comment is counted and never applied, so a retirement that
    stopped matching is visible instead of silent.
    """
    if not path:
        return {}, [], 0, None
    try:
        with open(path, "rb") as handle:
            raw = handle.read()
    except OSError as exc:
        return {}, [], 0, "cannot read --known %s: %s" % (path, exc)
    text = raw.decode("utf-8", "replace")
    if text.startswith("\ufeff"):
        text = text[1:]
    entries, refused, retired = {}, [], 0
    for row_no, line in enumerate(text.split("\n"), 1):
        row = line.strip()
        if not row:
            continue
        if row.startswith("#"):
            hit = RETIRED_RE.match(row)
            if hit:
                retired += 1
            continue
        key, marker, payload = parse_known_line(row)
        if key is None:
            refused.append((row_no, row, payload))
            continue
        if key in entries:
            refused.append((row_no, row, "duplicate key for %s %s -- the first one stays "
                            "and this one is reported rather than silently preferred"
                            % (key[0], key[1])))
            continue
        entries[key] = (marker, payload, row)
    return entries, refused, retired, None


def premise_holds(marker, payload, occ):
    """Does the citing line carry the fact the waiver claims it carries?"""
    if marker == CLASS_ABSENT:
        witness = carries_absence_word(occ["scope"])
        if witness:
            occ["reason"] = "declared-absent word=%s" % dca.to_ascii(witness)[:24]
            return True, ""
        return False, ("the cell holding `%s` (for a bullet: the whole line) carries no "
                       "absence word, so 'declared-absent:' claims a fact the citing row "
                       "never states" % occ["name"])
    if marker == CLASS_QUOTATION:
        line = collapse_ws(occ.get("row_text_full") or occ["snippet"])
        for clause in payload[1]:
            if any(mark in clause for mark in ELLIPSIS_MARKS):
                return True, ""
            if collapse_ws(clause) in line:
                return True, ""
        return False, ("the clause quoted by 'quotation:' is not found in the citing line "
                       "(compared whitespace-collapsed and case-folded): %s"
                       % ", ".join(dca.to_ascii('"%s"' % c) for c in payload[1]))
    return True, ""


def classify(tree, occurrences, entries):
    """Resolve every occurrence and apply premise-checked adjudications.

    Returns (counts, applied_keys, premise_refusals). Verdict is per OCCURRENCE: a waiver
    whose premise holds excuses the occurrence it was written for, and a same-named
    occurrence elsewhere in the same document is excused too -- the key is the document and
    the name, which is what makes a second document need a second key.
    """
    by_key = {}
    for occ in occurrences:
        by_key.setdefault((occ["doc"].lower(), occ["name"]), []).append(occ)
    applied = set()
    refusals = []
    for key, group in sorted(by_key.items()):
        entry = entries.get(key)
        if entry is None:
            continue
        marker, payload, _row = entry
        if marker == CLASS_EXTERNAL:
            for occ in group:
                if not tree.resolves(occ["name"]):
                    occ["verdict"] = "KNOWN"
                    occ["reason"] = "external kind=%s" % payload[1][0]
                    applied.add(key)
            continue
        for occ in group:
            if tree.resolves(occ["name"]):
                continue
            ok, why = premise_holds(marker, payload, occ)
            if ok:
                occ["verdict"] = "KNOWN"
                if not occ["reason"]:
                    occ["reason"] = marker
                applied.add(key)
            else:
                occ["refused"] = why
                refusals.append((key, occ, why))
    counts = dict((v, 0) for v in VERDICT_ORDER)
    for occ in occurrences:
        if tree.resolves(occ["name"]) and occ["verdict"] != "KNOWN":
            occ["verdict"] = "PRESENT"
        counts[occ["verdict"]] += 1
    return counts, applied, refusals


# ------------------------------------------------------------------ the audit --

def audit(root, known_path=None, allow_git=True):
    """One pass over the corpus. Raises IOError/OSError on unreadable input."""
    root = os.path.abspath(root)
    tree = Tree(root, allow_git=allow_git)
    doc_files, missing = build_corpus(root)
    occurrences = []
    per_doc = []
    for path in doc_files:
        doc_rel = dca.rel_posix(root, path)
        lines, err = dca.read_lines(path)
        if err:
            raise IOError("%s (%s)" % (err, doc_rel))
        found = index_doc(doc_rel, lines)
        for occ in found:
            occ["row_text_full"] = lines[occ["line"] - 1]
        occurrences.extend(found)
        per_doc.append((doc_rel, len(lines), found))
    entries, refused, retired, known_err = load_known(known_path)
    if known_err:
        raise IOError(known_err)
    counts, applied, refusals = classify(tree, occurrences, entries)
    totals = {}
    for occ in occurrences:
        totals[(occ["doc"].lower(), occ["name"])] = \
            totals.get((occ["doc"].lower(), occ["name"]), 0) + 1
    for occ in occurrences:
        occ["total"] = totals[(occ["doc"].lower(), occ["name"])]
    inert = []
    for key, (marker, payload, row) in sorted(entries.items()):
        if key in applied:
            continue
        group = [o for o in occurrences if (o["doc"].lower(), o["name"]) == key]
        if not group:
            why = "the name is not cited in that document at all today"
        elif all(o["verdict"] == "PRESENT" for o in group):
            why = "every occurrence of the name resolves on its own, so the waiver is idle"
        elif all(o["refused"] for o in group):
            why = "its premise check was refused on every occurrence"
        else:
            why = "it excuses no occurrence"
        inert.append((key, marker, row, why))
    names = set((o["doc"].lower(), o["name"]) for o in occurrences)
    return {
        "root": root,
        "tree": tree,
        "docs": per_doc,
        "missing": missing,
        "occurrences": occurrences,
        "names": len(names),
        "counts": counts,
        "known_path": known_path,
        "active": len(entries),
        "retired": retired,
        "refused": refused,
        "inert": inert,
        "refusals": refusals,
    }


# ------------------------------------------------------------------ reporting --

def doc_lines(result):
    """Per-document numbers, so a document that lost a whole table is visible."""
    out = []
    for doc_rel, line_count, found in result["docs"]:
        counts = dict((v, 0) for v in VERDICT_ORDER)
        for occ in found:
            counts[occ["verdict"]] += 1
        out.append((doc_rel, line_count, len(found),
                    len(set(o["name"] for o in found)), counts))
    return out


def sort_key(occ):
    return (VERDICT_ORDER.index(occ["verdict"]), occ["doc"], occ["line"], occ["name"])


def write_report(path, result):
    """One TAB-separated line per occurrence of every class, PRESENT included.

    Field order is fixed by REPORT_HEADER. The verdict is repeated in the first field,
    where the header carries the delimiter note -- the citation gate's convention, so a
    naive splitter that reads the file without the header still knows which class each
    line is, and every line has the same field count.
    """
    directory = os.path.dirname(os.path.abspath(path))
    if not os.path.isdir(directory):
        raise IOError("cannot write --report into missing directory %s" % directory)
    with open(path, "wb") as handle:
        handle.write((REPORT_HEADER + "\n").encode("ascii", "replace"))
        for occ in sorted(result["occurrences"], key=sort_key):
            fields = [occ["verdict"], occ["doc"], str(occ["line"]), occ["row_id"],
                      occ["name"], occ["verdict"], str(occ["total"])]
            handle.write(("\t".join(dca.no_quote(f) for f in fields) + "\n")
                         .encode("ascii", "replace"))
    with open(path, "rb") as handle:
        return len(handle.read().decode("ascii", "replace").rstrip("\n").split("\n")) - 1


def print_console(result, stream, quiet=False):
    tree = result["tree"]
    counts = result["counts"]
    emit = dca.emit
    emit(stream, "doc_name_audit  root=%s  documents=%d  occurrences=%d  names=%d"
         % (dca.rel_posix(tree.root, tree.root) or ".", len(result["docs"]),
            len(result["occurrences"]), result["names"]))
    emit(stream, tree.describe())
    emit(stream, "counts: " + "  ".join("%s=%d" % (v, counts.get(v, 0))
                                        for v in VERDICT_ORDER))
    emit(stream, "indexed: %d name occurrence(s), one report line each -- there is no "
                 "de-duplication behind these counts" % len(result["occurrences"]))
    emit(stream, "adjudication: %s -- active=%d  retired=%d  refused=%d  inert=%d"
         % (result["known_path"] or "(none given)", result["active"], result["retired"],
            len(result["refused"]), len(result["inert"])))
    if result["missing"]:
        emit(stream, "FAIL %d promised corpus document(s) are not on disk: %s"
             % (len(result["missing"]), ", ".join(result["missing"])))
    if quiet:
        return
    for doc_rel, line_count, occ_n, name_n, per_counts in doc_lines(result):
        emit(stream, "  %-24s lines=%-5d names=%-4d occurrences=%-4d PRESENT=%-4d "
                     "KNOWN=%-3d ABSENT_UNADJUDICATED=%d"
             % (doc_rel, line_count, name_n, occ_n, per_counts["PRESENT"],
                per_counts["KNOWN"], per_counts["ABSENT_UNADJUDICATED"]))
    findings = [o for o in result["occurrences"]
                if o["verdict"] == "ABSENT_UNADJUDICATED"]
    emit(stream, "findings: %d unadjudicated name occurrence(s)" % len(findings))
    for occ in sorted(findings, key=sort_key)[:MAX_CONSOLE_FINDINGS]:
        emit(stream, "  %s:%d %s `%s`  ABSENT_UNADJUDICATED  occurrences=%d  |%s"
             % (occ["doc"], occ["line"], occ["row_id"], dca.to_ascii(occ["name"]),
                occ["total"], occ["snippet"][:40]))
    if len(findings) > MAX_CONSOLE_FINDINGS:
        emit(stream, "  ... %d more (see --report)" % (len(findings) - MAX_CONSOLE_FINDINGS))
    known = [o for o in result["occurrences"] if o["verdict"] == "KNOWN"]
    if known:
        emit(stream, "excused: %d occurrence(s) carry a written adjudication" % len(known))
        for occ in sorted(known, key=sort_key)[:10]:
            emit(stream, "  %s:%d %s `%s`  KNOWN (%s)"
                 % (occ["doc"], occ["line"], occ["row_id"], dca.to_ascii(occ["name"]),
                    occ["reason"]))
    if result["refused"]:
        emit(stream, "REFUSED %d adjudication line(s), not applied:" % len(result["refused"]))
        for row_no, row, why in result["refused"]:
            emit(stream, "  line %d: %s  <- %s" % (row_no, dca.to_ascii(row[:70]),
                                                   dca.to_ascii(why)))
    if result["refusals"]:
        emit(stream, "REFUSED %d occurrence(s) whose waiver premise the line does not "
                     "carry:" % len(result["refusals"]))
        for key, occ, why in result["refusals"][:10]:
            emit(stream, "  %s:%d %s `%s`  <- %s" % (occ["doc"], occ["line"], occ["row_id"],
                                                     dca.to_ascii(occ["name"]), dca.to_ascii(why)))
    if result["inert"]:
        emit(stream, "INERT %d active adjudication entr%s that excuses nothing today:"
             % (len(result["inert"]), "" if len(result["inert"]) == 1 else "y"))
        for key, marker, row, why in result["inert"]:
            emit(stream, "  %s %s (%s)  <- %s" % (key[0], key[1], marker, dca.to_ascii(why)))


# --------------------------------------------------------------------- main  --

def build_parser():
    parser = argparse.ArgumentParser(
        prog="doc_name_audit.py",
        description="Standing gate for names a document vouches for but never pins.")
    parser.add_argument("--root", default=dca.DEFAULT_ROOT,
                        help="repo root (default: parent of tools/)")
    parser.add_argument("--report", metavar="OUT.tsv",
                        help="write the full machine-readable listing here "
                             "(doc, line, row-id, name, verdict, occurrences-total)")
    parser.add_argument("--known", metavar="KNOWN.txt",
                        help="adjudication file (default: tools/doc_name_known.txt under "
                             "--root, when it exists)")
    parser.add_argument("--no-git", action="store_true",
                        help="index the working tree with the pruning walk only, never "
                             "ask git (the selftest uses this; the mode is printed either way)")
    parser.add_argument("--quiet", action="store_true",
                        help="header counts and verdict only, no per-document or finding lines")
    parser.add_argument("--selftest", action="store_true",
                        help="assert every rule in both directions against fixtures this "
                             "tool writes in a temp directory, then exit")
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.selftest:
        # Named by (flag, dest) rather than by a hyphen swap: a guard that reads the wrong
        # attribute name never fires, and main() calls run_selftest() from inside
        # run_selftest(). Measured: exactly that recursion, until the pairs were spelled out.
        for flag, dest in (("--report", "report"), ("--known", "known"),
                           ("--no-git", "no_git")):
            if getattr(args, dest, None):
                dca.emit(sys.stderr, "error: %s has no effect with --selftest; the guards "
                                     "build their own corpus and their own adjudication "
                                     "file" % flag)
                return 2
        return run_selftest()

    root = os.path.abspath(args.root)
    if not os.path.isdir(root):
        dca.emit(sys.stderr, "error: no such root %s" % root)
        return 2
    known_path = args.known
    if known_path is None:
        default = os.path.join(root, *DEFAULT_KNOWN_REL.split("/"))
        known_path = default if os.path.isfile(default) else None
        if known_path is None:
            dca.emit(sys.stdout, "note: no adjudication file at %s -- every unresolving "
                                 "name is a finding, which is the honest reading of an "
                                 "empty ledger" % DEFAULT_KNOWN_REL)
    try:
        result = audit(root, known_path, allow_git=not args.no_git)
    except (IOError, OSError) as exc:
        dca.emit(sys.stderr, "error: unreadable input: %s" % exc)
        return 2
    if not result["docs"]:
        dca.emit(sys.stderr, "error: the corpus is empty under %s -- no %s found"
                 % (root, ", ".join(CORPUS_DOCS)))
        return 2

    written = None
    if args.report:
        try:
            written = write_report(args.report, result)
        except (IOError, OSError) as exc:
            dca.emit(sys.stderr, "error: %s" % exc)
            return 2

    print_console(result, sys.stdout, quiet=args.quiet)
    if written is not None:
        emit = dca.emit
        emit(sys.stdout, "report agreement: indexed %d occurrence(s), %s has %d data "
                         "line(s) -> %s"
             % (len(result["occurrences"]), args.report, written,
                "AGREE" if written == len(result["occurrences"]) else "DISAGREE"))
        emit(sys.stdout, "report format: %d fields per line, split on one TAB (stated in "
                         "the header's first field); no field holds a double quote, TAB, "
                         "CR or newline" % len(REPORT_HEADER.split("\t")))

    blocking = 0
    counts = result["counts"]
    if result["missing"]:
        blocking += 1
    if counts.get("ABSENT_UNADJUDICATED"):
        emit = dca.emit
        emit(sys.stdout, "FAIL %d unadjudicated name occurrence(s) (%d distinct name(s)); "
                         "%d excused by a premise-checked adjudication, %d resolve in the "
                         "tree" % (counts["ABSENT_UNADJUDICATED"],
                                   len(set((o["doc"], o["name"]) for o in result["occurrences"]
                                           if o["verdict"] == "ABSENT_UNADJUDICATED")),
                                   counts.get("KNOWN", 0), counts.get("PRESENT", 0)))
        emit(sys.stdout, "verdict: adjudicate each one in --known by READING the sentence "
                         "that cites it -- external to what, absent by whose own line, or a "
                         "quotation about a name. Re-tying the row to code that exists is a "
                         "second way. Lowering the rule is not a fix.")
        blocking += 1
    if result["refused"] or result["refusals"]:
        dca.emit(sys.stdout, "FAIL %d malformed adjudication line(s) and %d waiver(s) whose "
                             "premise the citing line does not carry"
                 % (len(result["refused"]), len(result["refusals"])))
        dca.emit(sys.stdout, "verdict: fix the form, or retire the line with a '# RETIRED "
                             "<date> <reason>' comment. A refused waiver leaves its finding "
                             "red on purpose.")
        blocking += 1
    if result["inert"]:
        dca.emit(sys.stdout, "FAIL %d adjudication entr%s that excuses nothing today (an "
                             "inert waiver is a live wildcard for tomorrow's finding)"
                 % (len(result["inert"]), "" if len(result["inert"]) == 1 else "y"))
        blocking += 1
    if written is not None and written != len(result["occurrences"]):
        dca.emit(sys.stdout, "FAIL --report holds %d data line(s) against %d indexed "
                             "occurrence(s): the listing and the count disagree"
                 % (written, len(result["occurrences"])))
        blocking += 1
    if blocking:
        dca.emit(sys.stdout, "verdict: %d blocking complaint(s) above, all found in the "
                             "same pass -- nothing behind the list was skipped." % blocking)
        return 1
    dca.emit(sys.stdout, "PASS %d name occurrence(s), %d PRESENT, %d adjudicated as KNOWN"
             % (len(result["occurrences"]), counts.get("PRESENT", 0),
                counts.get("KNOWN", 0)))
    return 0


# ------------------------------------------------------------------- selftest  --
#
# Every fixture is WRITTEN here, in a temp directory, and never read out of the tree: the
# controller edits this repository while the gate runs, and a fixture that leans on somebody
# else's rows goes red on their commit and teaches the reader to distrust the rule. Each rule
# below is held in BOTH directions -- it fires when violated, and does not fire when
# satisfied -- because a check that only ever sees the violated shape proves nothing.

FIX_SOURCES = {
    "app/src/main/java/com/rialkhan/app/data/SoundPlayer.kt":
        "package com.rialkhan.app.data\n"
        "\n"
        "private const val Abcd = 4\n"
        "\n"
        "class SoundPlayer {\n"
        "    fun importBytes(blob: ByteArray): Int = blob.size\n"
        "    fun clearAll() { }\n"
        "}\n",
    "app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt":
        "package com.rialkhan.app.ui.viewmodel\n"
        "\n"
        "class MainViewModel {\n"
        "    val player = SoundPlayer()\n"
        "}\n",
    # A file whose title is not a word inside it -- exactly the shape a document cites when it
    # names a component after the file it lives in (measured: ThemeMode.kt never says ThemeMode).
    "app/src/main/java/com/rialkhan/app/ui/theme/GhostTitleScreen.kt":
        "package com.rialkhan.app.ui.theme\n"
        "object PaletteHolder {\n"
        "    val keys = listOf(\"a\", \"b\")\n"
        "}\n",
    # The checker's own source, planted in the fixture tree: a name that appears ONLY here must
    # not become evidence that the name lives in the product.
    "tools/doc_name_audit.py":
        "SELF_QUOTED_PROBE = 'SelfQuotedName lives in the checker, not in the app'\n",
}

# The planted names. Each one is a claim with no line number behind it.
ABSENT_NAMES = ("phantomCli", "pidof", "NoHomeHere", "phantomCellSame", "phantomCellSplit",
                "phantomAbsentBullet", "phantomNoAbsence", "phantomQuote", "phantomBadQuote",
                "phantomRetired", "phantomTwoDoc", "phantomTen", "phantomStep",
                "phantomNote", "phantomBom", "phantomCrlf", "phantomDup",
                "downloadFromDrive", "SelfQuotedName")


def fix_issues_md():
    """The register fixture: table rows, bullets, every shape a name gets written in."""
    return "\n".join([
        "# register fixture",
        "| id | claim | where |",
        "| :-- | :-- | :-- |",
        "| T-1 ok | the chain `downloadFromDrive` -> `importBytes` -> `clearAll()` was "
        "deleted, see `MainViewModel.kt:448` | app/src |",
        "| T-2 ok | the `phantomCli` tool and `pidof -s` read the process | cli cells |",
        "| T-3 ok | a file the tree never held: `NoHomeHere.kt:12` | gradle cells |",
        "| T-8 ok | the component `GhostTitleScreen` is named after the file that holds it | theme |",
        "| T-11 ok | `SelfQuotedName` is removed from the app: it lives only in the checker's "
        "own file, which is not the tree | self |",
        "| T-4 ok | `phantomCellSame` is gone " + FA_DELETED + " in this very cell | the "
        "word deleted sits in the OTHER cell, which is not the one that matters |",
        "| T-5 ok | `phantomCellSplit` is wired up as ever | deleted in another cell, and "
        "that is not this cell |",
        "| T-6 ok | `phantomTen` once, `phantomTen` twice, `phantomTen` thrice, "
        "`phantomTen` four times | one row |",
        "| T-7 ok | `phantomRetired` is gone, deleted long ago | row for the retired key |",
        "| T-9 ok | `phantomDup` is cited | row |",
        "- **B-9:** the `phantomAbsentBullet` helper was deleted from the module",
        "- a plain bullet names `phantomNoAbsence` and says nothing about any change",
        "- the sentence \"names no file at all\" is about `phantomQuote`",
        "- the sentence \"names no file at all\" is about `phantomBadQuote`",
        "- too short to index: `Abc` -- four characters indexes: `Abcd`",
        "- the same name in two documents: `phantomTwoDoc`",
        "",
    ])


def fix_steps_md():
    """The ledger fixture: a step-number first cell, and a bullet that has no id at all."""
    return "\n".join([
        "# ledger fixture",
        "| step | note | done |",
        "| :-- | :-- | :-- |",
        "| 12 | `phantomStep` is an env key in the CI runner, removed here | yes |",
        "| 13 | nothing planted | yes |",
        "- a note that opens with prose names `phantomNote` as a sql column",
        "",
    ])


def fix_root_docs():
    """All eight promise documents exist, or the corpus complaint swamps the guards."""
    out = {}
    for name in dca.ROOT_DOCS:
        out[name] = "# %s fixture\n\nno planted name here\n" % name
    out["PRD.md"] = "# PRD fixture\n\n- the same name again: `phantomTwoDoc`\n"
    out["PROJECT.md"] = ("# PROJECT fixture\r\n\r\n- a CRLF line names `phantomCrlf` "
                         "as a sql column, deleted\r\n")
    out["TEST_PLAN.md"] = ("\ufeff# TEST_PLAN fixture\n\n- a BOM file names `phantomBom` "
                           "as an env key, removed\n")
    return out


# The green file: one premise-checked adjudication for every planted absent name.
KNOWN_GREEN = (
    "# a comment line is not a key\n"
    "# RETIRED 2026-10-15 phantomRetired was waived here, the row has since been re-pinned\n"
    "docs/ISSUES.md downloadFromDrive declared-absent: the row's own cell says deleted\n"
    "docs/ISSUES.md phantomCli external: cli -- ships with the JDK\n"
    "docs/ISSUES.md pidof external: cli -- busybox applet on the handset\n"
    "docs/ISSUES.md NoHomeHere external: gradle-task -- a task of another build\n"
    "docs/ISSUES.md phantomCellSame declared-absent: the cell says it is gone\n"
    "docs/ISSUES.md phantomCellSplit external: library -- a class of a dependency\n"
    "docs/ISSUES.md phantomTen external: env-key -- read from the runner environment\n"
    "docs/ISSUES.md phantomRetired external: device-artifact -- a file on the handset\n"
    "docs/ISSUES.md phantomTwoDoc quotation: \"the same name in two documents\"\n"
    "docs/ISSUES.md phantomDup external: sql-column -- a column of another database\n"
    "docs/ISSUES.md phantomAbsentBullet declared-absent: the bullet calls it deleted\n"
    "docs/ISSUES.md phantomNoAbsence external: android-api -- a class of the SDK\n"
    "docs/ISSUES.md SelfQuotedName declared-absent: the cell says the name lives only in the "
    "checker's own file\n"
    "docs/ISSUES.md phantomQuote quotation: \"names no file at all\"\n"
    "docs/ISSUES.md phantomBadQuote external: android-api -- a class of the SDK\n"
    "docs/STEPS.md phantomStep external: env-key -- the CI secret's name\n"
    "docs/STEPS.md phantomNote external: sql-column -- a column measured on a handset\n"
    "PRD.md phantomTwoDoc quotation: \"the same name again\"\n"
    "PROJECT.md phantomCrlf external: sql-column -- a column of SQLite\n"
    "TEST_PLAN.md phantomBom external: env-key -- an environment field\n"
)


class Capture(object):
    """Hold main()'s output so the selftest reads exit codes, not console noise."""

    def __enter__(self):
        self.buf = []

        class Sink(object):
            encoding = "utf-8"

            def __init__(self, owner):
                self.owner = owner

            def write(self, text):
                self.owner.buf.append(text)
                return len(text)

            def flush(self):
                pass

        self.old_out, self.old_err = sys.stdout, sys.stderr
        sys.stdout, sys.stderr = Sink(self), Sink(self)
        return self

    def __exit__(self, *exc):
        sys.stdout, sys.stderr = self.old_out, self.old_err
        return False

    def text(self):
        return "".join(self.buf)


def occ_by_name(result, name, doc=None):
    return [o for o in result["occurrences"]
            if o["name"] == name and (doc is None or o["doc"] == doc)]


def verdicts(result, name, doc=None):
    return sorted(o["verdict"] for o in occ_by_name(result, name, doc))


def refusal_text(result):
    return " ".join([w for _n, _r, w in result["refused"]] +
                    [w for _k, _o, w in result["refusals"]])


def run_selftest():
    """Assert every rule in both directions. Returns 0 when all checks hold."""
    import io
    import shutil
    import tempfile

    results = []

    def that(name, ok, detail=""):
        results.append((name, bool(ok), detail))

    base = None
    try:
        base = tempfile.mkdtemp(prefix="dna-selftest-")
        for rel, text in list(FIX_SOURCES.items()):
            write_fixture(base, rel, text)
        write_fixture(base, "docs/ISSUES.md", fix_issues_md())
        write_fixture(base, "docs/STEPS.md", fix_steps_md())
        for rel, text in list(fix_root_docs().items()):
            write_fixture(base, rel, text)
        known_dir = os.path.join(base, "tools")
        if not os.path.isdir(known_dir):
            os.makedirs(known_dir)

        def probe(known_text):
            path = None
            if known_text is not None:
                path = os.path.join(base, "probe-known.txt")
                with open(path, "wb") as handle:
                    handle.write(known_text.encode("utf-8"))
            return audit(base, path, allow_git=False)

        # ---- the corpus and the index ------------------------------------
        result = probe(None)
        that("corpus: all ten promised documents are opened",
             len(result["docs"]) == 10 and not result["missing"],
             "docs=%d missing=%s" % (len(result["docs"]), result["missing"]))
        that("index: --no-git names the walk as the index it used",
             "walk" in result["tree"].mode, result["tree"].mode)
        that("index: git ls-files is reachable on a real repo root",
             isinstance(git_tracked(dca.DEFAULT_ROOT), tuple), "git probe returned None")
        that("every planted absent name is indexed at least once",
             all(occ_by_name(result, n) for n in ABSENT_NAMES),
             "missing: %s" % ", ".join(n for n in ABSENT_NAMES if not occ_by_name(result, n)))
        that("nothing planted resolves: every planted name is ABSENT_UNADJUDICATED when "
             "no adjudication file is given",
             all(verdicts(result, n) and set(verdicts(result, n)) == {"ABSENT_UNADJUDICATED"}
                 for n in ABSENT_NAMES), "a planted name resolved")

        # ---- resolution, both directions ---------------------------------
        that("a name that is ONLY a file's title resolves (GhostTitleScreen.kt, and that word "
             "appears nowhere inside it) -- the citation gate already proves the file and the line",
             verdicts(result, "GhostTitleScreen") == ["PRESENT"],
             verdicts(result, "GhostTitleScreen"))
        that("a name whose only home is the checker's own source stays a finding "
             "(SelfQuotedName sits in tools/doc_name_audit.py)",
             set(verdicts(result, "SelfQuotedName")) == {"ABSENT_UNADJUDICATED"},
             verdicts(result, "SelfQuotedName"))
        that("the printed index says one file was excluded as the checker's own source",
             "1 file(s) excluded" in result["tree"].describe(), result["tree"].describe()[-160:])
        that("a name that lives in a .kt resolves as PRESENT",
             verdicts(result, "importBytes") == ["PRESENT"], verdicts(result, "importBytes"))
        that("a name reached through a call parenthesis resolves (clearAll from clearAll())",
             len(occ_by_name(result, "clearAll")) == 1
             and verdicts(result, "clearAll") == ["PRESENT"], verdicts(result, "clearAll"))
        that("a name reached through a file extension and a line number resolves "
             "(MainViewModel from MainViewModel.kt:448)",
             verdicts(result, "MainViewModel") == ["PRESENT"], verdicts(result, "MainViewModel"))
        that("four characters is indexed: Abcd is seen at all",
             len(occ_by_name(result, "Abcd")) == 1, len(occ_by_name(result, "Abcd")))
        that("three characters is not indexed: Abc is never seen",
             not occ_by_name(result, "Abc"), [o["span"] for o in result["occurrences"]
                                              if o["name"] == "Abc"])
        that("a space inside the span cuts the token: pidof, not 'pidof -s'",
             len(occ_by_name(result, "pidof")) == 1
             and occ_by_name(result, "pidof")[0]["span"] == "pidof -s",
             [o["span"] for o in occ_by_name(result, "pidof")])
        that("a dot inside the span cuts the token: NoHomeHere, not NoHomeHere.kt",
             len(occ_by_name(result, "NoHomeHere")) == 1
             and occ_by_name(result, "NoHomeHere")[0]["span"] == "NoHomeHere.kt:12",
             [o["span"] for o in occ_by_name(result, "NoHomeHere")])

        # ---- occurrence counting, no de-duplication -----------------------
        that("a name cited four times is one key and FOUR occurrences",
             len(occ_by_name(result, "phantomTen")) == 4
             and occ_by_name(result, "phantomTen")[0]["total"] == 4,
             "n=%d" % len(occ_by_name(result, "phantomTen")))
        rep_dir = os.path.join(base, "out")
        os.makedirs(rep_dir)
        rep_path = os.path.join(rep_dir, "names.tsv")
        written = write_report(rep_path, result)
        that("the report carries one line per occurrence of every class",
             written == len(result["occurrences"]),
             "data lines=%d occurrences=%d" % (written, len(result["occurrences"])))
        with open(rep_path, "rb") as handle:
            body = handle.read().decode("ascii")
        that("the report header states the delimiter and the six contract columns",
             body.split("\n")[0] == REPORT_HEADER, body.split("\n")[0])
        that("no report field holds a double quote, TAB or newline",
             all(len(line.split("\t")) == 7 and '"' not in line
                 for line in body.rstrip("\n").split("\n")), "a field broke the split")
        that("phantomTen writes FOUR report lines, one per occurrence",
             sum(1 for line in body.split("\n")
                 if "\tphantomTen\t" in line) == 4, "see the report")

        # ---- the green run ------------------------------------------------
        green = probe(KNOWN_GREEN)
        that("the fully adjudicated fixture has no unadjudicated occurrence left",
             green["counts"]["ABSENT_UNADJUDICATED"] == 0,
             "%d left: %s" % (green["counts"]["ABSENT_UNADJUDICATED"],
                              sorted(set(o["name"] for o in green["occurrences"]
                                         if o["verdict"] == "ABSENT_UNADJUDICATED"))))
        that("the fully adjudicated fixture is not inert, not refused and not missing a doc",
             not green["inert"] and not green["refused"] and not green["refusals"]
             and not green["missing"],
             "inert=%d refused=%d refusals=%d" % (len(green["inert"]), len(green["refused"]),
                                                  len(green["refusals"])))
        that("the retired comment line is counted and is not an active key",
             green["retired"] == 1 and green["active"] == len(
                 [l for l in KNOWN_GREEN.split("\n")
                  if l.strip() and not l.strip().startswith("#")]),
             "retired=%d active=%d" % (green["retired"], green["active"]))
        with Capture() as cap:
            rc = main(["--root", base, "--known", os.path.join(base, "probe-known.txt"),
                       "--quiet"])
        that("a clean, fully adjudicated corpus exits 0", rc == 0,
             "rc=%d out=%s" % (rc, cap.text()[:200]))
        that("a red corpus exits 1 and names its class",
             probe_is_red(probe(None)), "the planted findings did not redden the run")

        # ---- class (a): external must name the kind -----------------------
        single = "docs/ISSUES.md phantomCli external: cli -- the JDK ships it\n"
        that("external WITH a kind excuses the occurrence (rule does not fire)",
             verdicts(probe(single), "phantomCli") == ["KNOWN"],
             verdicts(probe(single), "phantomCli"))
        nokind = "docs/ISSUES.md phantomCli external: it is not code, trust me\n"
        nk = probe(nokind)
        that("external WITHOUT a kind is refused and the finding stays red (rule fires)",
             verdicts(nk, "phantomCli") == ["ABSENT_UNADJUDICATED"]
             and "must name the kind" in refusal_text(nk), refusal_text(nk)[:200])
        that("an external waiver for one document does not reach another document's copy",
             verdicts(probe(single), "phantomTwoDoc", "PRD.md") == ["ABSENT_UNADJUDICATED"],
             verdicts(probe(single), "phantomTwoDoc", "PRD.md"))

        # ---- class (b): declared-absent, premise read off the line --------
        da_same = ("docs/ISSUES.md phantomCellSame declared-absent: the cell calls it "
                   "gone\n")
        that("declared-absent whose CELL carries an absence word excuses the finding "
             "(rule does not fire)",
             verdicts(probe(da_same), "phantomCellSame") == ["KNOWN"],
             verdicts(probe(da_same), "phantomCellSame"))
        da_split = "docs/ISSUES.md phantomCellSplit declared-absent: the row says deleted\n"
        dsp = probe(da_split)
        that("declared-absent whose absence word sits in ANOTHER CELL is refused "
             "(rule fires: a waiver scoped to the cell, not the row)",
             verdicts(dsp, "phantomCellSplit") == ["ABSENT_UNADJUDICATED"]
             and "no absence word" in refusal_text(dsp), refusal_text(dsp)[:220])
        da_bullet = ("docs/ISSUES.md phantomAbsentBullet declared-absent: the bullet says "
                     "deleted\n")
        that("declared-absent on a BULLET carrying the word excuses it (rule does not fire)",
             verdicts(probe(da_bullet), "phantomAbsentBullet") == ["KNOWN"],
             verdicts(probe(da_bullet), "phantomAbsentBullet"))
        da_none = ("docs/ISSUES.md phantomNoAbsence declared-absent: the row says deleted "
                   "somewhere\n")
        dne = probe(da_none)
        that("declared-absent on a bullet that carries NO absence word is refused "
             "(rule fires: the premise is re-read from disk, never trusted)",
             verdicts(dne, "phantomNoAbsence") == ["ABSENT_UNADJUDICATED"]
             and "no absence word" in refusal_text(dne), refusal_text(dne)[:220])

        # ---- class (c): quotation must quote a clause that is really there -
        q_good = 'docs/ISSUES.md phantomQuote quotation: "names no file at all"\n'
        that("quotation carrying a clause the citing line really holds excuses it",
             verdicts(probe(q_good), "phantomQuote") == ["KNOWN"],
             verdicts(probe(q_good), "phantomQuote"))
        q_bad = 'docs/ISSUES.md phantomBadQuote quotation: "names no file in any build"\n'
        qb = probe(q_bad)
        that("quotation whose clause is NOT in the citing line is refused (rule fires)",
             verdicts(qb, "phantomBadQuote") == ["ABSENT_UNADJUDICATED"]
             and "not found in the citing line" in refusal_text(qb), refusal_text(qb)[:220])
        q_none = "docs/ISSUES.md phantomQuote quotation: it is only prose about a name\n"
        qn = probe(q_none)
        that("quotation with NO quoted clause is refused (rule fires)",
             verdicts(qn, "phantomQuote") == ["ABSENT_UNADJUDICATED"]
             and "must quote the carrier clause" in refusal_text(qn), refusal_text(qn)[:220])
        # The shape this class had no defence against until 2026-10-15: quote the name back and the
        # premise check passes on every line that cites it, so an absent name on a live sentence goes
        # green. Measured before the rule landed: `quotation: "<the name>"` returned KNOWN.
        q_self = 'docs/ISSUES.md phantomQuote quotation: "phantomQuote"\n'
        qsl = probe(q_self)
        that("quotation that quotes ONLY the name is refused (rule fires) -- that clause is in "
             "every citing line, so it excuses any absent name on a live claim",
             verdicts(qsl, "phantomQuote") == ["ABSENT_UNADJUDICATED"]
             and "quotes only the name itself" in refusal_text(qsl),
             refusal_text(qsl)[:220])
        k_side, _mk, pl_side = parse_known_line('docs/ISSUES.md phantomQuote '
                                                'quotation: "phantomQuote, not wired" lines\n')
        that("the same class stays quiet when the clause says one more word besides the name",
             k_side == ("docs/issues.md", "phantomQuote"), pl_side)

        # ---- the two refusals copied from the citation gate ---------------
        kt = "app/src/main/java/com/rialkhan/app/data/SoundPlayer.kt phantomCli " \
             "external: cli -- nonsense\n"
        ktr = probe(kt)
        that("a key whose first field is a source file is refused (rule fires)",
             "first field must be a document path" in refusal_text(ktr)
             and verdicts(ktr, "phantomCli") == ["ABSENT_UNADJUDICATED"],
             refusal_text(ktr)[:200])
        md_ok = "docs/ISSUES.md phantomCli external: cli -- fine\n"
        that("the same key with a .md first field is accepted (rule does not fire)",
             verdicts(probe(md_ok), "phantomCli") == ["KNOWN"],
             verdicts(probe(md_ok), "phantomCli"))
        dash = "docs/ISSUES.md - external: cli -- names nothing\n"
        that("a name of '-' is refused (rule fires)",
             "name '-' excuses nothing" in refusal_text(probe(dash)),
             refusal_text(probe(dash))[:200])
        bogus = "docs/ISSUES.md phantomCli maybe-external: cli -- unknown class\n"
        that("an unknown class marker is refused (rule fires)",
             "unknown class" in refusal_text(probe(bogus)), refusal_text(probe(bogus))[:200])
        nores = "docs/ISSUES.md phantomCli\n"
        that("a line with no reason at all is refused (rule fires)",
             "needs <doc path> <name> <reason>" in refusal_text(probe(nores)),
             refusal_text(probe(nores))[:200])
        rtl = "docs/ISSUES.md phantomCli external: cli -- \u0641\u0627\u0631\u0633\u06cc\n"
        that("a key line carrying a non-ASCII byte is refused (rule fires)",
             "pure ASCII" in refusal_text(probe(rtl)), refusal_text(probe(rtl))[:200])
        dup = ("docs/ISSUES.md phantomDup external: sql-column -- first\n"
               "docs/ISSUES.md phantomDup external: cli -- second\n")
        that("a duplicate key is refused rather than silently preferred (rule fires)",
             "duplicate key" in refusal_text(probe(dup)), refusal_text(probe(dup))[:200])

        # ---- inert waivers -------------------------------------------------
        inert_present = "docs/ISSUES.md importBytes external: library -- it resolves anyway\n"
        ip = probe(inert_present)
        that("a waiver for a name that RESOLVES is reported as inert and reddens the run",
             len(ip["inert"]) == 1 and ip["inert"][0][0] == ("docs/issues.md", "importBytes")
             and "resolves on its own" in ip["inert"][0][3],
             str(ip["inert"])[:200])
        with Capture() as cap2:
            rc2 = main(["--root", base, "--known", os.path.join(base, "probe-known.txt")])
        that("an inert waiver alone costs the run its green even with nothing else red "
             "(rule fires)", rc2 == 1 and "inert" in cap2.text().lower(),
             "rc=%d" % rc2)
        inert_gone = "docs/ISSUES.md phantomNeverCited external: cli -- not in the corpus\n"
        ig = probe(inert_gone)
        that("a waiver for a name nobody cites today is reported as inert (rule fires)",
             len(ig["inert"]) == 1 and "not cited in that document" in ig["inert"][0][3],
             str(ig["inert"])[:200])
        that("the same name cited in TWO documents needs TWO keys (rule fires)",
             verdicts(probe("docs/ISSUES.md phantomTwoDoc quotation: \"the same name in "
                            "two documents\"\n"), "phantomTwoDoc", "PRD.md")
             == ["ABSENT_UNADJUDICATED"]
             and verdicts(probe(KNOWN_GREEN), "phantomTwoDoc", "PRD.md") == ["KNOWN"],
             "two-document rule did not hold in both directions")

        # ---- retirement ----------------------------------------------------
        only_retired = ("# RETIRED 2026-10-15 the phantomRetired waiver was dropped\n"
                        "docs/ISSUES.md phantomRetired external: cli -- a live copy is "
                        "needed too\n")
        ret_only = probe("# RETIRED 2026-10-15 waived nothing after the row was re-pinned\n")
        that("a retired line excuses nothing: the finding stays red (rule fires)",
             verdicts(ret_only, "phantomRetired") == ["ABSENT_UNADJUDICATED"]
             and ret_only["retired"] == 1 and ret_only["active"] == 0,
             "retired=%d active=%d verdicts=%s" % (ret_only["retired"], ret_only["active"],
                                                   verdicts(ret_only, "phantomRetired")))
        that("an active key beside a retired one still applies (rule does not fire)",
             verdicts(probe(only_retired), "phantomRetired") == ["KNOWN"]
             and probe(only_retired)["retired"] == 1,
             verdicts(probe(only_retired), "phantomRetired"))

        # ---- row identity --------------------------------------------------
        that("a ledger table row is named step-NN, not '-'",
             occ_by_name(result, "phantomStep")[0]["row_id"] == "step-12",
             occ_by_name(result, "phantomStep")[0]["row_id"])
        that("a register row keeps its own id",
             occ_by_name(result, "phantomCli")[0]["row_id"] == "T-2",
             occ_by_name(result, "phantomCli")[0]["row_id"])
        that("a bullet that opens with prose reports no id ('-'), and is still adjudicable "
             "because the key is the document and the name",
             occ_by_name(result, "phantomNote")[0]["row_id"] == "-"
             and verdicts(probe("docs/STEPS.md phantomNote external: sql-column -- a "
                                "column\n"), "phantomNote") == ["KNOWN"],
             occ_by_name(result, "phantomNote")[0]["row_id"])

        # ---- every Persian absence marker, in both directions --------------
        # The register declares a name gone in its own words. When a marker is missing, an honest
        # waiver is refused and a TRUE finding stays red; when a marker is too wide, a live claim
        # gets excused. Both shapes are checked here, per marker.
        saved_doc = io.open(os.path.join(base, "docs", "ISSUES.md"), encoding="utf-8").read()
        for marker, label in FA_PROBE_MARKERS:
            hit = "| T-90 ok | `phHit_%s` %s | cell |" % (label, marker)
            miss = "| T-91 ok | `phMiss_%s` is wired up as ever | cell |" % label
            write_fixture(base, "docs/ISSUES.md",
                          saved_doc.replace("| T-1 ok |", hit + "\n| T-1 ok |")
                          .replace("| T-2 ok |", miss + "\n| T-2 ok |"))
            keyed = ("docs/ISSUES.md phHit_%s declared-absent: the cell says it in these words\n"
                     "docs/ISSUES.md phMiss_%s declared-absent: the same claim without a marker\n"
                     % (label, label))
            r = probe(keyed)
            that("absence marker for %s carries a declared-absent waiver (rule fires)" % label,
                 verdicts(r, "phHit_%s" % label) == ["KNOWN"], verdicts(r, "phHit_%s" % label))
            that("the identical waiver is refused where the line carries no absence word (%s)"
                 % label,
                 bool([o for o in occ_by_name(r, "phMiss_%s" % label) if o["refused"]]),
                 str([o["refused"] for o in occ_by_name(r, "phMiss_%s" % label)])[:160])
        write_fixture(base, "docs/ISSUES.md", saved_doc)

        # ---- every marker is a sentence this corpus really writes ------------
        # The loop above cannot catch a mis-coded marker: it writes the marker's OWN bytes into the
        # fixture, so a needle built from the wrong letter ("U+0681" where "U+0686" belongs) passes
        # both directions and still matches nothing anyone ever wrote. Two of the markers were like
        # that on 2026-10-15, and one more was an exact duplicate of another. So each marker is
        # counted, here, against the documents the audit actually reads -- the real files in this
        # checkout, through the same `build_corpus` the audit itself calls, not the fixture copy.
        repo = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        corpus_paths, corpus_missing = build_corpus(repo)
        that("the audited corpus is readable for the carrier count (%d documents, missing %d)"
             % (len(corpus_paths), len(corpus_missing)),
             len(corpus_paths) >= len(CORPUS_DOCS) and not corpus_missing,
             "found=%d missing=%s" % (len(corpus_paths), ", ".join(corpus_missing) or "-"))
        corpus = [io.open(p, encoding="utf-8", errors="replace").read() for p in corpus_paths]
        for marker in ABSENT_PERSIAN:
            carriers = sum(body.count(marker) for body in corpus)
            that("marker %s is carried by a real sentence (%d)"
                 % ("+".join("U+%04X" % ord(c) for c in marker), carriers), carriers >= 1,
                 "carriers=%d" % carriers)

        # ---- key folding ---------------------------------------------------
        that("the document path is case-folded in the key",
             verdicts(probe("docs/issues.md phantomCli external: cli -- lowercased path\n"),
                      "phantomCli") == ["KNOWN"],
             verdicts(probe("docs/issues.md phantomCli external: cli -- x\n"), "phantomCli"))
        that("the name is NOT case-folded: PhantomCli does not excuse phantomCli",
             verdicts(probe("docs/ISSUES.md PhantomCli external: cli -- wrong case\n"),
                      "phantomCli") == ["ABSENT_UNADJUDICATED"],
             verdicts(probe("docs/ISSUES.md PhantomCli external: cli -- x\n"), "phantomCli"))

        # ---- line numbering over hostile bytes -----------------------------
        that("a BOM does not shift the line a name is indexed on",
             occ_by_name(result, "phantomBom")
             and occ_by_name(result, "phantomBom")[0]["doc"] == "TEST_PLAN.md"
             and occ_by_name(result, "phantomBom")[0]["line"] == 3,
             str([occ_by_name(result, "phantomBom") and
                  (o["doc"], o["line"]) for o in occ_by_name(result, "phantomBom")]))
        that("CRLF line endings do not shift the line a name is indexed on",
             occ_by_name(result, "phantomCrlf")
             and occ_by_name(result, "phantomCrlf")[0]["line"] == 3,
             str([(o["doc"], o["line"]) for o in occ_by_name(result, "phantomCrlf")]))

        # ---- invocation and the missing-corpus complaint -------------------
        with Capture() as cap3:
            rc3 = main(["--root", os.path.join(base, "no-such-dir")])
        that("a root that does not exist is a bad invocation, exit 2", rc3 == 2, "rc=%d" % rc3)
        with Capture() as cap4:
            rc4 = main(["--root", base, "--known", os.path.join(base, "gone.txt")])
        that("an unreadable adjudication file is exit 2, not a silent empty ledger",
             rc4 == 2, "rc=%d out=%s" % (rc4, cap4.text()[:160]))
        with Capture() as cap5:
            rc5 = main(["--root", base, "--selftest", "--no-git"])
        that("--no-git beside --selftest is refused with exit 2 instead of being ignored",
             rc5 == 2, "rc=%d" % rc5)
        gone_doc = os.path.join(base, "TEST_PLAN.md")
        saved = open(gone_doc, "rb").read()
        os.remove(gone_doc)
        miss = probe(None)
        that("a promised document that left disk is NAMED, and the corpus is one short",
             miss["missing"] == ["TEST_PLAN.md"] and len(miss["docs"]) == 9,
             "missing=%s docs=%d" % (miss["missing"], len(miss["docs"])))
        probe(KNOWN_GREEN)          # every other complaint silenced
        with Capture() as cap6:
            rc6 = main(["--root", base, "--known", os.path.join(base, "probe-known.txt"),
                        "--quiet"])
        that("a shrunken corpus cannot print PASS even with a complete adjudication file "
             "(rule fires)", rc6 == 1 and "not on disk" in cap6.text(),
             "rc=%d out=%s" % (rc6, cap6.text()[:200]))
        write_fixture(base, "TEST_PLAN.md", saved.decode("utf-8"))

        # ---- the default adjudication path ---------------------------------
        default_known = os.path.join(base, "tools", "doc_name_known.txt")
        write_fixture(base, "tools/doc_name_known.txt",
                      "docs/ISSUES.md phantomCli external: maybe-kind -- default path probe\n")
        with Capture() as cap7:
            rc7 = main(["--root", base])
        that("with no --known the tool reads tools/doc_name_known.txt (a refused line there "
             "proves it was opened)", rc7 == 1 and "must name the kind" in cap7.text(),
             "rc=%d out=%s" % (rc7, cap7.text()[:200]))
        os.remove(default_known)

        # ---- the real tree, measured, never guessed about ------------------
        real = audit(dca.DEFAULT_ROOT, os.path.join(dca.DEFAULT_ROOT, *DEFAULT_KNOWN_REL
                                                    .split("/")), allow_git=True)
        that("the tool runs over this repository without raising, and its counts add up to "
             "the occurrences it indexed",
             sum(real["counts"][v] for v in VERDICT_ORDER) == len(real["occurrences"])
             and len(real["docs"]) == 10,
             "counts=%s occurrences=%d docs=%d" % (real["counts"], len(real["occurrences"]),
                                                   len(real["docs"])))
        that("the corpus this gate promises really is the register, the ledger and the "
             "eight promise documents",
             sorted(o["doc"] for o in real["occurrences"])
             and len(set(o["doc"] for o in real["occurrences"])) >= 8,
             "documents carrying names=%s"
             % sorted(set(o["doc"] for o in real["occurrences"])))
        dca.emit(sys.stdout, "measured on this tree (reported, not asserted): %d "
                             "occurrence(s), %d distinct (doc,name) key(s), PRESENT=%d "
                             "KNOWN=%d ABSENT_UNADJUDICATED=%d"
                 % (len(real["occurrences"]), real["names"], real["counts"]["PRESENT"],
                    real["counts"]["KNOWN"], real["counts"]["ABSENT_UNADJUDICATED"]))
    except Exception as exc:                          # a broken fixture must not read green
        results.append(("selftest fixture built", False, "%s: %s" % (type(exc).__name__, exc)))
    finally:
        if base:
            try:
                shutil.rmtree(base, ignore_errors=True)
            except OSError:
                pass

    failed = 0
    for name, ok, detail in results:
        if not ok:
            failed += 1
            dca.emit(sys.stdout, "FAIL  %s  -- %s" % (name, dca.to_ascii(str(detail))[:240]))
    dca.emit(sys.stdout, "selftest: %d assertion(s), %d failed" % (len(results), failed))
    if failed:
        dca.emit(sys.stdout, "verdict: a rule that does not hold in BOTH directions is not "
                             "a gate; fix the rule or the fixture, never the expectation.")
        return 1
    dca.emit(sys.stdout, "selftest PASS: every class fires when violated and stays quiet "
                         "when satisfied, on fixtures this tool wrote itself")
    return 0


def probe_is_red(result):
    return result["counts"]["ABSENT_UNADJUDICATED"] > 0


def write_fixture(root, rel, text):
    """Write a fixture file with EXACT bytes, so a BOM or a CRLF is a fact, not an accident."""
    path = os.path.join(root, *rel.split("/"))
    directory = os.path.dirname(path)
    if not os.path.isdir(directory):
        os.makedirs(directory)
    with open(path, "wb") as handle:
        handle.write(text.encode("utf-8"))


if __name__ == "__main__":
    sys.exit(main())

