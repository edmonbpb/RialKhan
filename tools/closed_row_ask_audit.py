r"""Which closed register rows ask their ACCEPT for a device, and does the row answer that ask.

The two older gates check a closed row against what it *cites*: tools/witness_audit.py matches report
paths and test class names, tools/doc_citation_audit.py matches `File.kt:NNN` pins. Neither asks what the
row *demands*. So a row can carry "the picture must look lighter on the owner's phone" in its ACCEPTANCE
cell, be closed on a JVM assertion, and stay green in both gates. Register row B-66 is this measurement.

Three passes, all on disk, nothing remembered:
  1  the closed rows whose ACCEPT cell holds a device word -- phone, device, quiet room, touch, ear,
     picture, a screen resolution;
  2  does that row answer the ask? either it discloses the half that stayed outstanding, or it cites the
     run inside the row (a serial, adb, dumpsys, a screenshot, a raw test log);
  3  rows that do neither are the work list, and each one is read by eye before anything is concluded --
     pass two is a keyword screen, and a keyword screen was already wrong twice on this file: once with
     an empty marker in its list ("" is inside every row, so it reported all 25 as disclosed), and once
     with markers too narrow (six rows that disclose in ordinary Persian words came out "silent").

Because the disclosure words include "still" and "remains", which rows also use for unrelated reasons,
the tool prints which marker fired for each disclosure and how many rest on those two words alone.
That number is the one to re-read by eye. Read-only; exits 0; it never edits a document.

  python tools/closed_row_ask_audit.py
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

DEV = ["\u06af\u0648\u0634\u06cc",                                     # "phone"
       "\u062f\u0633\u062a\u06af\u0627\u0647",                        # "device"
       "\u0627\u062a\u0627\u0642",                                    # "quiet room"
       "1080x",
       "\u0635\u0648\u0631\u06cc",                                    # "visual"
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
STRONG_7 = "\u062e\u0648\u0627\u0646\u062f\u0647 \u0646\u0634\u0648\u062f\u0647"             # "has not been re-read"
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

EVID = ["RUN 2026", "R58X", "SM-A155", "adb", "dumpsys", "logcat", "emulator", ".png", ".xml",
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
RUN_MARKS = ["RUN 2026", "R58X", "SM-A155", "adb", "dumpsys", "logcat", "emulator", "am instrument",
             "pm install", "install -r", "input tap", "screencap", "ui dump", "view server"]
WPATH = re.compile(r"docs/reports/[A-Za-z0-9_./-]+\.(?:txt|md|log|xml|png)")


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
for n, row in enumerate(lines, 1):
    cells = row.split("|")
    if not row.startswith("| ") or len(cells) < 6 or DONE not in cells[1]:
        continue
    accept = cells[5].strip()
    if not [d for d in DEV if d in accept]:
        continue
    asked += 1
    ident = cells[1].replace(DONE, "").strip()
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
