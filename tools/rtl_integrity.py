"""Foreign-script integrity check for Persian/Arabic source and docs.

Edit/Write can inject characters from another script into RTL prose and still report success,
so a green diff is not evidence. This walks the given paths and reports, per line:

  * a Devanagari / Thai / CJK / Kana / Hangul / Cyrillic character (never legal in this repo)
  * Indic-script digits sitting inside an Arabic-script line
  * a Latin letter fused onto an Arabic-script letter with no separator -- an English word dropped
    into the middle of a Persian sentence, which reads as a plausible typo. The Persian plural clitic
    on the end of a Latin identifier is the legal exception, measured as every finding this rule
    produced on the tracked tree; a run that only begins like the clitic still fires.
  * collapsed ZWNJ, seen as two spaces between Persian letters with no ZWNJ left behind
  * an Arabic-only letter form (U+0649 / U+064A / U+0629) welded inside a word that also holds a
    Persian one -- a substituted letter the foreign-script rules cannot see, because the substitution
    stays inside the Persian family's own block
  * a letter-mark from U+0610-U+061A on a line carrying Persian, which is how a collapsed half-space
    shows up: measured 2026-10-13 as U+0617 sitting where ZWNJ + ALEF belongs, alef dropped with it.
    Known limit: the rule needs a Persian marker on the line, so a Persian line built without yeh or
    pe/cheh/zhain/geaf stays quiet; harakat (U+064B-U+0652) are legal and deliberately outside it.
  * the third-person plural copula welded onto its participle with no half-space -- the one shape
    where the four codepoints after the letter have no other reading, so it can be named exactly.
    Measured 2026-10-13: one line in the whole tracked tree carried it, beside two more collapsed
    half-spaces and a kasra sitting where one belongs. Those two are NOT ruled: a wrong harakat and a
    missing half-space inside a plural both look identical to legal prose, and the waw + half-space
    shape that seemed promising fired only on this repository's own house compounds.

Two lessons are encoded in how the ranges below are built, and both came from this tool lying in
the opposite direction -- printing "0 finding(s)" over text that was visibly corrupted:

  * the ranges come from codepoints, because pasting literal endpoints once produced a Devanagari
    class beginning at U+0600, which flagged every Persian file in the repository;
  * the four foreign scripts live inside ONE character class. Writing them as four adjacent classes
    ("[a-b]" "[c-d]" ...) is a *sequence* that demands a Devanagari letter, then a Thai one, then a
    Han one, so it matched nothing real and the foreign-script rule silently never fired.
    ``--selftest`` exists so that regression cannot come back quiet.

This file is deliberately pure ASCII: a checker that has to be read by a human should not depend on
the same rendering that is being audited.

Usage:
    python tools/rtl_integrity.py [path ...]   # scan (default: the whole repo)
    python tools/rtl_integrity.py --selftest   # prove every rule still fires

Exit code 1 = findings (or a failed selftest).
"""

import re
import sys
import unicodedata
from pathlib import Path


def char_class(*pairs):
    """One bracket class from codepoint ranges, built so no foreign literal has to be pasted."""
    return "[" + "".join(chr(lo) + "-" + chr(hi) for lo, hi in pairs) + "]"


FOREIGN = re.compile(char_class(
    (0x0900, 0x097F),  # Devanagari
    (0x0E00, 0x0E7F),  # Thai
    (0x4E00, 0x9FFF),  # CJK unified
    (0x3040, 0x30FF),  # Hiragana + Katakana
    (0xAC00, 0xD7AF),  # Hangul syllables
    # Cyrillic, because it was measured, not guessed: on 2026-10-11 four Cyrillic
    # codepoints sat inside register prose (U+0441 inside a Persian verb, and
    # U+0435 U+0440 U+0442 inside a transliterated English word). Every one of them
    # renders as a Persian letter at reading size, so the text looked clean, and the
    # rules below cannot see it: the letters are inside the Persian family's own shape.
    (0x0400, 0x04FF),  # Cyrillic
))
ARABIC = re.compile(char_class((0x0600, 0x06FF), (0x0750, 0x077F)))
INDIC_DIGITS = re.compile(char_class((0x0966, 0x096F), (0x09E6, 0x09EF)))
ARABIC_LETTERS = char_class((0x0621, 0x06FA))
DOUBLE_SPACE_IN_WORD = re.compile(ARABIC_LETTERS + " {2,}" + ARABIC_LETTERS)
ZWNJ = chr(0x200C)

