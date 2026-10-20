# Contract: the restore path must stop promising untouched data after it already replaced it

Written 2026-10-21 by the controller. Every agent on this delivery reads this file and follows it
literally. Numbers below were read off disk on 2026-10-21, not remembered.

## The defect, in one paragraph

Both restore routes wrap the destructive database transaction AND the work that runs after it in a
single `catch (error: Exception)`, and that catch prints a sentence claiming the user's current data
survived. Once the transaction has committed, the device already holds the incoming rows, so for any
throw after that line the sentence is false -- the user is told their data was kept when it was
replaced. The same catch also swallows `CancellationException`, so a routine coroutine cancellation
reports a restore failure too.

This is PROBLEMS_PLAN.md item 24, the bullet that begins "جملۀ شکست می‌گوید". It was recorded
2026-10-16 as "this one is not fixable by wording; either the post-commit work leaves the catch, or
..." and it is still open on disk today.

## The two live sites

| site | file | span | reached from |
|---|---|---|---|
| cloud restore | `app/src/main/java/com/rialkhan/app/auth/CloudBackupEngine.kt` | 230-276 | `MainViewModel` -> `cloudBackup` |
| local-file restore | `app/src/main/java/com/rialkhan/app/auth/GoogleDriveSyncManager.kt` | 739-751 | `MainViewModel.restoreBackupLocally` -> `restoreFromLocalFile` -> `importPayload` (line 672) |

Both carry the identical literal at CloudBackupEngine.kt:275 and GoogleDriveSyncManager.kt:749.
Neither literal is pinned by any test (grep for the sentence under `app/src/test` and
`app/src/androidTest` returns nothing), so changing them breaks nothing.

## The rule to implement

The transaction commit is the point of no return. Split each site into exactly two guarded regions:

1. **before the commit** -- nothing on the device has changed. Keeps the existing sentence,
   unchanged, verbatim.
2. **after the commit** -- the rows are already the incoming ones. Gets the new sentence below.

In both regions, rethrow `CancellationException` before the general `catch (error: Exception)`, so a
cancelled coroutine propagates instead of reporting a failed restore.

Nothing else changes: no new outcome type, no new screen, no database change, no behaviour change
for the success path.

## The two Persian constants (do not retype these -- paste the escape form)

Pre-swap, keeps its current meaning and current characters:

```
private const val RESTORE_FAILED_DATA_KEPT_FA =
    "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u0646\u0627\u0645\u0648\u0641\u0642\u0020\u0628\u0648\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062d\u0641\u0638\u0020\u0634\u062f\u0646\u062f"
```

Post-swap, new. Every one of its words was sliced out of a file that already owns it
(`کامل نشد` from `GoogleIdentityLauncher.kt`, the rest from the sentence above):

```
private const val RESTORE_FAILED_DATA_REPLACED_FA =
    "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u06a9\u0627\u0645\u0644\u0020\u0646\u0634\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062c\u0627\u06cc\u06af\u0632\u06cc\u0646\u0020\u0634\u062f\u0647\u200c\u0627\u0646\u062f"
```

Both are `private const val` inside the file's own `companion object` (or the file's existing private
top-level constants block, whichever that file already uses). Each file declares its own copy -- the
two routes are separate classes and the duplication is the shape the code is already in.

The message keeps the existing suffix shape: `"$CONSTANT: ${error.localizedMessage}"`.

## Test each delivery must add

Room and the network are not runnable on the JVM, so hold the rule the way
`app/src/test/java/com/rialkhan/app/auth/PreRestoreSnapshotPruningTest.kt` already holds its own --
slice the region out of the owning source file and assert on the text. A new test file per site,
named for what it guards, asserting all three of:

1. the sentence that promises the data survived appears only in a `catch` that closes **before** the
   `withTransaction` call, and the post-commit region's `catch` uses the replaced sentence;
2. a `catch (error: CancellationException)` with `throw error` sits in front of each general catch;
3. the two codepoint escapes above, rendered, are the exact strings the file now holds -- so a
   mistyped Persian character fails the build rather than reaching a screen.

Write the expected Persian in the test as the same `\u` escapes. Never paste Persian characters
through your own typing anywhere in either delivery.

## Falsification (the controller runs this, not you)

Each delivery must state which deliberate break reddens which named test, and the break must be
narrow: moving the post-commit work back inside the first `try` has to redden exactly the guard from
point 1 and nothing else.

## Hard limits for both agents

- Do not run Gradle. Do not build. Do not touch a device or `adb`. The controller owns all of that.
- Touch only the files assigned to you below. Do not edit the other site, `MainViewModel`, the
  register (`docs/ISSUES.md`), `docs/STEPS.md`, or this contract.
- Three numbered items, one commit-worthy outcome, no scope creep.
- Report the exact bytes you changed; the controller verifies against disk, not against your report.

## Ownership

- **Agent A** -- `CloudBackupEngine.kt` + its new test file. The cloud route. Its post-commit region
  is bigger: `mediaStore.clearAll()`, the `downloaded.forEach { attach / recordRemoteId }` loop, and
  the `backupFingerprintOf(...)` call that reads `getAll().first()` all sit after the transaction and
  must move with it. Keep the `missing` counter behaviour exactly as it is -- the comment at
  CloudBackupEngine.kt:249-254 explains why a refused `attach` counts as missing, and that is closed
  work with its own witnesses.
- **Agent B** -- `GoogleDriveSyncManager.kt` + its new test file. The local-file route. Its
  post-commit work is the single `mediaStore.reconcileWith(...)` call at line 746.
