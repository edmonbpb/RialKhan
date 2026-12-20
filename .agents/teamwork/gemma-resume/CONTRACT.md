# Gemma resumable download + smart device advisor — Team Contract

Repo root: `C:\Users\edmon\Desktop\rial kahn repo-qoder`, branch `master`.
Plan (source of truth): `docs/superpowers/plans/2026-12-20-gemma-resume-download-and-device-advisor.md`

Every implementer MUST first read:
1. This contract.
2. The plan file above — specifically the `Global Constraints`, `Review Focus`, `File Structure`, and the single Task section named in the dispatch.

## Rules for every implementer

- Touch ONLY the files listed under your task's `Files:` block. Do not edit any other file,
  except ticking the `- [ ]` checkboxes of **your own task only** in the plan file.
- Do NOT run any `git` command (no add, commit, status, checkout, stash). The controller commits.
- Do NOT run adb, emulator, or any device/hardware command. Do NOT run `connectedAndroidTest`.
- Do NOT dispatch further subagents.
- Use TDD as the plan orders: write/extend the tests first, run the narrow gradle test command
  from the plan step, confirm FAIL for the right reason, then implement, then rerun to PASS.
  Gradle is invoked one process at a time only:
  `.\gradlew.bat :app:testDebugUnitTest --tests "<FQCN>" --offline --no-configuration-cache`
- If a pre-existing test breaks because of your change, fix it only if it is in your `Files:`
  block; otherwise stop and report the conflict instead of editing out-of-scope files.
- Persian copy must obey RTL rules: never Arabic `ي` (U+064A), `ك` (U+0643), or `ة` (U+0629).
  Prefer `\uXXXX` escapes where the plan or existing tests use them.
- Keep all existing public signatures, WorkManager `KEY_*` constants, `ExistingWorkPolicy.KEEP`,
  and every source-guard needle in the existing tests intact.
- `minSdk = 24`: do not use `java.nio.file.Files` or API 26+ APIs unguarded.
- Zero new Gradle dependencies. Never invent SHA-256 values. Never enable direct download for
  gated models (`requiresHuggingFaceAccess = true`, `sha256 = ""`).
- Keep code compact and match the existing file style (KDoc comments in English where the files
  use them, Persian only for user-facing strings).
- Final report must include: files changed (exact paths), what was implemented, the exact gradle
  test commands run and their pass/fail counts, and anything you could not do. If a test could
  not be made green, say so plainly with the failing output; do not claim success without it.

## Shared design notes (from the plan's Review Focus)

1. Remote revision changed mid-download (different ETag/Last-Modified/Content-Range total ≠
   `spec.sizeBytes`): discard stale `.part` + `.part.meta`, reset to 0, download cleanly.
2. Resume-aware storage check subtracts `partialBytes` before comparing with `freeStorageBytes`.
3. HTTP `416` with `offset > 0`: discard `.part` + `.part.meta` and restart cleanly / fail retryable.
   HTTP `200` with `offset > 0`: truncate `.part`, report 0 progress, rewrite from 0.
4. Restart / empty WorkManager queue with `.part > 0`: UI shows `DownloadStatus.Paused` with exact
   saved bytes/percent, «ادامه دانلود» and «پاک‌کردن فایل ناقص».
5. Non-`arm64-v8a`, low RAM (`isLowMemory` / very low availMem), or no storage for any directly
   downloadable model: `recommendBestModel` returns `recommendedModelId = null` with Persian
   explanation and concrete warnings.
6. Open catalog rule: all four `GemmaModelCatalog.ALL` entries stay visible; advisory only.
