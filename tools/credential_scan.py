#!/usr/bin/env python3
"""Count, never print: how often each value of the owner's credential file appears in the repository.

Writes docs/reports/raw/leak-01-credential-scan.txt. The output contains counts and file paths only;
the password values themselves are never echoed, hashed for display, or truncated into the report.
"""
import datetime
import os
import subprocess
from pathlib import Path

REPO = Path(__file__).resolve().parents[1] if __package__ else Path("C:/Users/edmon/Desktop/rial kahn repo-qoder")
# Both paths are overridable so the scanner itself can be falsified against a DUMMY credential file,
# without ever writing a real password into any file on this machine.
ENVFILE = Path(os.environ.get("RK_CRED_FILE", "C:/Users/edmon/Desktop/rial-kahn-keystore/credentials.env"))

values = {}
for line in ENVFILE.read_text(encoding="utf-8", errors="replace").splitlines():
    if "=" in line and not line.startswith("#"):
        k, v = line.split("=", 1)
        values[k.strip()] = v.strip()

tracked = subprocess.run(["git", "ls-files"], cwd=REPO, capture_output=True, text=True, encoding="utf-8").stdout.splitlines()
secret = ["KEYSTORE_PASSWORD", "KEY_PASSWORD", "STORE_PASSWORD", "KEYSTORE_KEY_PASSWORD"]

lines = ["Credential scan - how often each value of the owner's credentials.env appears in tracked files.",
         "Measured %s by the controller. Counts only; no value is printed here or anywhere in this file."
         % datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
         "Scope: the working-tree bytes of every file git tracks (%d files), read as bytes." % len(tracked), ""]

hits = {}
for name in values:
    needle = values[name].encode("utf-8")
    if not needle:
        continue
    found = []
    for rel in tracked:
        f = REPO / rel
        try:
            if needle in f.read_bytes():
                found.append(rel)
        except OSError:
            pass
    hits[name] = found

lines.append("THE TWO PASSWORDS - these are the secrets, and they are the subject of the claim under test:")
for name in secret:
    if name in values:
        f = hits.get(name, [])
        lines.append("  %-22s occurrences_in_tracked_files=%d  files=%s" % (name, len(f), ", ".join(f) if f else "(none)"))
lines.append("")
lines.append("THE NON-SECRETS - a file path and a key alias. They are nameable and already appear in the ledger;")
lines.append("that is why the earlier sentence 'none of the four values was ever printed' was wrong and was retracted:")
for name in ("KEYSTORE_PATH", "KEYSTORE_ALIAS"):
    if name in values:
        f = hits.get(name, [])
        lines.append("  %-22s occurrences_in_tracked_files=%d" % (name, len(f)))
        for rel in f:
            lines.append("      %s" % rel)
password_hit = {n: hits.get(n, []) for n in secret if n in values}
leaked = sorted({n for n, f in password_hit.items() if f})

# --- history: the working tree can be clean and an old commit still carry the value -------------
# One streaming pass over the UNIQUE blobs reachable from every ref, instead of 189 `git grep` runs.
# The needles travel as bytes inside this process: they are never put on a command line (argv is
# readable by other processes on the machine) and never written to the report.
hist = {n: set() for n in secret if values.get(n)}
revs = subprocess.run(["git", "rev-list", "--all"], cwd=REPO, capture_output=True, text=True).stdout.split()
objs = subprocess.run(["git", "rev-list", "--objects", "--all"], cwd=REPO,
                      capture_output=True, text=True, encoding="utf-8").stdout.splitlines()
path_of = {}
for ln in objs:
    sha, _, p = ln.partition(" ")
    if sha and p:
        path_of.setdefault(sha, p)
chk = subprocess.run(["git", "cat-file", "--batch-check"], cwd=REPO,
                     input="\n".join(path_of), capture_output=True, text=True).stdout.splitlines()
