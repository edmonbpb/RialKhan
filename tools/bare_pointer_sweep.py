"""Sweep the silent pointers: line-number citations that carry no file name.

The citation gate cannot index these at all -- its regex needs a path before the colon -- so a bare
`:NNN` drifts quietly, and the file it points into is only implied by the last path named earlier in
the same row, whether or not that path ever carried a number. This judges each pointer with the GATE's
own endpoint classifier and the gate's own +/-200-character window, so a suspect here is the gate's
verdict applied to a pointer the gate never sees -- not an opinion about the Persian prose.

  python tools/bare_pointer_sweep.py           # counts, then the objective classes only
  python tools/bare_pointer_sweep.py --all     # also the identifier-heuristic misses

UNBOUND is the class this sweep used to swallow: a bare number with no file named anywhere in its row
and no identifier beside it had nothing to bind to, so it was dropped -- invisible to the citation gate
(because it is unnamed) AND to this tool (because it is unbound). Two of those live in docs/ today: the
waveform pair quoted inside the gate's own recipe bullet, on a line with no id cell, so no adjudication
may excuse it and none pretends to. The rest of that history belongs to the dated witness, not here.

Measured at its first run (2026-10-13): 211 silent pointers, of which 11 name a blank line, a line past
the end of their file, or a file that is gone. Written because register row B-63 asks for that count to
be re-measured rather than remembered -- which is what the walk does on every run, and the walk is only
believed because a planted probe (a bare number on a line with a file, and one without) came back
reported. Read-only: this prints, it never edits a document.

WHAT THIS IS NOT: a gate. main() returns 0 whatever it finds -- measured 2026-10-15, exit 0 with two
UNBOUND still on the screen -- so no commit, no run and no session can ever be stopped by it. That is a
deliberate shape, not an oversight: the pointers left in this register are the ones a person wrote ON
PURPOSE about a line that cannot be cited (a break-experiment number on a file of 73 lines), and forcing
an adjudication onto a sentence that already says it is unprovable would teach the next reader to invent
a number. If the day comes when this list is about live claims rather than about honest gaps, the fix is
an explicit allow-list plus a non-zero exit -- not a widened rule here.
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
# A digit run followed by ANOTHER colon is a segment of a colon-separated sequence, not a line
# number. Measured on this tree: the signing row prints a SHA-256 with colon separators, and "C3:90"
# and ":72:" read to the bare-pointer pattern as line numbers, so the row was reported as pointing
# into a Kotlin file that it never mentions.
BARE = re.compile("(?<![\\w./-]):(?P<nums>[0-9]+(?:[-,][0-9]+)*)(?![-0-9:])")
OBJECTIVE = ("EMPTY_LINE", "OUT_OF_RANGE", "MISSING_FILE", "BAD_LINE", "UNBOUND")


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
                    # an identifier welded to the left of the colon is a nearer parent than any
                    # file named earlier in the row: "AdvancedInvoiceCard :545" speaks about
                    # AdvancedInvoiceCard, whatever file the sentence mentioned last
                    ahead = re.search(r"([A-Za-z][A-Za-z0-9_]{2,})\s*$", row[:m.start()])
                    events.append((m.start(), "b", m, ahead.group(1) if ahead else None))
                events.sort(key=lambda z: z[0])
                cur = None
                for ev in events:
                    if ev[1] == "f":
                        cur = ev[2]
                        continue
                    if cur is None and len(ev) < 4:
                        continue
                    m = ev[2]
                    base = cur.rsplit("/", 1)[-1] if cur else None
                    # an identifier standing right beside the colon wins, but only when a real
                    # file answers to it -- an English word in the sentence must not invent a
                    # missing-file finding
                    if len(ev) > 3 and ev[3]:
                        named = repo.resolve(ev[3] if "." in ev[3] else ev[3] + ".kt")
                        if named is not None:
                            base = ev[3]
                    if base is None:
                        # A bare number with no file in its row and no identifier beside it used to be
                        # dropped, which is the one shape that lets a pointer hide from BOTH tools:
                        # the citation gate cannot see an unnamed number, and this sweep had nothing
                        # to bind it to. Report it as UNBOUND instead of losing it -- measured here at
                        # one occurrence in docs/, then fixed by naming that row's file.
                        for lineno in [int(x) for x in re.split("[-,]", m.group("nums"))]:
                            total += 1
                            per_doc[rel] += 1
                            rows_out[rel].append((rn, "UNBOUND", "(no file named in this row)",
                                                  lineno,
                                                  row[max(0, m.start() - 40):m.start() + 40]
                                                  .strip()[:44]))
                        continue
                    rel2 = repo.resolve(base if "." in base else base + ".kt")
                    for lineno in [int(x) for x in re.split("[-,]", m.group("nums"))]:
                        total += 1
                        per_doc[rel] += 1
                        if rel2 is None:
                            rows_out[rel].append((rn, "MISSING_FILE", base, lineno, ""))
                            continue
                        s, e = m.span()
                        w = A.PATH_TOKEN_RE.sub(lambda z: " " * len(z.group(0)), row)
                        w = w[max(0, s - A.WINDOW_CHARS):e + A.WINDOW_CHARS]
                        unit = A.classify_unit(repo, rel2, lineno, lineno, w)
                        cls, line = unit["class"], unit["text"]
                        if cls != "OK":
                            rows_out[rel].append((rn, cls, base, lineno, (line or "").strip()[:44]))
    return total, per_doc, rows_out


def main():
    # the report prints cited lines, which are Persian; a cp1252 console would kill the run
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except AttributeError:      # only newer Pythons expose reconfigure
        pass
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
                                      " (objective classes only: blank line, past the end, gone, "
                                      "and a number no file in its row can be read against)"))
    print(dict(Counter(x[1] for x in bad)))
    for rel in sorted(rows_out):
        print("\n== %s" % rel)
        for rn, cls, base, ln, line in rows_out[rel]:
            print("   row %-4d %-20s %s:%-6d line=%r" % (rn, cls, base, ln, line))
    print("\nnote: this sweep reports and never decides -- it exits 0 whatever it finds, because the "
          "pointers still on the screen are numbers a person wrote about lines that cannot be cited. "
          "The header says which ones and why.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
