r"""Which closed register rows ask their ACCEPT for a device, and does the row answer that ask.

The two older gates check a closed row against what it *cites*: tools/witness_audit.py matches report
paths and test class names, tools/doc_citation_audit.py matches `File.kt:NNN` pins. Neither asks what the
row *demands*. So a row can carry "the picture must look lighter on the owner's phone" in its ACCEPTANCE
cell, be closed on a JVM assertion, and stay green in both gates. Register row B-66 is this measurement.

Three passes, all on disk, nothing remembered:
  1  the closed rows whose ACCEPT cell holds a device word -- phone, device, quiet room, touch, ear, a
     screen resolution ("picture" was on this list until 2026-10-15; the bytes written for it were not a
     word and nothing carried them, and the word the register really writes is too wide to be an ask);
  2  does that row answer the ask? either it discloses the half that stayed outstanding, or it cites the
     run inside the row (a serial, dumpsys, a screenshot, a raw test log), or the report it names holds
     one of those marks;
  3  rows that do neither are the work list, and each one is read by eye before anything is concluded --
     pass two is a keyword screen, and a keyword screen was already wrong twice on this file: once with
     an empty marker in its list ("" is inside every row, so it reported all 25 as disclosed), and once
     with markers too narrow (six rows that disclose in ordinary Persian words came out "silent").

Because the disclosure words include "still" and "remains", which rows also use for unrelated reasons,
the tool prints which marker fired for each disclosure and how many rest on those two words alone.
That number is the one to re-read by eye. Read-only: it never edits a document.

  python tools/closed_row_ask_audit.py            the report; exits 0 whatever it finds
  python tools/closed_row_ask_audit.py --loose    + the sentence context of each ordinary-word case
  python tools/closed_row_ask_audit.py --selftest  + the needle census and branch-order checks; exits 1
                                                   on any failed check, and prints the report first
Run it from the repository root: the register path and the reports are read relative to the working
directory, and from anywhere else the first open dies with FileNotFoundError. Carrier counts are
case-sensitive, the way the pass itself matches.
"""
import io
import os
import re
import sys

# The verdict lines quote register prose, which is Persian. Measured 2026-10-13: run bare, with no
# PYTHONIOENCODING in the environment, this tool died inside `print` with UnicodeEncodeError on the
# host's cp1252 console -- it exited having reported nothing at all, and "nothing reported" reads like
# a clean audit. A row-read gate that cannot print its own read is not a gate, so stdout is UTF-8 here
# with unencodable bytes replaced rather than raised.
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except (AttributeError, ValueError):
    pass

ISS = os.path.join("docs", "ISSUES.md")

# Measured 2026-10-15 over the ACCEPT cell of every closed row: each word below is carried by at least one
# real row. "visual" was dropped from this list: the bytes written for it (U+0635 U+0648 U+0631 U+06CC) are
# not a word, and the word the register really writes for an image (U+062A U+0635 U+0648 U+06CC U+0631 U+06CC,
# six carriers) is too wide to be a handset ask -- three closed rows use it for an image column, a photo of a
# chip, and a visual witness, none of which needs a phone. --selftest counts these carriers on every run.
DEV = ["\u06af\u0648\u0634\u06cc",                                     # "phone"
       "\u062f\u0633\u062a\u06af\u0627\u0647",                        # "device"
       "\u0627\u062a\u0627\u0642",                                    # "quiet room"
       "1080x",
       "\u0644\u0645\u0633",                                          # "touch"
       "\u06af\u0648\u0634"]                                          # "ear"

