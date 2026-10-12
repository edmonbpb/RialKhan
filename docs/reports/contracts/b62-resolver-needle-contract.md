# Contract: a resolver that could not resolve must never produce the internet sentence (register row B-62)

Controller owns the decision and every build. One implementer, one reviewer, no device work.

## The finding, measured 2026-10-13

`B-45` gave a silent resolver its own reason and its own sentence, and took the DNS verdict out of the
vision scanner's connectivity-marker list. One path was left: the marker list still contains the hand-typed
English literal `"unable to resolve host"`. Any message carrying that phrase -- and not carrying the Persian
label the classifier checks first -- still becomes `NoConnectivity`, whose sentence tells the user the
internet or the route to Google is unavailable. That is the accusation row B-45 exists to stop, arriving
through a door the fix forgot to close. The phrase is, by its own meaning, a name-resolution failure, so
the honest bucket for it is the resolver bucket, not the connectivity bucket.

## The change

1. In `ReceiptVisionScanner`, move that English literal out of `CONNECTIVITY_MARKERS` and make it a second
   needle for the DNS decision that already runs first. Keep the decision in the same place: after the
   sanction check and the 5xx check, before the marker scan.
2. Do not touch any Persian string. Reuse the reason and the sentence the previous delivery wired up; the
   new reason's wording is `AntiSanctionDns.DNS_FAILURE_HEADLINE_FA` by reference and stays that way.
3. Nothing else changes. No UI edit, no new screen text, no Gradle change, no new file in main.

## The guard

Extend the existing vision-scanner test class in `app/src/test/.../domain/vision/` with a case that builds
a message containing ONLY that English phrase -- the literal is already in the production file, so read it
from there or reference the constant, do not retype it from memory -- and asserts:

- the reason chosen for it is the resolver reason, not the connectivity reason;
- the sentence for that reason contains `AntiSanctionDns.DNS_FAILURE_HEADLINE_FA` and does not contain
  `AntiSanctionDns.INTERNET_OUTAGE_CLAIM_FA`;
- a genuine connectivity shape (for example the timeout label) still gets the connectivity reason, so this
  cannot become a blanket "everything is a DNS problem".

## Rules

- No Gradle, no build, no device, no install. The controller runs every build and every break.
- Never type Persian or Arabic. If a needed string is not reachable as a constant, stop and report.
- No source line-number citation of any kind -- a file name, then a colon, then a number -- in comments,
  commit message or report. Name symbols. The doc citation gate audits this file and every document it
  points at, and a contract that writes the shape it forbids fails that gate on its own first day.
- One commit. Plain English message: what the hole was and why this closes it.
- Report: the files touched, the assertions quoted from disk, and the one-line deliberate break you predict
  will redden the new case. Do not run it.