PERSIAN_YEH = chr(0x06CC)
ARABIC_ONLY_FORMS = (chr(0x0649), chr(0x064A), chr(0x0629))
PERSIAN_ONLY_LETTERS = char_class((0x067E, 0x067E), (0x0686, 0x0686), (0x0698, 0x0698), (0x06AF, 0x06AF))
WORD_RUN = re.compile(char_class((0x0600, 0x06FF), (0x200C, 0x200C)) + "+")

# The Arabic letter-mark band U+0610-U+061A has no place in Persian orthography. Measured 2026-10-13:
# two register rows carried "D-N-S" spelled with U+0617 (ARABIC SMALL HIGH ZAIN) where this repo's own
# spelling is ZWNJ + ALEF, with the second ZWNJ dropped as well -- a letter lost inside the Persian
# family's own block, which no foreign-script rule can see. Harakat (U+064B-U+0652) are deliberately
# OUTSIDE this band: the register legitimately uses them for ezafe, and flagging them would bury the
# real finding under legal prose.
STRAY_LETTER_MARK = re.compile(char_class((0x0610, 0x061A)))

# The third-person plural copula welded onto its participle: "they have remained" written as one word
# instead of half-spaced. Measured 2026-10-13 across the whole tracked tree: exactly one line carried
# it, and that line also held two more collapsed half-spaces plus a kasra sitting where one belongs --
# all of it invisible to every rule above, because nothing but the ZWNJ was missing. The shape is
# unambiguous: the four codepoints after a letter have no other reading, and a real ZWNJ, a space, or
# the plural "ha" all break the match. Built from codepoints: this file stays pure ASCII.
COLLAPSED_COPULA = re.compile(ARABIC_LETTERS +
                              chr(0x0647) + chr(0x0627) + chr(0x0646) + chr(0x062f))

# A two-byte UTF-8 sequence that was decoded as Latin-1 and then saved again: the lead byte
# (U+00C2-U+00C9) lands directly against a continuation byte (U+0080-U+00BF). Measured 2026-10-13 in
# this register's own B-68 row, where the Persian quotation marks sat as U+00C2 U+00AB and
# U+00C2 U+00BB: every letter around them was undamaged, so script, clitic, letter-form and copula
# rules all read the line as clean prose, and what a reader sees is "A-with-circumflex" in front of a
# guillemet. A real accented Latin word never puts one of these lead bytes against a control-range
# continuation, which is what keeps the rule from firing on legitimate foreign prose.
DOUBLE_ENCODED = re.compile(char_class((0x00C2, 0x00C9)) + char_class((0x0080, 0x00BF)))

# The Persian plural clitic, welded onto a Latin identifier on purpose: "the DAOs" written as
# DAO + U+0647 U+0627 U+06CC. Measured 2026-10-13 across the whole tracked tree (748 files): all 7
# fused-script findings the default walk produced were this one shape, and a gate that reddens on
# legal prose is a gate people train each other to ignore. Known limit, deliberate: the clitic with
# a possessive suffix on the end still fires, because widening this list to prefixes-of-verbs is
# how the rule loses the case it exists for. Built from codepoints: this file stays pure ASCII.
PLURAL_CLITIC_RUNS = (chr(0x0647) + chr(0x0627),
                      chr(0x0647) + chr(0x0627) + chr(0x06CC))
ARABIC_RUN = re.compile(char_class((0x0600, 0x06FF), (0x0750, 0x077F), (0x200C, 0x200C)) + "+")

LATIN = re.compile("[A-Za-z]")
ESCAPED = re.compile("\\\\[nrt\\\"'\\\\]?")
CODE_SPAN = re.compile("`[^`]*`")


