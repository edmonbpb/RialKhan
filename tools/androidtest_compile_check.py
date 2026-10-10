#!/usr/bin/env python3
"""Fail when the instrumented (androidTest) lane does not compile.

Only the unit lane was gated, so a broken androidTest source sat behind a green
:app:testDebugUnitTest for an unknown time: on 2026-10-11 :app:compileDebugAndroidTestKotlin
failed on master because the SAVE_BUTTON declaration in HistoryPersistenceTest.kt had lost its
prefix, and no check ever ran the instrumented lane to notice. This is that gate.

    python tools/androidtest_compile_check.py    # exit 1 if the instrumented lane does not compile

It prints the compiler's own error lines when it fails, because a gate that only says "failed"
leaves the reader to reproduce the failure by hand. Gradle's own BUILD line is echoed with the
task outcome (EXECUTED, UP-TO-DATE or FROM-CACHE) so a cached green is never mistaken for a
fresh one. Output is ASCII only; the compiler's Persian string literals are never re-emitted.

This check proves the lane COMPILES. It runs no test and needs no device.
"""
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]
TASK = ":app:compileDebugAndroidTestKotlin"
PREFIX = "> Task " + TASK
MARKERS = ("e: ", "error:", "FAILURE:", "BUILD FAILED")


def run():
    # The launcher is invoked by name, never by absolute path: this repository sits under a path
    # with a space in it, and cmd.exe refuses a quoted absolute path here.
    if sys.platform == "win32":
        args = ["cmd.exe", "/d", "/s", "/c", "gradlew.bat " + TASK + " --console=plain"]
    else:
        args = ["./gradlew", TASK, "--console=plain"]
    return subprocess.run(args, cwd=str(REPO), capture_output=True, text=True,
                          errors="replace")


def main():
    proc = run()
    lines = ((proc.stdout or "") + (proc.stderr or "")).splitlines()
    task_line = next((l.strip() for l in lines if l.strip().startswith(PREFIX)), "")
    outcome = task_line[len(PREFIX):].strip() if task_line else "(task line not reached)"
    outcome = outcome or "no suffix -> task really executed"
    build = next((l.strip() for l in lines
                  if "BUILD SUCCESSFUL" in l or "BUILD FAILED" in l), "(no BUILD line)")
    errors = [l.strip() for l in lines if any(m in l for m in MARKERS)]
    if proc.returncode == 0 and "BUILD SUCCESSFUL" in build:
        print("androidTest lane compiles")
        print("  task outcome  " + outcome)
        print("  " + build)
        print("  NOTE: compiling is not running. No test was executed and no device was used.")
        return 0
    print("androidTest lane DOES NOT COMPILE  (gradle exit " + str(proc.returncode) + ")")
    print("  task outcome  " + outcome)
    print("  " + build)
    print("  compiler lines: " + str(len(errors)))
    for line in errors[:40]:
        print("  " + line)
    return 1


if __name__ == "__main__":
    sys.exit(main())
