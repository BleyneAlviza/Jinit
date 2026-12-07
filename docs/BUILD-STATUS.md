# Build and verification status — JInit 0.5.1-SNAPSHOT

## Latest verified CI

- Workflow: [GitHub Actions run #48](https://github.com/BleyneAlviza/Jinit/actions/runs/47771452933).
- Commit: `79891dbd3953497ac97f0554dbe2b88043738e65`.
- Runtime: Eclipse Temurin JDK 21.
- `mvn --batch-mode --no-transfer-progress clean verify`: 101 tests, 0 failures, 0 errors, 0 skipped.
- `bash scripts/build.sh`: standalone build completed; 63 offline self-test checks passed.
- Result: **SUCCESS**.

## Not covered by this CI

- Runtime integration against a real Docker daemon, PostgreSQL or Redis.
- SDKMAN installation/pinning against the live SDKMAN service.
- End-to-end generated application verification for every architecture. The existing real generated-app evidence covers layered and hexagonal; Clean and Modular still need complete runtime verification.
- SAST/DAST, independent security review, or production certification.

For the full test evidence and historical local results, see [TEST_REPORT.md](TEST_REPORT.md). This CI is a development verification gate, not a security certification or production approval.
