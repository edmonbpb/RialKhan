"""Foreign-script integrity check for Persian/Arabic source and docs.

Edit/Write can inject characters from another script into RTL prose and still report success,
so a green diff is not evidence. This walks the given paths and reports, per line:

  * runs of Devanagari / Thai / CJK / Kana / Hangul (never legal in this repo)
  * Indic-script digits sitting inside an Arabic-script line
  * a Latin letter fused onto an Arabic-script letter with no separator (an English word dropped
    into the middle of a Persian sentence, which reads as a plausible typo)
  * collapsed ZWNJ, seen as two spaces between Persian letters with no ZWNJ left behind

Ranges are written as escapes on purpose: pasting the literal range endpoints produced a Devanagari
class that began at U+0600 and flagged every Persian file in the repo.

Exit code 1 = findings.
"""

import re
import sys
import unicodedata
from pathlib import Path

DEVANAGARI = "[\u0900-\u097f]"
THAI = "[\u0e00-\u0e7f]"
CJK = "[\u4e00-\u9fff\u3040-\u30ff]"
HANGUL = "[\uac00-\ud7af]"
FOREIGN = re.compile(DEVANAGARI + THAI + CJK + HANGUL)
ARABIC_RUN = "[\u0600-\u06ff\u0750-\u077f]"
ARABIC = re.compile(ARABIC_RUN)
INDIC_DIGITS = re.compile("[\u0966-\u096f\u09e6-\u09ef]")
ZWNJ = "\u200c"
DOUBLE_SPACE_IN_WORD = re.compile("[\u0621-\u06fa] {2,}[\u0621-\u06fa]")

LATIN = re.compile("[A-Za-z]")
ESCAPED = re.compile("\\\\[nrt\\\"'\\\\]?")
CODE_SPAN = re.compile("`[^`]*`")


def fused_junctions(line):
    """Adjacent Latin-letter / Arabic-script-letter pairs.

    Category `Lo` keeps the class to letters, so `403،` and `48dp` and `۴۸dp` — all normal in this
    repo's prose — stay quiet, while `گیزیدهblocked` and `رزolver` do not. Kotlin `\n` inside a
    string literal and markdown code spans are removed first: both legitimately put an ASCII letter
    against a Persian one.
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

SKIP_DIRS = {".git", ".gradle", "build", ".kotlin", "node_modules", ".idea", "tmp"}
SUFFIXES = {".kt", ".kts", ".java", ".xml", ".md", ".json", ".txt", ".html"}


def scan(path):
    out = []
    try:
        body = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        return out
    for num, line in enumerate(body.splitlines(), 1):
        for ch in set(FOREIGN.findall(line)):
            out.append((num, "foreign", "U+%04X %s" % (ord(ch), unicodedata.name(ch, "?")), line.strip()[:90]))
        if INDIC_DIGITS.search(line) and ARABIC.search(line):
            out.append((num, "indic-digits", "Indic digits inside Arabic-script line", line.strip()[:90]))
        fused = fused_junctions(line)
        if fused:
            out.append((num, "fused-script", "Latin touching a Persian letter: %s" % ", ".join(repr(h) for h in fused[:4]),
                        line.strip()[:90]))
        if DOUBLE_SPACE_IN_WORD.search(line) and ZWNJ not in line:
            out.append((num, "zwnj-lost", "candidate collapsed ZWNJ (double space, no ZWNJ)", line.strip()[:90]))
    return out


def main(argv):
    roots = [Path(a) for a in argv[1:]] or [Path(".")]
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
