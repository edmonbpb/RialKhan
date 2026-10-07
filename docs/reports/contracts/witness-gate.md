# Contract: the durable witness gate for the issue register

Owner: orchestrator. Read this file first. Do not re-derive the requirement from anywhere else.

## Why this exists

`docs/ISSUES.md` is a table of issue rows. A closed row carries a check mark in its first cell.
Most closed rows name the artifact that proves them: a raw evidence file under
`docs/reports/raw/`, or a test class, or a device command. Nothing on this machine checks that
those names point at anything real. A row can claim a witness file that was never written and
nothing complains. That is the hallucination this gate closes.

The controller measured the current state by hand on 2026-10-07, with the criterion below:

  closed rows                        70
  open rows                          10
  raw-report paths named             43   all present
  test/probe class names named        32   all present
  references pointing at nothing       0

Those numbers are the acceptance check for item 1. If your script prints different numbers, the
script is wrong, not the register. Say so instead of adjusting the numbers.

## The criterion, exactly

A row is CLOSED if and only if its first table cell contains the check-mark character U+2705.
The check mark is inside that cell, e.g. `| B-1 U+2705 |`, not in a cell of its own.

For every CLOSED row, collect:
  a) every substring matching `docs/reports/raw/[A-Za-z0-9._-]+`;
  b) every word matching `[A-Z][A-Za-z0-9]*(Test|Probe)` that looks like a class name.

Each collected name must resolve inside the MAIN working tree:
  - a raw path must exist as that exact repo-relative path;
  - a class name must match some file whose path ends with `/<name>.kt`.

When indexing the tree, SKIP these directories entirely: `.git`, `build`, `.gradle`, `__pycache__`,
`.qoder`. Skipping `.qoder` matters: it holds throwaway agent checkouts, and a witness that exists
only in a discarded checkout must NOT count.

## Items (one commit each, in this order)

1. Create `tools/witness_audit.py`. It reads `docs/ISSUES.md`, applies the criterion above, and
   prints for every closed row its id and whether its named artifacts resolved. It exits 0 when
   every reference resolves, and exits 1 listing each unresolved one otherwise. It must print the
   four counts above so a human can compare them. Open `docs/ISSUES.md` with an explicit
   `encoding="utf-8"`; the file is Persian and the default codec on this host is cp1252, which
   crashes on it.
2. Add a `--selftest` flag to the same file. It runs the same logic over a small in-memory fixture: one closed row naming a report path that exists and one naming a path that does not. It must
   assert that the first resolves and the second is reported unresolved, and it must fail loudly if
   the unresolved one is NOT caught. This is the deliberate break: without the second row the test
   proves nothing, exactly as a test that cannot fail proves nothing. Run it, and record the output
   of both the failing and the passing state in a new file `docs/reports/raw/wgate-01-selftest.txt`.
3. Run the script against the real register and save the output verbatim to
   `docs/reports/raw/wgate-02-register-audit.txt`.

## Hard constraints

- DO NOT run Gradle, the Gradle wrapper, any Android build task, or adb. Python is fine and you are
  expected to run it: `cmd /c set PYTHONIOENCODING=utf-8&& python tools\witness_audit.py` is the
  working invocation on this host. The build and the device belong to the controller alone.
- Touch only `tools/witness_audit.py` and the two output files under `docs/reports/raw/`. Do NOT
  edit `docs/ISSUES.md`, `docs/STEPS.md`, or any `.kt` file.
- No new dependency. Standard library only. Python 3 is on PATH.
- Avoid writing Persian into anything you author. Output files may quote Persian lines from the
  register verbatim by copying them, but do not type new Persian text: typed Persian is corrupted
  in transit on this host and the integrity gate does not catch it.
- One commit per item, message saying why.
- Report the exact SHAs, the four counts your script printed, and anything you could not verify.

## What the controller does after you

- reruns the script himself and compares the four counts to the ones recorded here;
- runs `tools/rtl_integrity.py` on the files you touched;
- runs a read-only review.