def fused_junctions(line):
    """Adjacent Latin-letter / Arabic-script-letter pairs.

    Category `Lo` keeps the class to letters, so a Persian comma after a number and a `dp` suffix
    after Persian digits -- both normal in this repo's prose -- stay quiet, while an English word
    welded onto the end of a Persian verb does not. Kotlin escapes inside a string literal and
    markdown code spans are removed first: both legitimately put an ASCII letter against a Persian one.
    """

    def arabic_letter(ch):
        return ARABIC.match(ch) is not None and unicodedata.category(ch) == "Lo"

    cleaned = CODE_SPAN.sub(" ", ESCAPED.sub(" ", line))
    hits = []
    for i in range(len(cleaned) - 1):
        a, b = cleaned[i], cleaned[i + 1]
        if arabic_letter(a) and LATIN.match(b):
            hits.append(a + b)
        elif LATIN.match(a) and arabic_letter(b):
            run = ARABIC_RUN.match(cleaned, i + 1)
            if run.group(0) not in PLURAL_CLITIC_RUNS:
                hits.append(a + b)
    return hits


def mixed_letter_forms(line):
    """Word-runs holding a Persian letter AND an Arabic-only letter form.

    A substituted letter inside the Persian family cannot be seen by a foreign-script rule, and this
    blind spot put unreadable prose into the issue register: "m-w-q-h-A-y-i" carries Arabic yeh
    U+064A beside Persian yeh U+06CC inside one word. Requiring a Persian marker in the same run
    keeps a genuine Arabic quotation silent, since those words hold no Persian-only letter.
    """
    hits = []
    for run in WORD_RUN.findall(line):
        if PERSIAN_YEH in run or re.search(PERSIAN_ONLY_LETTERS, run):
            for ch in ARABIC_ONLY_FORMS:
                if ch in run:
                    hits.append("%s -> U+%04X %s" % (run[:20], ord(ch), unicodedata.name(ch, "?")))
    return hits


def findings_in(line):
    """Every rule this tool owns, applied to one line: [(kind, detail), ...]."""
    out = []
    for ch in set(FOREIGN.findall(line)):
        out.append(("foreign", "U+%04X %s" % (ord(ch), unicodedata.name(ch, "?"))))
    if INDIC_DIGITS.search(line) and ARABIC.search(line):
        out.append(("indic-digits", "Indic digits inside Arabic-script line"))
    fused = fused_junctions(line)
    if fused:
        out.append(("fused-script", "Latin touching a Persian letter: %s" %
                    ", ".join(repr(h) for h in fused[:4])))
    if DOUBLE_SPACE_IN_WORD.search(line) and ZWNJ not in line:
        out.append(("zwnj-lost", "candidate collapsed ZWNJ (double space, no ZWNJ)"))
    mixed = mixed_letter_forms(line)
    if mixed:
        out.append(("mixed-letter-form", "Arabic letter form inside a Persian word: %s" %
                    ", ".join(mixed[:3])))
    if PERSIAN_YEH in line or re.search(PERSIAN_ONLY_LETTERS, line):
        marks = sorted({ord(ch) for ch in STRAY_LETTER_MARK.findall(line)})
        if marks:
            out.append(("stray-letter-mark",
                        "Arabic letter mark inside Persian prose: %s" %
                        ", ".join("U+%04X %s" % (cp, unicodedata.name(chr(cp), "?")) for cp in marks)))
    cop = COLLAPSED_COPULA.findall(line)
    if cop:
        out.append(("collapsed-copula",
                    "third-person plural copula welded on, no half-space: %d occurrence(s)" % len(cop)))
    dbl = DOUBLE_ENCODED.findall(line)
    if dbl:
        out.append(("double-encoded",
                    "UTF-8 decoded as Latin-1: %d run(s), e.g. %s" % (
                        len(dbl),
                        ", ".join("U+%04X U+%04X" % (ord(run[0]), ord(run[1])) for run in dbl[:3]))))
    return out


# `.qoder` holds other sessions' worktrees: 16,547 files and 234 findings on 2026-10-11, all of them
# someone else's checkout, which made a repo-wide run unattributable and took it past two minutes.
SKIP_DIRS = {".git", ".gradle", "build", ".kotlin", "node_modules", ".idea", "tmp", ".qoder", "ocrlab"}
SUFFIXES = {".kt", ".kts", ".java", ".xml", ".md", ".json", ".txt", ".html"}


