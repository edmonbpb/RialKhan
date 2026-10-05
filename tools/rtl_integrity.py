"""Foreign-script integrity check for Persian/Arabic source and docs.

Edit/Write can inject characters from another script into RTL prose and still report success,
so a green diff is not evidence. This walks the given paths and reports, per line:

  * a Devanagari / Thai / CJK / Kana / Hangul character (never legal in this repo)
  * Indic-script digits sitting inside an Arabic-script line
  * a Latin letter fused onto an Arabic-script letter with no separator -- an English word dropped
    into the middle of a Persian sentence, which reads as a plausible typo
  * collapsed ZWNJ, seen as two spaces between Persian letters with no ZWNJ left behind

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
))
ARABIC = re.compile(char_class((0x0600, 0x06FF), (0x0750, 0x077F)))
INDIC_DIGITS = re.compile(char_class((0x0966, 0x096F), (0x09E6, 0x09EF)))
ARABIC_LETTERS = char_class((0x0621, 0x06FA))
DOUBLE_SPACE_IN_WORD = re.compile(ARABIC_LETTERS + " {2,}" + ARABIC_LETTERS)
ZWNJ = chr(0x200C)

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
        if (LATIN.match(a) and arabic_letter(b)) or (arabic_letter(a) and LATIN.match(b)):
            hits.append(a + b)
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
    return out


SKIP_DIRS = {".git", ".gradle", "build", ".kotlin", "node_modules", ".idea", "tmp"}
SUFFIXES = {".kt", ".kts", ".java", ".xml", ".md", ".json", ".txt", ".html"}


def scan(path):
    out = []
    try:
        body = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return out
    for num, line in enumerate(body.splitlines(), 1):
        for kind, detail in findings_in(line):
            out.append((num, kind, detail, line.strip()[:90]))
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
    }
    clean = [
        # number + Persian comma, Persian digits + dp, and a code span: all normal in this repo.
        "\u0645\u0628\u0644\u063a = 403\u060c \u0648 \u06f4\u06f8dp \u062f\u0631 `Foo.kt:12`",
        "Kotlin writes \"\\n\" \u0648 \u0627\u06cc\u0646 \u062e\u0637 \u0633\u0627\u0644\u0645 \u0627\u0633\u062a",
    ]
    failures = []
    for kind, line in dirty.items():
        if not any(found == kind for found, _ in findings_in(line)):
            failures.append("%s did not fire on its own case" % kind)
    for line in clean:
        hits = findings_in(line)
        if hits:
            failures.append("legal line flagged (%s): %s" % (hits[0][0], line[:40]))
    for detail in failures:
        print("SELFTEST FAIL: %s" % detail)
    print("--- selftest: %d failure(s)" % len(failures))
    return failures


def main(argv):
    args = argv[1:]
    if args == ["--selftest"]:
        return 1 if selftest() else 0
    roots = [Path(a) for a in args if not a.startswith("-")] or [Path(".")]
    files = []
    for root in roots:
        if root.is_file():
            files.append(root)
        else:
            files.extend(
                p for p in root.rglob("*")
                if p.is_file() and not any(part in SKIP_DIRS for part in p.parts)
                and p.suffix in SUFFIXES
            )
    findings = 0
    for path in sorted(files):
        for num, kind, detail, snippet in scan(path):
            findings += 1
            print("%s:%d: %s: %s | %s" % (path.as_posix(), num, kind, detail, snippet))
    print("--- %d finding(s) in %d file(s)" % (findings, len(files)))
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