LOOSE_1 = "\u0647\u0646\u0648\u0632"                                  # "still"
LOOSE_2 = "\u0645\u0627\u0646\u062f\u0647"                             # "what remains"
STRONG_1 = "\u062b\u0628\u062a \u0646\u0634\u062f\u0647"              # "never recorded"
STRONG_2 = "\u0627\u0646\u062c\u0627\u0645 \u0646\u0634\u062f\u0647"  # "not done"
STRONG_3 = "\u0622\u0632\u0645\u0648\u0646\u0650 \u062f\u0633\u062a\u06af\u0627\u0647\u06cc"   # "a device test"
STRONG_4 = "\u0634\u0627\u0647\u062f\u0650 \u062f\u0633\u062a\u06af\u0627\u0647\u06cc"        # "a device witness"
# Two more shapes the register uses to say "this half is not seen yet", both measured on real rows:
# B-80 disclosed its handset half in these words on 2026-10-15 and the tool reported it silent, which is
# the same narrow-list bug that made four rows look undisclosed on 2026-10-13.
STRONG_5 = "\u067e\u0627\u0628\u0631\u062c\u0627\u0633\u062a"                                  # "still stands"
STRONG_6 = "\u0628\u0633\u062a\u06af\u06cc \u0628\u0647"                                       # "depends on"
# The bytes written here on 2026-10-15 held a U+0648 between the U+0634 and the U+062F: a word that is not a
# word, carrying nothing. Corrected, it has exactly one carrier in the register -- the B-80 row it was added
# for. Measured honestly though: that row ALSO carries "still stands" and "depends on", so the dead needle
# had changed no verdict, and fixing it did not move the buckets. It matters for the census, not for today's
# report -- which is the difference this file keeps getting wrong by praising its own fixes.
STRONG_7 = "\u062e\u0648\u0627\u0646\u062f\u0647 \u0646\u0634\u062f\u0647"               # "has not been re-read"
STRONG_LABELS = ["never recorded", "not done", "a device test", "a device witness", "still stands",
                 "depends on", "has not been re-read"]
DISCLOSED_BY = {
    "loose": [LOOSE_1, LOOSE_2],
    "strong": [STRONG_1, STRONG_2, STRONG_3, STRONG_4, STRONG_5, STRONG_6, STRONG_7],
}
DISC = (["Disclosure (", "\u0628\u0627\u0632 \u0627\u0633\u062a",      # "is open"
         "\u0645\u0646\u062a\u0638\u0631",                             # "waiting for"
         "handset", "not measured", "stays open", "no device"]
        + DISCLOSED_BY["loose"] + DISCLOSED_BY["strong"])

# Measured 2026-10-15 against the 30 device-asked closed rows -- the only rows this list is ever tested
# on. Four marks the first draft kept ("RUN 2026", "R58X", "adb", "emulator") carry 2, 7, 5 and 18 hits in
# the register at large but ZERO inside a device-asked row, so as an in-row citation they could never
# fire: they stay reachable where they do fire, in the reports, through RUN_MARKS. Dropping them from the
# row side changed no bucket: asked/disclosed/evidenced/silent stayed 30/13/16/1, which is the check that
# the drop was cosmetic and not a verdict move.
EVID = ["SM-A155", "dumpsys", "logcat", ".png", ".xml",
        "\u0631\u0648\u06cc \u0647\u0645\u0627\u0646 \u06af\u0648\u0634\u06cc",   # "on that same phone"
        "\u0631\u0648\u06cc \u0627\u06cc\u0646 \u06af\u0648\u0634\u06cc",          # "on this phone"
        "\u0633\u0646\u062c\u06cc\u062f\u0647 \u0634\u062f",                      # "was measured"
        "\u062f\u06cc\u062f\u0647 \u0634\u062f"]                                # "was seen"

# An empty marker would match every row -- measured, and the reason this assert is not optional.
for name, lst in (("DEV", DEV), ("DISC", DISC), ("EVID", EVID)):
    assert all(m for m in lst), (name, [m for m in lst if not m])
# The printed gloss of the strong list used to be typed into the print statement, where it disagreed with
# the markers the tool actually matched once two were added. It is derived from the list now.
assert len(STRONG_LABELS) == len(DISCLOSED_BY["strong"]), (len(STRONG_LABELS), len(DISCLOSED_BY["strong"]))

DONE = chr(0x2705)

raw = io.open(ISS, encoding="utf-8").read()
lines = raw.split("\r\n" if "\r\n" in raw else "\n")

# Pass three. A row may be terse and its REPORT may hold the run, so before anything is called silent the
# files the row names are opened and searched. Dropping this pass was the regression that made four rows
# look undisclosed on 2026-10-13; keeping it is what makes the remaining list worth reading.
# Measured 2026-10-15 over the 243 report files under docs/reports: four commands that were listed here
# ("pm install", "screencap", "ui dump", "view server") appear in none of them, so they could never mark a
# run and only made the list look wider than it is. The commands that do appear are kept, and --selftest
# counts each one's carriers on every run.
RUN_MARKS = ["RUN 2026", "R58X", "SM-A155", "adb", "dumpsys", "logcat", "emulator", "am instrument",
             "install -r", "input tap"]