blobs = [ln.split()[0] for ln in chk if len(ln.split()) >= 2 and ln.split()[1] == "blob"]
needles = {values[n].encode("utf-8"): n for n in hist}
# subprocess.run(input=...) drains stdout on a second thread. Writing stdin and reading stdout in
# sequence here deadlocks as soon as the object store is bigger than the pipe buffer (~64 KiB);
# that is exactly what happened on the first version of this block, on a 119 MiB store.
payload = ("\n".join(blobs) + "\n").encode()
run = subprocess.run(["git", "cat-file", "--batch"], cwd=REPO, input=payload, capture_output=True)
data = run.stdout
i = 0
while i < len(data):
    nl = data.index(b"\n", i)
    parts = data[i:nl].split()
    i = nl + 1
    if len(parts) < 3 or parts[1] != b"blob":
        continue
    size = int(parts[2])
    body = data[i:i + size]
    i += size + 1
    for needle, name in needles.items():
        if needle in body:
            hist[name].add(path_of.get(parts[0].decode(), "(unknown path)"))
hist = {n: sorted(f) for n, f in hist.items()}

lines.append("")
lines.append("HISTORY - the same two values, searched across every commit reachable from every ref")
lines.append("  commits_scanned=%d (git rev-list --all), unique blob objects searched=%d"
             % (len(revs), len(blobs)))
for name in hist:
    f = hist[name]
    lines.append("  %-22s occurrences_in_history=%d  files=%s"
                 % (name, len(f), ", ".join(f) if f else "(none)"))
hist_leak = sorted({n for n, f in hist.items() if f})

lines.append("")
lines.append("VERDICT - derived from the counts above, not asserted:")
if leaked or hist_leak:
    lines.append("  LEAK: a password value was found -> working tree: %s | history: %s"
                 % (", ".join(leaked) or "(none)", ", ".join(hist_leak) or "(none)"))
    lines.append("  The claim 'the passwords were never printed' does NOT hold. Stop and report to the owner.")
else:
    lines.append("  Both password values were searched for in %d tracked files and in all %d commits,"
                 % (len(tracked), len(revs)))
    lines.append("  and found in none of either, so 'the passwords were never printed into the repository'")
    lines.append("  holds for the working tree AND for the history.")
lines.append("  Scope limit, stated so it is not over-read: git-IGNORED files (build outputs under */build,")
lines.append("  .qoder/, the root .env) were not searched. They cannot be committed, and the root .env holds")
lines.append("  the model key, which is the owner's own file and is deliberately excluded from git.")
lines.append("  The path and the alias are non-secrets and are present by design; the claim about them was")
lines.append("  corrected in docs/STEPS.md row 08, in docs/reports/raw/rel-07-signed-release-verify.txt and in rel-09.")
keymaterial = [rel for rel in tracked if rel.endswith((".jks", ".keystore", ".env"))]
namedonly = [rel for rel in tracked if "credential" in rel.lower()]
lines.append("  Key-material files tracked (keystore / .env) -> %d: %s"
             % (len(keymaterial), ", ".join(keymaterial) if keymaterial else "(none)"))
lines.append("  Files whose NAME merely contains 'credential' (source and reports, no key material) -> %d: %s"
             % (len(namedonly), ", ".join(namedonly) if namedonly else "(none)"))
lines.append("")
out = Path(os.environ.get("RK_LEAK_OUT", str(REPO / "docs/reports/raw/leak-01-credential-scan.txt")))
out.write_bytes(("\r\n".join(lines)).encode("utf-8"))
print("wrote", out, out.stat().st_size, "bytes")
for name in secret:
    if name in values:
        print("password %-22s hits=%d" % (name, len(hits.get(name, []))))
print("path hits=%d alias hits=%d" % (len(hits.get("KEYSTORE_PATH", [])), len(hits.get("KEYSTORE_ALIAS", []))))
raise SystemExit(1 if (leaked or hist_leak) else 0)
