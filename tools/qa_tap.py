#!/usr/bin/env python3
"""Tap one thing on the handset by its visible label, with the focus checked at the moment of input.

  python tools/qa_tap.py "ذخیره در تاریخچه"
  python tools/qa_tap.py --dump-only
  python tools/qa_tap.py --list

Coordinates go stale between a dump and a press - two presses in the drive-01 run were re-sent because
the tree had moved under a remembered number - so the label is the address here. A clickable ancestor
of the matching text node is what actually gets tapped. Before every gesture mCurrentFocus is re-read
and the tap is refused if the foreground is not our package, because a swipe once reached the owner's
Twitter after they picked the phone up.

Read-only apart from the tap itself and a /sdcard/ui.xml scratch file it deletes.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SERIAL = os.environ.get("QA_SERIAL", "R58X30GS9QJ")
PKG = "com.rialkhan.app"
ADB = "C:/Users/edmon/AppData/Local/Android/Sdk/platform-tools/adb.exe"
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")
EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
MASK = "<نشانیِ حسابِ مالک>"


def adb(*args):
    return subprocess.run([ADB, "-s", SERIAL] + list(args), capture_output=True, env=ENV)


def focus():
    out = adb("shell", "dumpsys", "window").stdout.decode("utf-8", "replace")
    return next((l.strip() for l in out.splitlines() if "mCurrentFocus" in l), "(none)")


def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    raw = adb("exec-out", "cat", "/sdcard/ui.xml").stdout
    adb("shell", "rm", "-f", "/sdcard/ui.xml")
    if len(raw) < 1500 or PKG.encode() not in raw:
        return None, len(raw)
    if b"<!DOCTYPE" in raw or b"<!ENTITY" in raw:
        raise SystemExit("REFUSED: the dump declares a DTD or entity")
    root = ET.fromstring(raw)
    parents = {child: parent for parent in root.iter("node") for child in parent}
    return list(root.iter("node")), len(raw), parents


def box(n):
    m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n.attrib.get("bounds", ""))
    return tuple(int(v) for v in m.groups()) if m else None


def own_text(n):
    return (n.attrib.get("text") or n.attrib.get("content-desc") or "").strip()


def pressable(nodes, parents, node):
    """The node itself if it is clickable, else its nearest clickable ancestor, else the node.

    In Compose the label is usually a non-clickable TextView inside the clickable container, so
    tapping the text centre is right but reporting it as "the button" would not be.
    """
    cur, parent = node, parents.get(node)
    while parent is not None:
        if parent.attrib.get("clickable") == "true":
            return parent, True
        cur, parent = parent, parents.get(parent)
    return node, False


def main():
    args = sys.argv[1:]
    listing = "--list" in args
    dump_only = "--dump-only" in args
    label = None
    for a in args:
        if not a.startswith("--"):
            label = a if label is None else label + " " + a

    nodes, size, parents = tree()
    if nodes is None:
        print("REFUSED: dump too small or not our package (%d bytes). focus=%s" % (size, focus()))
        return 3
    if dump_only:
        for n in nodes:
            t = own_text(n)
            if t:
                print("  -", EMAIL.sub(MASK, t)[:120])
        return 0

    cands = [n for n in nodes if label and (label in own_text(n))]
    if not cands:
        print("NO MATCH for %r. clickable labels on screen:" % label)
        for n in nodes:
            if n.attrib.get("clickable") == "true":
                print("   [clickable]", EMAIL.sub(MASK, own_text(n))[:60])
        print("   [text nodes]")
        for n in nodes:
            if own_text(n):
                print("   ", EMAIL.sub(MASK, own_text(n))[:60])
        return 4

    target = cands[0]
    if len(cands) > 1:
        print("AMBIGUOUS: %d nodes contain %r; refusing to guess:" % (len(cands), label))
        for n in cands:
            print("   ", EMAIL.sub(MASK, own_text(n))[:60], n.attrib.get("bounds"), "clickable=%s" % n.attrib.get("clickable"))
        return 5

    b = box(target)
    if not b or b[2] <= b[0] or b[3] <= b[1]:
        print("REFUSED: the match has empty bounds, so a tap would hit nothing: %r" % label)
        return 6
    holder, was_found = pressable(nodes, parents, target)
    hb = box(holder)
    x, y = (hb[0] + hb[2]) // 2, (hb[1] + hb[3]) // 2
    if not was_found:
        print("note: no clickable container above %r; tapping the label centre, which is where the "
              "button is drawn (%s)" % (EMAIL.sub(MASK, label), target.attrib.get("bounds")))

    f = focus()
    if PKG not in f:
        print("REFUSED: foreground is not %s, sending no input. focus=%s" % (PKG, f))
        return 7
    print("TAP %r at %d,%d  (focus verified just now)" % (EMAIL.sub(MASK, label), x, y))
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(2.5)
    print("focus after tap:", focus())
    return 0


if __name__ == "__main__":
    sys.exit(main())