# One extension list for two jobs: the pattern that finds a report a row names, and the census that
# proves each RUN mark is written somewhere. They drifted once already (the census read three
# extensions while the pattern read five), which is how a guard ends up certifying ground the tool
# never walks.
RUN_EXTS = (".txt", ".md", ".log", ".xml", ".png")
WPATH = re.compile(r"docs/reports/[A-Za-z0-9_./-]+\.(?:%s)"
                   % "|".join(e.strip(".") for e in RUN_EXTS))


def witness_records_a_run(row_text):
    for path in sorted(set(WPATH.findall(row_text))):
        if not os.path.exists(path):
            continue
        try:
            body = io.open(path, encoding="utf-8", errors="replace").read()
        except OSError:
            continue
        marks = [m for m in RUN_MARKS if m in body]
        if marks:
            return path, marks[:3]
    return None


asked = disclosed = evidenced = 0
silent, loose_only, cited, by_report = [], [], [], []
# Two sets the --selftest needs and only the pass itself can build: the rows the pass actually walks
# (a needle that fires nowhere in these cannot fire in any verdict), and the rows that carry BOTH a run
# mark and a disclosure word -- the only rows where the branch order changes the printed answer.
asked_rows, order_sensitive = [], []
for n, row in enumerate(lines, 1):
    cells = row.split("|")
    if not row.startswith("| ") or len(cells) < 6 or DONE not in cells[1]:
        continue
    accept = cells[5].strip()
    if not [d for d in DEV if d in accept]:
        continue
    asked += 1
    asked_rows.append(row)
    # The row's own id, not the whole first cell. Measured today with an auditor reading the diff: NO
    # device-asked row changes identity under this rule, and the --loose lookup matched the old label
    # too, so this fixes a printed label, not a reachable verdict. Row B-35 (not device-asked) writes
    # its status mark AFTER the id, and the old strip left the printed label carrying that dash.
    id_hit = re.search(r"([A-Z]+-[0-9]+)", cells[1])
    ident = id_hit.group(1) if id_hit else cells[1].replace(DONE, "").strip()
    if ([e for e in EVID if e in row] and [d for d in DISC if d in row]) or \
       ([e for e in EVID if e in row] and witness_records_a_run(row)):
        order_sensitive.append(ident)
    # Order matters, and getting it wrong was today's third bug: a row that CITES the run settles its own
    # ask, and saying "it disclosed" instead hides that the proof exists. So: evidence first, then the
    # report the row names, then the row's own words about what is still outstanding.
    if [e for e in EVID if e in row]:
        evidenced += 1
        cited.append(ident)
        continue
    found = witness_records_a_run(row)
    if found:
        evidenced += 1
        by_report.append((ident, found[0], found[1]))
        continue
    fired = [d for d in DISC if d in row]
    if fired:
        disclosed += 1
        if all(d in DISCLOSED_BY["loose"] for d in fired):
            loose_only.append((ident, fired))
        continue
    silent.append((ident, n))

print("closed rows whose ACCEPT asks the device:                 %d" % asked)
print("  answer it: disclose the outstanding half                %d" % disclosed)
print("  answer it: cite a device run (in its text, or a report it names) %d" % evidenced)
print("  say neither -- read these by eye:                         %d  %s"
      % (len(silent), " ".join("%s(L%d)" % (i, n) for i, n in silent)))
for ident, n in silent:
    row = lines[n - 1]
    cells = [c.strip() for c in row.split("|")]
    for d in DEV:
        k = cells[5].find(d)
        if k >= 0:
            print("     %-6s asked with %-12r in: ...%s..."
                  % (ident, d, cells[5][max(0, k - 40):k + 40]))
print("  disclosures resting on the two ordinary words alone:      %d  %s"
      % (len(loose_only), " ".join(i for i, _f in loose_only)))
