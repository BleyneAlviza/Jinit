> **Documento histórico de planeamento (2026-12-10).** Não descreve o estado actual do projecto — ver `docs/BUILD-STATUS.md` para o estado presente.

# JInit 1.0.0 — Execution Plan (Final Engineering, Security Remediation, Release Preparation)

Date: 10-12-2026 · Repository: `BleyneAlviza/Jinit` · Target branch: `feat/1.0.0`
Target version: `1.0.0` · Release candidate: `v1.0.0-rc.1` · Status: **planning complete, execution in progress**

> This plan was created before any source modification, per Section 1 of the task.
> It is based on direct inspection of the local repository and the live GitHub state
> (read-only `git show`/`git ls-tree` against `origin/feat/1.0.0` plus `gh` queries).
> No stable `v1.0.0` release will be published until the owner's Linux manual test
> and the professor's Windows manual test both pass.

---

## 1. Current repository state (verified 10-12-2026)

| Item | Verified value |
|---|---|
| Local toplevel | `<directório local do clone>` |
| Remote | `origin https://github.com/BleyneAlviza/Jinit.git` (fetch/push) |
| GitHub account | `BleyneAlviza` (`gh auth status` OK, scopes gist/read:org/repo/workflow; token never printed beyond redacted form) |
| Repository visibility | **PRIVATE** (`gh repo view --json visibility` -> `PRIVATE`, `isPrivate:true`) |
| Default branch | `main` |
| Local branches | `feat/0.6.0` (current), `feat/autenticacao-0.4.0`, `feat/evolucao-0.3.0`, `feat/jinit-0.5.0`, `main`, `master` |
| Remote branches | `origin/feat/0.6.0`, `origin/feat/0.7.0`, `origin/feat/1.0.0`, `origin/feat/jinit-0.5.0`, `origin/fix/0.5.1-stabilizacao`, `origin/fix/0.5.2-java-compat`, `origin/main` |
| Tags / releases | **None** (`git tag -l` empty; `gh release list` empty) |
| Open PRs / issues | **None** |
| Branch protection | **None** on `main` or `feat/1.0.0` (API 404 "Branch not protected"); **no rulesets** (`[]`) |
| GitHub Actions | Enabled, `allowed_actions: all`, sha pinning not required |
| Collaborators | Owner only (`BleyneAlviza`) |
| Maven version on `feat/1.0.0` | `1.0.0-SNAPSHOT`, `maven.compiler.release=21` |
| `JInit.java` size on `feat/1.0.0` | **1045 lines** (confirms the additional architectural finding) |
| Workflows on `feat/1.0.0` | `.github/workflows/ci.yml`, `release.yml`, `security.yml` |
| Scripts | `build.sh/.ps1`, `install.sh/.ps1`, `install-remote.sh/.ps1`, `uninstall.sh/.ps1`, `update.sh/.ps1`, `package.sh`, `package-windows.ps1`, `test.sh` |

## 2. Current branch and commit (at plan creation)

- Current branch: `feat/0.6.0`
- Local HEAD: `545d58bbe219f5882e0715172ca7cf39368c3361` (`feat(release): preparar 0.6.0 ...`)
- `origin/feat/1.0.0` HEAD: `439217f12b2986661ff907df8c22e3b264872825`
  (`fix: preserve interrupt status when loading package catalog`)

## 3. Working-tree cleanliness and existing local modifications

- `git status --short --branch` -> `## feat/0.6.0...origin/feat/0.6.0` with **no entries**: working tree clean, no staged/unstaged/untracked changes at inspection time.
- No stash/backup is therefore needed for synchronisation. The only new file introduced
  by this plan itself is this document (untracked until committed on `feat/1.0.0`);
  `git switch` preserves untracked files, and the file does not exist on `feat/1.0.0`,
  so the sequence *write plan -> switch -> ff-only pull* is safe. If the tree becomes dirty
  at any later sync point, the Section 2 protocol (inspect, preserve, named stash, restore, verify) applies.

## 4. Local-versus-remote commit relationship

