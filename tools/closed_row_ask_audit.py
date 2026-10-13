"""Which closed rows ask their acceptance for a device, and whether the row answers that ask.

The two existing gates check a closed row against what it *cites*; neither asks what the row *demands*.
This tool closes that gap for register rows: it counts the closed rows whose ACCEPTANCE cell names a
handset, an ear, a quiet room, a touch or a picture, then splits them into rows that disclose the open
half, rows that cite the device run inside the row, and rows that do neither. Register row B-66 and
step 57 are the work this measures, and the row's acceptance says the count must be re-run, so the
counter lives here rather than in a temp directory.

Run:  python tools/closed_row_ask_audit.py        (read-only; exits 0 and prints; it changes nothing)

After one version of this test was broken by an empty marker.

Round three, done as a file rather than a heredoc: for every row marked done, does its ACCEPT ask for a
device, and does the row -- or the witness it cites -- answer that ask? The earlier draft of this script
carried an empty string in the disclosure list, and `"" in row` is always true, so it reported all 25 as
disclosed. That number was wrong by the shape of the bug, not by the state of the register; this version
asserts every marker it uses is non-empty before it uses any.
"""
import io
import os

ISS = "docs/ISSUES.md"

DEV = ["\u06af\u0648\u0634\u06cc",                                    # "on the phone"
       "\u062f\u0633\u062a\u06af\u0627\u0647",                         # "device"
       "\u0627\u062a\u0627\u0642",                                    # "quiet room"
       "1080x",
       "\u0635\u0648\u0631\u06cc",                                    # "visual"
       "\u0644\u0627\u0645\u0647",                                    # "touch"
       "\u06af\u0648\u0634"]                                          # "ear"
DISC = ["Disclosure (", "\u0628\u0627\u0632 \u0627\u0633\u062a",       # "is open"
        "\u0645\u0646\u062a\u0638\u0631",                              # "waiting for"
        "handset", "not measured", "stays open", "no device"]
EVID = ["RUN 2026", "R58X", "SM-A155", "adb", "dumpsys", "logcat", "emulator", ".png",
        "\u0633\u0646\u062c\u06cc\u062f\u0647 \u0634\u062f",              # "was measured"
        "\u062f\u06cc\u062f\u0647 \u0634\u062f"]                       # "was seen"

for name, lst in (("DEV", DEV), ("DISC", DISC), ("EVID", EVID)):
    assert all(m for m in lst), (name, [m for m in lst if not m])

raw = io.open(ISS, encoding="utf-8").read()
nl = "\r\n" if "\r\n" in raw else "\n"
lines = raw.split(nl)

asked, disclosed, evidenced, silent = 0, [], [], []
for n, row in enumerate(lines, 1):
    if not row.startswith("| ") or chr(0x2705) not in row.split("|")[1]:
        continue
    cells = [c.strip() for c in row.split("|")]
    if len(cells) < 6 or not [d for d in DEV if d in cells[5]]:
        continue
    asked += 1
    ident = cells[1].replace(chr(0x2705), "").strip()
    if [d for d in DISC if d in row]:
        disclosed.append(ident)
    elif [e for e in EVID if e in row]:
        evidenced.append(ident)
    else:
        silent.append((ident, n))

print("closed rows whose ACCEPT asks for a device:      %d" % asked)
print("  disclose the open half in their own words:      %d" % len(disclosed))
print("  cite the device run inside the row:             %d" % len(evidenced))
print("  say neither -- the ask is unsupported in row:   %d" % len(silent))
print("  disclosed:", " ".join(disclosed))
print("  evidenced:", " ".join(evidenced))
print("  silent:  ", " ".join("%s(L%d)" % (a, b) for a, b in silent))
