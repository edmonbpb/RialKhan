# Contract: T-26 — pin the manual-converter scroll anchor

Owner: orchestrator. Read this file first; do not re-derive the requirement from the register.

## Why this work exists

`docs/ISSUES.md` row T-26 is one of only two closed rows the witness audit still reports as
unwitnessed. The fix it describes lives inside a Compose composable, so no JVM test can reach it:
the code has never been executed by a test, only read by one. This contract extracts the arithmetic
so it can be executed.

## What is already in the tree (do not redesign it)

`app/src/main/java/com/rialkhan/app/ui/screens/ManualInputScreen.kt`:

- lines 167-169 hold the remembered state: `scrollState`, `clusterHeightPx`, `clusterShift`.
- lines 170-182 are a `LaunchedEffect` that consumes a pending shift.
- lines 330-336 are an `onSizeChanged` on the result cluster that accumulates the shift.

The whole mechanism is two pure three-int rules:

  RULE A (what to accumulate)   previousHeight >= 0 && height != previousHeight
                                -> shift += height - previousHeight
  RULE B (what the offset becomes)  only when current > 0, (current + shift).coerceIn(0, maxValue)

Rule B is deliberately skipped at offset 0: there is nothing above the viewport to compensate for,
and pushing down there would be a jump of its own. That condition is the row, not an aside.

## Items (one commit each, in this order)

1. Lift RULE A and RULE B out of the composable into internal top-level functions in a small new
   file `app/src/main/java/com/rialkhan/app/ui/screens/ScrollAnchor.kt`. Call them from
   `ManualInputScreen.kt` so that the behaviour on screen is byte-for-byte the same. No other
   production behaviour may change.
2. Add `app/src/test/java/com/rialkhan/app/ui/screens/ScrollAnchorTest.kt` pinning both rules by
   value, not by source text. It must cover at minimum:
     - RULE A with previousHeight < 0 (the first measurement, which must contribute nothing),
     - RULE A with an unchanged height (must contribute nothing),
     - RULE A with a real growth and a real shrink,
     - RULE B at offset 0 with a non-zero shift (must stay 0),
     - RULE B clamped at the top when the shift is negative,
     - RULE B clamped at maxValue when the shift is positive,
     - RULE B in the middle (the ordinary case).
   Android-free and Robolectric-free: this host cannot fetch Robolectric jars.
3. Trim the KDoc at `ManualInputScreen.kt:162` (`scrollAnchorShift`; the trim has happened -- 163 names `anchoredScrollOffset` beside it) so it points at the two new functions by name
   instead of restating the arithmetic inline. Comments only in this commit.

## Hard constraints

- DO NOT run Gradle, any Gradle wrapper, any build, or adb. The controller owns the build and the
  device, one at a time. Two daemons on this machine has broken work before.
- DO NOT touch any file outside `ManualInputScreen.kt`, the new `ScrollAnchor.kt`, and the new test.
  In particular do not edit `docs/`, the register, or the ledger.
- DO NOT add a dependency. No new library, no new plugin.
- No Persian text in the files you touch. If a comment must mention a user-visible Persian string,
  copy the existing bytes from the file rather than retyping it.
- One commit per item, with a message that says why, not what.
- Report exactly what you changed and what you could not verify. An unverified claim is worse than
  an admitted gap.

## What the controller does after you (do not do it yourself)

- compiles, runs the whole unit suite, and reads the counts out of the JUnit XML;
- proves the new tests bite by deliberately breaking RULE B and watching them go red, then restores
  it and records the output;
- runs a read-only review;
- runs `tools/rtl_integrity.py` on anything you touched.