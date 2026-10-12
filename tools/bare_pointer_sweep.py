"""Sweep the silent pointers: line-number citations that carry no file name.

The citation gate cannot index these at all -- its regex needs a path before the colon -- so a bare
`:NNN` drifts quietly, and the file it points into is only implied by the last path named earlier in
the same row, whether or not that path ever carried a number. This judges each pointer with the GATE's
own endpoint classifier and the gate's own +/-200-character window, so a suspect here is the gate's
verdict applied to a pointer the gate never sees -- not an opinion about the Persian prose.

  python tools/bare_pointer_sweep.py           # counts, then the objective classes only
  python tools/bare_pointer_sweep.py --all     # also the identifier-heuristic misses

Measured 2026-10-13 on this tree: 211 silent pointers, of which 11 name a blank line, a line past the
end of their file, or a file that is gone. Written because register row B-63 asks for that count to be
re-measured rather than remembered. Read-only: this prints, it never edits a document.
"""

import io
import os
import re
import sys
from collections import Counter, defaultdict

REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import doc_citation_audit as A

ANYFILE = re.compile(
    "(?P<path>[A-Za-z0-9_./-]+\\.(?:kt|kts|java|xml|py|gradle))"
    "(?::(?P<nums>[0-9]+(?:[-,][0-9]+)*))?")
BARE = re.compile("(?<![\\w./-]):(?P<nums>[0-9]+(?:[-,][0-9]+)*)(?![-0-9])")
OBJECTIVE = ("EMPTY_LINE", "OUT_OF_RANGE", "MISSING_FILE", "BAD_LINE")


def sweep():
    repo = A.Repo(REPO)
    rows_out = defaultdict(list)
    total = 0
    per_doc = Counter()
    for root, dirs, files in os.walk(os.path.join(REPO, "docs")):
        dirs[:] = [d for d in dirs if d != "raw"]
        for f in sorted(files):
            if not f.endswith(".md"):
                continue
            rel = os.path.relpath(os.path.join(root, f), REPO).replace(os.sep, "/")
            text = io.open(os.path.join(REPO, rel.replace("/", os.sep)), encoding="utf-8").read()
            for rn, row in enumerate(text.split("\n"), 1):
                events, named = [], []
                for m in ANYFILE.finditer(row):
                    events.append((m.start(), "f", m.group("path")))
                    if m.group("nums"):
                        named.append((m.start("nums"), m.end("nums")))
                for m in BARE.finditer(row):
                    # digits that are the tail of an already-numbered pointer are not a bare anchor
                    if any(a <= m.start("nums") < b for a, b in named):
                        continue
                    events.append((m.start(), "b", m))
                events.sort()
                cur = None
                for ev in events:
                    if ev[1] == "f":
                        cur = ev[2]
                        continue
                    if cur is None:
                        continue
                    m = ev[2]
                    base = cur.rsplit("/", 1)[-1]
                    rel2 = repo.resolve(base)
                    for lineno in [int(x) for x in re.split("[-,]", m.group("nums"))]:
                        total += 1
                        per_doc[rel] += 1
                        if rel2 is None:
                            rows_out[rel].append((rn, "MISSING_FILE", base, lineno, ""))
                            continue
                        s, e = m.span()
                        w = A.PATH_TOKEN_RE.sub(lambda z: " " * len(z.group(0)), row)
                        w = w[max(0, s - A.WINDOW_CHARS):e + A.WINDOW_CHARS]
                        cls, _, line = A.classify_endpoint(repo, rel2, lineno, w)
                        if cls != "OK":
                            rows_out[rel].append((rn, cls, base, lineno, (line or "").strip()[:44]))
    return total, per_doc, rows_out


def main():
    want_all = "--all" in sys.argv
    total, per_doc, rows_out = sweep()
    bad = [x for v in rows_out.values() for x in v]
    if not want_all:
        bad = [x for x in bad if x[1] in OBJECTIVE]
        rows_out = {k: [x for x in v if x[1] in OBJECTIVE] for k, v in rows_out.items()}
        rows_out = {k: v for k, v in rows_out.items() if v}
    print("silent pointers examined: %d" % total)
    for d, n in per_doc.most_common():
        print("   %-28s %d" % (d, n))
    print("\nreported: %d of %d%s" % (len(bad), total, " (all classes)" if want_all else
                                      " (objective classes only: blank line, past the end, gone)"))
    print(dict(Counter(x[1] for x in bad)))
    for rel in sorted(rows_out):
        print("\n== %s" % rel)
        for rn, cls, base, ln, line in rows_out[rel]:
            print("   row %-4d %-20s %s:%-6d line=%r" % (rn, cls, base, ln, line))
    return 0


if __name__ == "__main__":
    sys.exit(main())