- Merge-base of local `feat/0.6.0` and `origin/feat/1.0.0` is local HEAD itself (`545d58b`):
  local `feat/0.6.0` is a strict ancestor of `origin/feat/1.0.0`.
- `HEAD..origin/feat/1.0.0` = **228 commits**; `origin/feat/1.0.0..HEAD` = **0**.
  There is **no divergence and no local-only commit to lose**. Synchronisation is a pure
  fast-forward: `git switch feat/1.0.0` (DWIM creates local tracking branch) followed by
  `git pull --ff-only origin feat/1.0.0`. Precondition check still required immediately
  before switching (clean tree, no same-name untracked file).

## 5. Latest successful CI and security workflow executions

All on `feat/1.0.0`, inspected via `gh run list` / `gh run view`:

| Run | Workflow | Conclusion | Jobs / notes |
|---|---|---|---|
| 48556383729 | CI | success | Linux/Windows x Java 21/25 packages + install/uninstall smoke tests |
| 48556383738 | security | success | CodeQL SAST, Gitleaks secret scanning, Trivy; artifacts `codeql-sarif`, `gitleaks-results.sarif`, `trivy-sarif`, `cyclonedx-sbom` |
| 48556198439 / ...442 | CI / security | success | after interrupt-propagation fix (50934bf) |
| 48556103919 / ...015 | CI / security | failure | docs commit 4b07a70 — fixed by 50934bf/439217f |
| 48556065682 / ...662 | CI / security | failure | wizard filter commit e2a6d3b — fixed |

Caveats to carry into remediation (not hidden):
- CodeQL annotations: *"Code scanning is not enabled for this repository"* and missing
  `security-events: read` permission — SAST ran but results cannot be published to the
  Security tab until code scanning is enabled (repository setting; see §10, may need owner action).
- Node.js 20 deprecation warnings for `actions/upload-artifact@v4` (forced to Node 24) — non-blocking.
- `docs/BUILD-STATUS.md` records run 48544871621 (142 tests, 0 failures, 1–5 skipped per platform) at older commit `6c1d812`; reports must be refreshed with actual final counts.

## 6. All outstanding development and release workstreams

1. **W0 — Synchronise** local repo to `origin/feat/1.0.0` (§2 of task).
2. **W1 — Full audit** of JInit CLI sources, Maven config, generators/templates,
   scripts, workflows, docs, tests (§3). Note: payment/webhook/Redis/modular behaviour
   lives in **generator templates** (`ProjectModuleGenerator.java`,
   `ArchitectureGenerator.java`, `ProjectTemplates.java`) that emit code into generated
   Spring Boot projects — findings 2, 3 (partly), 5, 6 must be fixed in those templates
   and regression-tested by generating + compiling projects, not only in JInit itself.
3. **W2 — Six mandatory findings** (§3.1) + `JInit.java` refactor (below).
4. **W3 — `JInit.java` refactor**: 1045 lines; extract cohesive components
   (bootstrap/dispatch, interactive menus, generation orchestration, start/doctor,
   install/update) without CLI behaviour change; characterization tests first.
5. **W4 — Release workflow hardening** (§4): fix `workflow_dispatch` version derivation
   (branch name must never become a Maven version), explicit validated version input,
   RC prerelease path, asset names `jinit-<v>-linux.tar.gz`, `jinit-<v>-windows-x64.zip`,
   `jinit-<v>-source.zip`, `SHA256SUMS.txt`, verify no `.env`/secrets packaged.
6. **W5 — Update mechanism audit + tests** (§5) in temp homes only.
7. **W6 — Documentation pass** (§6): README.md/.en, INSTALLATION, CLI_GUIDE,
   BUILD-STATUS, TEST_REPORT, SECURITY-SCOPE, OWASP-COVERAGE, CHANGELOG,
   plus new RC guides for owner (Linux) and professor (Windows) with pass/fail fields.
8. **W7 — Repository protection** (§7): attempt protection on `feat/1.0.0` using real
   check names (`Linux build and package (Java 21)` etc. from run 48556383729);
   private-repo plan limits documented if API refuses.
