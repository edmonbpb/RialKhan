#!/usr/bin/env python3
"""Count how many times the packaged Gemini key appears in an APK's dex files.

Prints counts only. The key value is never written to stdout, to a log, or to any file, because the
whole point of this check is that a secret must not be recoverable from the shipped artefact.

  python tools/dex_key_scan.py <apk> [<apk> ...]        # exit 1 if a release APK carries a key

Reads GEMINI_API_KEY from the repository's own untracked .env (the same file app/build.gradle.kts:18
reads). A release build must score 0; the debug build is allowed to carry it, and scores 2 there
because BuildConfig emits both the field and its use site.
"""
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read_key() -> str:
    env = ROOT / ".env"
    if not env.is_file():
        raise SystemExit("no .env at %s - nothing to look for" % env)
    for line in env.read_text(encoding="utf-8", errors="replace").splitlines():
        if line.startswith("GEMINI_API_KEY="):
            value = line.split("=", 1)[1].strip().strip("\"'")
            if len(value) > 8:
                return value
    raise SystemExit("GEMINI_API_KEY not found in .env")


def scan(apk: Path, key: str) -> int:
    needle = key.encode()
    total = 0
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if name.endswith(".dex"):
                total += z.read(name).count(needle)
    return total


def main(argv: list[str]) -> int:
    if not argv:
        print(__doc__)
        return 2
    key = read_key()
    worst = 0
    for arg in argv:
        apk = Path(arg)
        if not apk.is_file():
            print("%-58s MISSING" % arg)
            worst = max(worst, 1)
            continue
        count = scan(apk, key)
        is_release = re.search(r"release", apk.name, re.I) is not None
        verdict = "FAIL" if (is_release and count) else "ok"
        print("%-58s size=%-10d key_occurrences=%-3d %s" % (arg, apk.stat().st_size, count, verdict))
        if verdict == "FAIL":
            worst = 1
    return worst


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