print("  cited by the row's own text (serial, adb, screenshot, log): %d  %s"
      % (len(cited), " ".join(cited)))
print("  answered only by opening the report the row names:        %d  %s"
      % (len(by_report), " ".join(i for i, _p, _m in by_report)))
for ident, path, marks in by_report:
    print("     %-6s %s  (%s)" % (ident, path, ", ".join(marks)))
print("  (a strong disclosure is one of: %s)" % " / ".join(STRONG_LABELS))

if "--loose" in sys.argv:
    # Those names are a work list only once their context has been read: "still" and "remains" are words a
    # row can use for something else entirely. This prints, for each of them, the sentence around the
    # ordinary word and the sentence around the device ask, so the reading is one command away.
    for ident, fired in loose_only:
        hit = [l for l in lines if l.startswith("| " + ident + " ")]
        if not hit:
            continue
        cells = [c.strip() for c in hit[0].split("|")]
        ask = [d for d in DEV if d in cells[5]]
        at = hit[0].find(fired[0]) if fired else -1
        wq = cells[5].find(ask[0]) if ask else -1
        print("\n  == %s  disclosed by %r" % (ident, fired[:2]))
        print("     marker : ...%s..." % hit[0][max(0, at - 60):at + 60])
        print("     asks   : ...%s..." % cells[5][max(0, wq - 60):wq + 60])
print("  NOTE the demand side is a keyword screen too: a row was found here whose word for \"touch\" is")
print("  used as a metaphor (\"the decision touches the shape of the sheet\"). The 'say neither' line above is")
print("  the work list, NOT a verdict -- some of those rows really do ask for a handset and some are keyword")
print("  hits like that one; only reading the printed context tells which, and the list moves every time the")
print("  screen is repaired.")


# ------------------------------------------------------------------- selftest --
def accept_cells():
    """The ACCEPT column of every closed row -- the ground the DEV list is asked to stand on."""
    cells = []
    for row in lines:
        c = row.split("|")
        if row.startswith("| ") and len(c) >= 6 and DONE in c[1]:
            cells.append(c[5])
    return cells


def carriers(needle, corpus):
    """How many times this exact byte string is written in the given text. Case-sensitive, like the pass."""
    return sum(body.count(needle) for body in corpus)


def report_bodies():
    """Every file under docs/reports that a row could name: the same extensions WPATH accepts."""
    out = []
    for base, _sub, names in os.walk(os.path.join("docs", "reports")):
        for nm in names:
            if nm.lower().endswith(RUN_EXTS):
                p = os.path.join(base, nm)
                try:
                    if os.path.getsize(p) < 8 * 1024 * 1024:
                        out.append(io.open(p, encoding="utf-8", errors="replace").read())
                except OSError:
                    continue
    return out