9. **W8 — Validation matrix** (§8): `mvn clean verify`, generated projects across
   architectures/languages/Java/Spring Boot/DB/Docker/auth, Linux+Windows runners.
10. **W9 — Commit/push in small workstream commits to `feat/1.0.0`, watch CI to
    completion, then prepare `v1.0.0-rc.1`** (§10). **No stable `v1.0.0`.**

## 7. The six mandatory findings (Section 3.1) — investigation & fix plan

### F1 — Critical: process timeout in `JavaToolchainManager.java`
Confirmed: line 136 `process.getInputStream().readAllBytes()` precedes
`waitFor(5, SECONDS)` at line 137 (second call site near line 113 uses 90s).
A hanging child blocks forever on the read; the timeout never fires.
**Fix:** start process -> drain stdout+stderr concurrently (bounded buffers, e.g.
cap retained bytes, discard overflow) -> `waitFor(timeout)` independently -> graceful
`destroy()` then `destroyForcibly()` -> close streams, cancel/finish drain tasks,
restore interrupt flag on `InterruptedException`, return structured result
(success / non-zero / timeout / interrupted / execution failure). No thread leaks:
use an executor that is always shut down, or plain daemon threads joined with bounds.
**Tests:** success, non-zero exit, never-finishing command (bounded return),
continuous stdout, continuous stderr, both streams full, interruption,
output-limit exceeded. Test commands must be portable (use the test JVM itself /
`java` helper or OS-appropriate commands guarded by `os.name`).

### F2 — Critical: payment idempotency (generated-project template)
`ProjectModuleGenerator` emits the payment module. Current flaw (per validation):
key reserved before gateway call; failure leaves permanent reservation; no state
machine, fingerprint, expiry, or replay.
**Fix (in template):** lifecycle `IN_PROGRESS -> SUCCEEDED | RETRYABLE_FAILURE |
PERMANENT_FAILURE | UNKNOWN` with key scoped to merchant/customer+operation,
SHA-256 request fingerprint, created/updated/expires timestamps, gateway reference,
stored success response for replay; atomic claim via DB unique constraint
(transactional check), same-key+different-fingerprint rejected, expired `IN_PROGRESS`
recoverable (only past expiry, only if not succeeded), stable provider idempotency
key across retries, UNKNOWN -> reconcile/query before re-charge.
**Tests (generated project + JInit generator tests):** first success, replay same key,
same key different payload, definitive failure then retry, timeout/unknown, expired
reservation, concurrent same-key, concurrent different-keys, restart persistence.
Use a fake/controllable gateway adapter in tests; document that no live provider
was exercised without credentials. Do not fake a production gateway.

### F3 — Critical: `.env` exposure / Redis credentials in diagnostics (`Doctor.java`)
Audit `.env` discovery, Redis checks, `ProcessBuilder`/shell use, logs, reports.
**Fix:** never print/source `.env` values; never pass Redis passwords as CLI args;
never shell-source untrusted `.env`; redact consistently; report presence only
(configured/missing), separate unauthenticated TCP reachability from authenticated
client check; authenticated check only via trusted Redis client with password from
process env/config props (not argv), never logged. Treat project files as untrusted.
**Tests:** fake distinctive secret values asserted absent from stdout/stderr/logs/
reports/`ProcessBuilder` args across: `.env` present, Redis creds configured, missing
creds, auth failure, malicious `.env` content, exception paths.

### F4 — Medium: symlink traversal in `start` execution (`mvnw`, launchers, scripts)
**Fix:** canonicalise project root once; resolve candidate (`toRealPath` where exists),
require `startsWith(root)` on the real path, inspect every path component for symlinks
escaping the root, require regular file, controlled working directory, no shell string
(`ProcessBuilder` argv array), re-resolve immediately before exec (TOCTOU mitigation).
Windows: `Files.isSymbolicLink` + reparse-point rejection where detectable; prefer
rejecting suspicious paths. **Tests:** normal in-project `mvnw`, in-tree symlink OK,
symlink escaping root rejected, parent-dir symlink escape rejected, missing script,
`..` traversal rejected, (CI Windows job) junction scenario where practical.

