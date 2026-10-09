#!/usr/bin/env python3
"""Dump the handset's current screen, prove it is our app, and print the tree with tap centres.

Read-only on the device except for writing /sdcard/ui.xml, which it removes again. Every QA claim in
docs/reports/raw/qa-*.txt comes from what this prints, so the parsing lives in one place instead of
being retyped per screen.

  python tools/qa_screen.py qa-04-main
"""
import os
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
RAW = REPO / "docs" / "reports" / "raw"
# QA_SERIAL overrides the pin for a device the owner has named for this run (2026-10-09: the LDPlayer
# emulator). The UFI modem 6517e41c is never a target, with or without the override.
SERIAL = os.environ.get("QA_SERIAL", "R58X30GS9QJ")
PKG = "com.rialkhan.app"
ADB = Path("C:/Users/edmon/AppData/Local/Android/Sdk/platform-tools/adb.exe")

name = sys.argv[1] if len(sys.argv) > 1 else "qa-screen"
# --tap N taps the Nth entry of the TAPPABLE list printed for the CURRENT screen. The focus is checked
# twice, immediately before the input, because a swipe once sent its gesture to the owner's Twitter after
# they picked the phone up mid-run: an unguarded tap on a person's device is not a harmless test action.
TAP_AT = None
if "--tap" in sys.argv:
    TAP_AT = int(sys.argv[sys.argv.index("--tap") + 1])
out = RAW / (name + ".xml")
RAW.mkdir(parents=True, exist_ok=True)


def focus():
    r = adb("shell", "dumpsys", "window")
    for line in r.stdout.decode("utf-8", "replace").splitlines():
        if "mCurrentFocus" in line:
            return line.strip()
    return "(no mCurrentFocus line)"


def ours():
    return PKG in focus()


import os

ENV = dict(os.environ, MSYS_NO_PATHCONV="1")


def adb(*args, binary=False):
    return subprocess.run([str(ADB), "-s", SERIAL] + list(args), capture_output=True, env=ENV)


adb("shell", "cmd", "statusbar", "collapse")
adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
pulled = adb("exec-out", "cat", "/sdcard/ui.xml")
out.write_bytes(pulled.stdout)
adb("shell", "rm", "-f", "/sdcard/ui.xml")

data = pulled.stdout
if len(data) < 2000:
    print("EMPTY DUMP (%d bytes): screen off, mid-transition, or a mangled path" % len(data))
    raise SystemExit(2)
if PKG.encode() not in data:
    print("NOT OUR APP: %d bytes, no node names %s. Check mCurrentFocus before reading anything into this."
          % (len(data), PKG))
    raise SystemExit(3)

if b"<!DOCTYPE" in data or b"<!ENTITY" in data:
    print("REFUSED: the dump declares a DTD or an entity; uiautomator output should not.")
    raise SystemExit(4)
root = ET.fromstring(data)
nodes = list(root.iter("node"))


def box(n):
    b = n.attrib.get("bounds", "").replace("][", ",").strip("[]")
    try:
        x1, y1, x2, y2 = [int(v) for v in b.split(",")]
    except ValueError:
        return None
    return x1, y1, x2, y2


def centre(n):
    b = box(n)
    return "?,?" if not b else "%d,%d" % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)


print("dump: %s  bytes=%d  nodes=%d" % (out.name, len(data), len(nodes)))
empty = [n for n in nodes if (lambda b: b and b[2] <= b[0] or b[3] <= b[1])(box(n))]
if empty:
    print("EMPTY-BOUNDS NODES (%d) - a semantics hit on one of these is a green with no content:" % len(empty))
    for n in empty[:6]:
        print("   ", n.attrib.get("class"), repr(n.attrib.get("text", ""))[:30], n.attrib.get("bounds"))

print("\nTAPPABLE (clickable or long-clickable):")
tappables = [n for n in nodes
             if n.attrib.get("clickable") == "true" or n.attrib.get("long-clickable") == "true"]
for i, n in enumerate(tappables):
    kids = [k.attrib.get("text", "").strip() for k in n.iter("node") if k.attrib.get("text", "").strip()]
    label = kids[0] if kids else (n.attrib.get("content-desc", "").strip() or "(no text under it)")
    print("  [%2d] %-16s center=%-11s %-28s %s" % (i, n.attrib.get("class", "").split(".")[-1],
                                                   centre(n), label[:28], n.attrib.get("bounds")))

if TAP_AT is not None:
    if not (0 <= TAP_AT < len(tappables)):
        print("REFUSED: --tap %d is outside the 0..%d list" % (TAP_AT, len(tappables) - 1))
        raise SystemExit(5)
    if not ours():
        print("REFUSED: foreground is not %s, sending no input. focus=%s" % (PKG, focus()))
        raise SystemExit(6)
    b = box(tappables[TAP_AT])
    x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    if not ours():
        print("REFUSED: focus changed between the check and the tap")
        raise SystemExit(6)
    print("\nTAP [%d] at %d,%d  (focus just verified: %s)" % (TAP_AT, x, y, focus()))
    adb("shell", "input", "tap", str(x), str(y))
    import time
    time.sleep(4)
    print("focus after tap: %s" % focus())

print("\nTEXT ON SCREEN:")
for n in nodes:
    t = n.attrib.get("text", "").strip()
    d = n.attrib.get("content-desc", "").strip()
    if not (t or d):
        continue
    print("  %-14s ctr=%-11s %s" % (n.attrib.get("class", "").split(".")[-1], centre(n),
                                    (t or ("[desc] " + d))[:88]))
