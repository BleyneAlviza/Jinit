# Build and verification status — JInit 0.5.2-SNAPSHOT

## Latest verified CI

- Workflow: [GitHub Actions run #61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631).
- Commit: `b64df172546240ac894dc40c2e4d1e0d4f2f33d9`.
- Matrix: Eclipse Temurin JDK 21.0.13 and JDK 25.0.5.
- On **each JDK**: `mvn --batch-mode --no-transfer-progress clean verify` completed with 104 tests, 0 failures, 0 errors and 0 skipped.
- On **each JDK**: `bash scripts/build.sh` compiled the standalone CLI with `javac --release 21`; all 63 offline self-test checks passed.
- On **each JDK**: `bash scripts/package.sh` created the Linux `jpackage` tarball and source ZIP, extracted both, and verified the bundled launcher, executable scripts and absence of `.env`.
- Both matrix jobs and all validation steps, including packaging, completed successfully.
- Result: **SUCCESS**.

This verifies the JInit Java 21 bytecode target on Java 21 and Java 25 runtimes and exercises the Linux distribution packaging script on both JDKs. It does not claim that Docker, PostgreSQL, Redis, SDKMAN, or generated applications for every architecture were exercised.

## Not covered by this CI

- Runtime integration against a real Docker daemon, PostgreSQL or Redis.
- SDKMAN installation/pinning against the live SDKMAN service.
- End-to-end generated application verification for every architecture. The existing real generated-app evidence covers layered and hexagonal; Clean and Modular still need complete runtime verification.
- SAST/DAST, independent security review, or production certification.

For the full test evidence and historical local results, see [TEST_REPORT.md](TEST_REPORT.md). This CI is a development verification gate, not a security certification or production approval.