### F5 — Medium: webhook `eventId` collision / payload integrity (template)
**Fix (in template):** verify provider signature **before** trusting payload; persist
`(eventId, payloadFingerprint)` atomically (unique constraint); fingerprint = SHA-256
over a deterministic canonicalisation of the verified business payload (parsed fields,
not raw JSON whitespace); same ID + same fingerprint = replay (no side effects, return
provider-expected 2xx); same ID + different fingerprint = reject + security event/audit
record, never overwrite; concurrent delivery safe via constraint + transaction.
**Tests:** first valid, exact duplicate, same ID changed payload/business data,
invalid signature, concurrent duplicates, interruption, restart replay, retry semantics
with a fake provider harness. No real provider without credentials — documented.

### F6 — Medium: "modular" is not JPMS (`ArchitectureGenerator.java`)
Confirmed: no `module-info.java` in generated output; "modular" = packages +
`SharedKernel`. **Fix attempt:** generate real `module-info.java` per layer/module
(`requires`, selective `exports`/`opens`), compile generated project with JDK 21/25.
Spring Boot reflection (CGLIB/proxies) requires `opens ... to spring.core` etc.;
dependencies arrive as automatic modules — named modules `requires` them by automatic
name. **Honesty rule:** if a generated Spring Boot app cannot run reliably as JPMS
named modules with the supported Spring versions, ship the limitation explicitly:
document as package-modular with JPMS descriptors only where they compile and run,
verified by an actual generated-project build+test+startup in CI.
Superficial non-compiling descriptors are forbidden. **Tests:** descriptors present,
`requires`/`exports` sane, no cycles, `mvn verify` + startup of generated modular app.

### Adjacent — `JInit.java` refactor (1045 lines)
Characterize CLI behaviour first (`CliContractTest`, `--help/--version`, non-interactive
create, doctor/start dry-runs, i18n, exit codes), then extract cohesive components
(e.g. command dispatch, menu/wizard, generation orchestration, start/doctor command
handlers, update/install) keeping `JInit.main` thin. No new gratuitous interfaces,
no circular deps, no behaviour change. Re-run full suite + smoke comparisons.

## 8. Exact actions and commands planned

```bash
# W0 sync (preconditions: clean tree, no same-name untracked file)
git fetch origin --prune
git switch feat/1.0.0
git pull --ff-only origin feat/1.0.0
git status --short --branch && git rev-parse HEAD && git rev-parse origin/feat/1.0.0   # must match

# W1/W2 audit (read-only first)
grep -rn "TODO\|FIXME\|readAllBytes\|ProcessBuilder\|\.env" src/main/java | head -100

# W2 fixes + regression tests, then per-workstream:
mvn --batch-mode --no-transfer-progress clean verify

# W4 release workflow: validate version explicitly (fail fast on branch names),
# tag-only or explicit-version validation, RC prerelease flag when tag contains -rc.

# W9 publish candidate (only after all automated gates pass)
git tag -a v1.0.0-rc.1 -m "JInit 1.0.0 release candidate 1"   # after checking tag absence
git push origin v1.0.0-rc.1                                # NO force-push, NO stable v1.0.0
gh run watch <id> --repo BleyneAlviza/Jinit --exit-status  # inspect jobs/logs to completion
gh release view v1.0.0-rc.1 --repo BleyneAlviza/Jinit      # prerelease, assets + SHA256SUMS.txt
```

Forbidden throughout: `git reset --hard`, `git clean -fd`, force-push, merging into
`main`, printing secrets, executing untrusted `.env` content, weakening tests/CI to go green.

## 9. Dependencies between tasks