def to_ascii(text):
    """Replace every non-ASCII character with '?'.

    The host console is cp1252 on this machine, and a finding whose snippet holds Persian used to
    raise UnicodeEncodeError inside print: the run died AFTER reporting nothing and exited 1, which
    reads like a red gate and is really no measurement at all. Measured 2026-10-11 by the reviewer
    with the environment stripped. A checker must be able to report a defect in the only language
    the defects are written in.
    """
    return "".join(ch if ord(ch) < 128 else "?" for ch in text)


def named_ascii(text):
    """Non-ASCII characters become <U+XXXX>, so a detail survives any console and stays diagnosable.

    The fused-script detail quotes the offending PAIR ('O' + a Persian letter); '?' would hide
    which letter was meant, and the codepoint is the thing a repair is written from.
    """
    return "".join(ch if ord(ch) < 128 else "<U+%04X>" % ord(ch) for ch in text)


def scan(path):
    out = []
    try:
        body = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return out
    for num, line in enumerate(body.splitlines(), 1):
        for kind, detail in findings_in(line):
            out.append((num, kind, named_ascii(detail), to_ascii(line.strip()[:90])))
    return out


def selftest():
    """Prove each rule fires on the case it exists for, and stays quiet on what is legal here.

    A checker nobody probes is a checker that has already stopped working: the foreign-script rule
    of this tool was broken for a whole session and reported nothing.
    """
    dirty = {
        "foreign": "U+770B + \u0645\u0628\u0644\u063a = \u770B\u672C",
        "indic-digits": "\u0645\u0628\u0644\u063a \u0967\u0968 \u0631\u06cc\u0627\u0644",
        "fused-script": "\u06af\u06cc\u0632\u06cc\u062f\u0647blocked",
        "zwnj-lost": "\u0645\u062a\u0646  \u0641\u0627\u0631\u0633\u06cc",
        # the shipped defect shape: Arabic yeh U+064A welded inside a word that also holds U+06CC
        "mixed-letter-form": "\u0645\u0648\u062c\u0648\u0642\u0647\u0627\u064A\u06CC \u0634\u0631\u064A\u0637",
        # and the other shipped shape, measured 2026-10-13 in this repo's own register: U+0617 standing
        # where the house spelling has ZWNJ + ALEF, with the second ZWNJ dropped as well.
        "stray-letter-mark": "\u062f\u06cc\u0617\u0627\u0646\u0633 \u0628\u0633\u062a",
        # the copula welded on, exactly as one line of the register had it.
        "collapsed-copula": "\u0645\u0627\u0646\u062f\u0647\u0627\u0646\u062f \u0631\u0627 \u0628\u062e\u0648\u0627\u0646",
        # the sixth shipped shape, measured 2026-10-13 in this register's own B-68 row: a Persian
        # quotation whose guillemets arrived as U+00C2 U+00AB / U+00C2 U+00BB, letters undamaged.
        "double-encoded": "\u0627\u0632 \u00c2\u00ab\u06af\u0627\u0644\u0631\u06cc\u00c2\u00bb \u0622\u0645\u062f",
    }
    clean = [
        # number + Persian comma, Persian digits + dp, and a code span: all normal in this repo.
        "\u0645\u0628\u0644\u063a = 403\u060c \u0648 \u06f4\u06f8dp \u062f\u0631 `Foo.kt:12`",
        "Kotlin writes \"\\n\" \u0648 \u0627\u06cc\u0646 \u062e\u0637 \u0633\u0627\u0644\u0645 \u0627\u0633\u062a",
        # a genuine Arabic word (Arabic yeh, no Persian marker) beside a Persian one (U+06CC): legal.
        "\u0645\u06cc\u200c\u06a9\u0646\u062f \u0639\u0644\u064A\u0647 \u0631\u0627",
        # the same quotation the rule above is written from, with its guillemets intact: U+00AB U+00BB
        # are ordinary Persian punctuation and must stay quiet on their own.
        "\u0627\u0632 \u00ab\u06af\u0627\u0644\u0631\u06cc\u00bb \u0622\u0645\u062f",
        # the correct spelling of the word above, carrying an ezafe zer: ZWNJ and harakat are both legal.
        "\u062f\u06cc\u200c\u0627\u0646\u200c\u0627\u0633\u0650 \u062f\u0631 \u06a9\u0627\u0631",
        # a Latin identifier wearing the Persian plural clitic: the shape every fused-script finding
        # on the tracked tree turned out to be.
        "DAO" + PLURAL_CLITIC_RUNS[1] + " \u0648\u0627\u06a9\u0646\u0634\u06cc \u0628\u0631 \u0628\u0633\u062a",
        # the copula done three legal ways -- half-spaced, inside a plural ezafe, and fully spaced.
        ("\u0645\u0627\u0646\u062f\u0647\u200c\u0627\u0646\u062f \u0648 \u0648\u0627\u0698\u0647\u200c\u0647\u0627\u06cc"
         " \u062a\u0627\u0632\u0647 \u0648 \u0631\u0641\u062a\u0647 \u0627\u0646\u062f"),
    ]
    failures = []
    # One probe per range, so a range that silently stops matching cannot ride on another
    # range's case: the dict below keys on the rule name, and "foreign" is one name.
    for name, codepoint in (("devanagari", 0x0915), ("thai", 0x0E01), ("cjk", 0x770B),
                            ("kana", 0x3042), ("hangul", 0xAC00), ("cyrillic", 0x0435)):
        probe = "\u0645\u0628\u0644\u063a " + chr(codepoint) + " \u0631\u06cc\u0627\u0644"
        if not any(found == "foreign" for found, _ in findings_in(probe)):
            failures.append("FOREIGN range %s (U+%04X) did not fire" % (name, codepoint))
    for kind, line in dirty.items():
        if not any(found == kind for found, _ in findings_in(line)):
            failures.append("%s did not fire on its own case" % kind)
    for line in clean:
        hits = findings_in(line)
        if hits:
            failures.append("legal line flagged (%s): %s" % (hits[0][0], line[:40]))
    # The exemption has to be the clitic exactly, not a prefix of it: a Persian run that opens like
    # the plural and keeps going is a word welded onto a Latin identifier and must stay visible.
    longer = "DAO" + PLURAL_CLITIC_RUNS[1] + chr(0x0645) + chr(0x0627) + chr(0x0646)
    if not any(found == "fused-script" for found, _ in findings_in(longer)):
        failures.append("fused-script went quiet on a Latin identifier plus a longer Persian run")
    for detail in failures:
        print("SELFTEST FAIL: %s" % to_ascii(detail))
    print("--- selftest: %d failure(s)" % len(failures))
    return failures


def main(argv):
    args = argv[1:]
    if "--selftest" in args:
        # was `args == ["--selftest"]`, so `python tools/rtl_integrity.py docs --selftest` fell
        # through to a whole-tree scan instead of the check the caller asked for.
        return 1 if selftest() else 0
    roots = [Path(a) for a in args if not a.startswith("-")] or [Path(".")]
    missing = [str(p) for p in roots if not p.exists()]
    files = []
    for root in roots:
        if root.is_file():
            files.append(root)
        elif root.is_dir():
            files.extend(
                p for p in root.rglob("*")
                if p.is_file() and not any(part in SKIP_DIRS or part.startswith(".venv") for part in p.parts)
                and p.suffix in SUFFIXES
            )
    findings = 0
    for path in sorted(files):
        for num, kind, detail, snippet in scan(path):
            findings += 1
            print("%s:%d: %s: %s | %s" % (path.as_posix(), num, kind, detail, snippet))
    print("--- %d finding(s) in %d file(s)" % (findings, len(files)))
    if missing:
        # A path that does not exist must not be able to hide behind "0 finding(s)":
        # that line reads as a clean repo when it means nothing was opened.
        for path in missing:
            print("MISSING path was given, nothing was scanned under it: %s" % path)
        return 1
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