def run_selftest():
    """Every needle must be carried by text the pass can actually reach, and the branch order must bite.

    Written 2026-10-15, the day this tool was found to have no selftest at all while its four word lists
    were hand-typed. The census it now runs had already gone wrong twice: one "visual" ask-word and one
    "has not been re-read" disclosure word both carried an extra letter, so each matched nothing; four adb
    commands were listed that no report in this tree had ever written.

    An auditor reading the first draft of this function caught three ways IT could pass while the tool was
    broken, and all three are closed here: (1) the sum identity is a tautology, because every counted row
    leaves the loop through exactly one of three continue paths -- so the buckets are also pinned against
    the order-sensitive rows, which is the only place the ordering changes an answer; (2) DISC and EVID
    were being censused over the whole register while the pass reads only device-asked closed rows, which
    let four needles look alive with zero reach -- they are censused over asked_rows now, and the marks
    that survive only register-wide were dropped from EVID because RUN_MARKS still sees them in reports;
    (3) the report census used a narrower extension list than the pass, so the guard and the tool walked
    different ground -- both now read RUN_EXTS.
    """
    results = []

    def that(name, ok, detail=""):
        results.append((name, bool(ok), detail))

    acc = accept_cells()
    rep = report_bodies()
    that("the register is readable (%d lines)" % len(lines), len(lines) > 300, len(lines))
    that("the pass walked device-asked rows at all", len(asked_rows) == asked,
         "%d vs %d" % (len(asked_rows), asked))
    for nd in DEV:
        that("DEV needle %r is carried by an accept cell" % nd, carriers(nd, acc) >= 1,
             carriers(nd, acc))
    for nd in DISC:
        that("DISC needle %r fires on a device-asked closed row" % nd,
             carriers(nd, asked_rows) >= 1, carriers(nd, asked_rows))
    for nd in EVID:
        that("EVID needle %r fires on a device-asked closed row" % nd,
             carriers(nd, asked_rows) >= 1, carriers(nd, asked_rows))
    for nd in RUN_MARKS:
        that("RUN mark %r is written in a report" % nd, carriers(nd, rep) >= 1, carriers(nd, rep))

    # both directions of the census: a live needle passes, a needle with one letter inserted inside a real
    # word (which no encoding check can see) is reported dead.
    sample = DEV[0]
    mished = sample[:2] + chr(0x0648) + sample[2:]
    that("a needle with an inserted letter is reported dead (the rule fires)",
         carriers(mished, acc) == 0, carriers(mished, acc))
    that("the untouched needle from the same list is alive (the rule stays quiet)",
         carriers(sample, acc) >= 1, carriers(sample, acc))

    # the ordering, non-tautologically: rows that carry a run mark AND a disclosure word (or a named
    # report) are the only rows where evidence-first vs disclosure-first changes the printed answer, and
    # every one of them must land in `cited`/`by_report`, never in `disclosed`.
    that("the corpus contains rows whose answer depends on the branch order",
         len(order_sensitive) >= 1, len(order_sensitive))
    misplaced = [i for i in order_sensitive if i not in cited and
                 i not in [x for x, _p, _m in by_report]]
    that("every order-sensitive row is counted as evidence, not as a disclosure",
         not misplaced, ", ".join(misplaced) or "-")
    that("the buckets still add up", asked == disclosed + evidenced + len(silent),
         "%d vs %d + %d + %d" % (asked, disclosed, evidenced, len(silent)))

    # pass three, tested directly: today no closed row reaches it by_report, so the only honest way to
    # prove the report-reading branch works is to hand it a row that names a real report.
    with_mark = None
    for p in report_paths_named():
        if witness_records_a_run("witness: %s" % p):
            with_mark = p
            break
    that("opening a report a row names really does find a run mark (pass three is not dead code)",
         with_mark is not None, str(with_mark)[:120])
    that("a row naming nothing returns no witness (the branch cannot invent one)",
         witness_records_a_run("no file named here at all") is None)

    named = ([i for i, _x in silent] + [i for i, _f in loose_only] + list(cited) +
             [i for i, _p, _m in by_report])
    bad = [i for i in named if not re.match(r"^[A-Z]+-[0-9]+$", i)]
    that("every identity this tool prints is a bare row id, no punctuation carried along",
         not bad, ", ".join(bad) or "-")
    that("the strong labels line up with the strong needles",
         len(STRONG_LABELS) == len(DISCLOSED_BY["strong"]),
         "%d vs %d" % (len(STRONG_LABELS), len(DISCLOSED_BY["strong"])))

    failed = [r for r in results if not r[1]]
    for name, ok, detail in results:
        if not ok:
            print("FAIL  %s  -- %s" % (name, str(detail)[:160]))
    print("selftest: %d assertion(s), %d failed" % (len(results), len(failed)))
    print("needle counts: DEV %d, DISC %d, EVID %d, RUN %d; asked rows %d, order-sensitive %d, "
          "reports read %d" % (len(DEV), len(DISC), len(EVID), len(RUN_MARKS), len(asked_rows),
                               len(order_sensitive), len(rep)))
    if not by_report:
        print("note: no device-asked closed row needed pass three today; the report branch is proved by "
              "the direct probe above, not by a verdict")
    return 1 if failed else 0


def report_paths_named():
    """Every report path under docs/reports, so the direct probe has something real to open."""
    out = []
    for base, _sub, names in os.walk(os.path.join("docs", "reports")):
        for nm in names:
            if nm.lower().endswith(RUN_EXTS):
                out.append(os.path.join(base, nm).replace("\\", "/"))
    return sorted(out)


if "--selftest" in sys.argv:
    sys.exit(run_selftest())