`W0 sync -> W1 audit -> W2 fixes (each with tests) -> W3 refactor (after characterization
tests; independent of F2/F5/F6 template work but re-verify after) -> W6 docs (after code
truth) -> W8 matrix -> W9 commits/push/tag`. W4 (release.yml) can proceed in parallel with
W2 but its end-to-end proof needs W2 green. W7 protection needs real check names from a
completed run (already known: run 48556383729). W5 updater tests need W4 asset naming frozen.
Manual gates (owner Linux, professor Windows) block only the stable release, not RC preparation.

## 10. Security risks and blockers

- **Private repo:** professor/external users cannot anonymously download release assets
  or use `install-remote`/update against this repo. RC guide must state this plainly;
  making the repo public or mirroring assets is an **owner approval gate** (§12).
- **CodeQL:** code scanning not enabled on repo — enable in Settings if owner approves
  (or accept local SARIF review). Never suppress findings.
- **JPMS vs Spring reflection** (F6) may limit true modularisation — honest limitation path defined.
- **No live payment/webhook/Redis credentials** assumed — isolated adapter tests + documented residual risk.
- **Windows junction/reparse** semantics differ from Linux symlinks (F4) — defence in depth + rejection bias.
- Token hygiene: `gh` token stays in keyring; never echoed into logs, commits, or release notes. 2FA status: inspect only; do not alter account security via undocumented methods.
- Existing history must be secret-scanned (Gitleaks in CI) **before** any future visibility change.

## 11. Rollback strategy

- Code: every workstream lands as small commits on `feat/1.0.0`; rollback = `git revert`
  of the offending commit(s) (never reset/force-push). Unpushed work can be dropped by
  checking out `origin/feat/1.0.0` after confirming cleanliness with the owner-visible diff.
- Release: RC tag is never moved/deleted without approval; a bad RC is superseded by a
  new `v1.0.0-rc.2`. Stable `v1.0.0` simply is not published until gates pass.
- Installer/updater: keep previous install until new binary passes `--version` +
  self-test; updater restores backup on failure (verify in W5 tests).
- Branch protection changes: revert via API to the prior (none) state only with owner knowledge.

## 12. Acceptance criteria (per stage)

| Stage | Done when |
|---|---|
| W0 | `HEAD == origin/feat/1.0.0`, clean tree, plan present |
| W1 | Audit notes cover all §3 areas; scaffold vs implemented classified honestly |
| F1 | Hang-equivalent test returns within bound; no leaked threads/processes; suite green |
| F2 | All §7/F2 test list green on generated project; duplicate-charge impossible in concurrency tests |
| F3 | Fake secrets absent from all outputs/args/reports in every test scenario |
| F4 | Escape attempts rejected pre-exec in tests (Linux + Windows CI); normal start works |
| F5 | Replay idempotent; conflicting payload rejected + audited; concurrency/restart tested |
| F6 | Generated modular project compiles/tests/starts **or** limitation documented with evidence; no fake descriptors |
| Refactor | CLI contract tests + smoke outputs unchanged; `JInit.java` focused on entry/orchestration |
| W4 | Branch dispatch cannot mint bogus versions; tag `v1.0.0-rc.1` -> prerelease with 4 expected assets + verified `SHA256SUMS.txt` |
| W5 | Update matrix (success/bad checksum/bad archive/no-update/interrupted/restore) passes in temp homes |
| W6 | Every documented command executed or verified against code; PT/EN consistent; RC guides complete |
| W7 | Protection applied or limitation documented with evidence; no invented check names |
| W8/W9 | `mvn clean verify` + generated-project matrix + security workflows green (actual counts recorded); RC published as **prerelease**; stable **not** published |

## 13. Tasks requiring the owner's explicit approval (approval gates)

1. Changing repository visibility PRIVATE -> public.
2. Inviting any new collaborator (incl. professor) — username not invented.
3. Publishing stable `v1.0.0` (blocked additionally on both manual validations).
4. Replacing/deleting any existing tag or release (none exist today; `v1.0.0-rc.1` must be checked absent before tagging).
5. Enabling GitHub code scanning / changing account security settings (2FA) — inspect and recommend only.

All other work in this plan is authorised and proceeds without waiting.

---

*Next step on plan approval-as-written: execute W0 synchronisation, then W1 audit.*
