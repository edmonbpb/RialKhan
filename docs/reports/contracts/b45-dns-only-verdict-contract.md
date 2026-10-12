# Contract: a DNS-only failure must stop accusing the internet (register row B-45)

Owner of the decision: the controller. Implementer: one agent, one worktree, one commit.
Reviewer: one read-only agent. Builds: controller only, always. This file is the only statement of
the requirement -- read it, do not restate it.

## What is broken, measured on 2026-10-12 by the controller (line numbers deliberately NOT given)

A device whose anti-sanction DNS servers never answer, while HTTPS port 443 to
`generativelanguage.googleapis.com` is open, is told by this app that the internet or the route to
Google is unavailable. The chain, in symbols:

- `AntiSanctionDns.resolve` throws an `IOException` whose message is `dnsFailureMessage(dnsIps)`.
  Because no `port443Reachable` argument is passed, that function takes the branch that returns the
  neutral headline `DNS_FAILURE_HEADLINE_FA`. **That part is correct and must not be changed.**
- `GeminiClient` builds its user-facing `errorMessage` by prefixing `probeFailureLabelFa(...)` of the
  transport verdict, so a DNS failure's message carries the DNS label.
- `ReceiptVisionScanner.classifyVisionFailure` tests the message against `CONNECTIVITY_MARKERS`, which
  includes `probeFailureLabelFa(GeminiProbeVerdict.DnsResolutionFailed)`. So the DNS-only case returns
  `VisionUnavailableReason.NoConnectivity`.
- `UNAVAILABLE_MESSAGES_FA[NoConnectivity]` is the sentence claiming the internet or the route to Google
  is not available. `ScanScreen` renders `messageFa` as its own `NoticeBanner`, and the true, neutral
  headline is pushed into a `detailFa` prefixed as technical detail.

The register's acceptance clause for this row says no banner may claim the internet is unavailable
unless the 443 probe itself failed. That is violated. The row is open again as of 2026-10-12.

## The change, in this exact shape

1. Add one case to the `VisionUnavailableReason` enum, named `DnsBlocked`.
2. Give it a sentence in `UNAVAILABLE_MESSAGES_FA` **by reusing an existing Persian constant, not by
   writing any Persian**: use `DNS_FAILURE_HEADLINE_FA` from `AntiSanctionDns` (or, if the module
   boundary forbids that import, reuse whatever Persian constant already names the same fact inside the
   vision file). If neither is reachable, STOP and report -- do not author RTL text.
3. Add the branch the compiler will demand in every exhaustive `when` over the reason: the sentence map
   and the `remedy()` function. Reuse an existing remedy pair; invent no new user action and no new
   string.
4. In `classifyVisionFailure`, decide `DnsBlocked` from the DNS label BEFORE the connectivity-marker
   test, and remove `GeminiProbeVerdict.DnsResolutionFailed` from `CONNECTIVITY_MARKERS` so a DNS-only
   verdict can never fall through to `NoConnectivity`. Do not reorder the sanction and server-code checks
   that come first.
5. Nothing else changes. No new file in main, no UI change, no screen change, no Gradle change.

## The guard, which is the point of the exercise

A JVM unit test in `app/src/test/.../domain/vision/` (extend the existing vision scanner test class if
it is a natural fit; a new class otherwise). It must:

- build the message the production path really produces -- by calling `probeFailureLabelFa` with
  `GeminiProbeVerdict.DnsResolutionFailed`, never by typing a Persian or English string from memory --
  and pass it through `classifyVisionFailure`;
- assert the reason is `DnsBlocked`;
- assert the sentence chosen for `DnsBlocked` is not the sentence chosen for `NoConnectivity`, and does
  not contain the internet-accusation text -- compared against `UNAVAILABLE_MESSAGES_FA` values already
  in the file, so no literal has to be typed;
- assert at least one true-connectivity verdict (for example `TimedOut`) still maps to
  `NoConnectivity`, so the fix cannot become a blanket silence.

No test may assert on Persian it retypes. Any expected string must be read from the constants. Two
constants already exist for exactly this assertion and are the ones to use: `DNS_FAILURE_HEADLINE_FA`
(the measured, neutral fact) and `INTERNET_OUTAGE_CLAIM_FA` (the accusation), both public consts in the
`AntiSanctionDns` companion. Assert the new reason's sentence contains the first and does not contain
the second -- that is a guard which cannot be satisfied by a string retyped from memory.

## Rules of this repository that bind you

- Do not run Gradle, do not build, do not install, do not touch a device. The controller runs every
  build, one at a time.
- Do not put a source line-number citation (a file name, a colon, a number) in prose you write --
  source comments, commit message, your report. Name symbols instead. A gate in this repo audits doc
  line pins, and this very file is one of the documents it reads.
- Do not edit any file outside the set assigned to you in your prompt, and never write into the main
  checkout at `C:\Users\edmon\Desktop\rial kahn repo-qoder` -- only your own worktree.
- One commit, message in plain English saying what was wrong and why this fixes it, no marketing.
- Your report is intent, not evidence: list the files you changed, the assertions your test makes, and
  the one-line break you expect to redden it (the controller will run it, not you).
