# Build and verification status — JInit 0.5.2-SNAPSHOT

## Latest verified CI

- Workflow: [GitHub Actions run #57](https://github.com/BleyneAlviza/Jinit/actions/runs/47790621749).
- Commit: `813010f61fcca5477368a573c069d3edcc7e75e9`.
- Matrix: Eclipse Temurin JDK 21.0.13 and JDK 25.0.5.
- On **each JDK**: `mvn --batch-mode --no-transfer-progress clean verify` completed with 104 tests, 0 failures, 0 errors and 0 skipped.
- On **each JDK**: `bash scripts/build.sh` compiled the standalone CLI with `javac --release 21`; all 63 offline self-test checks passed.
- Both matrix jobs and all validation steps completed successfully.
- Result: **SUCCESS**.

This verifies the JInit Java 21 bytecode target on Java 21 and Java 25 runtimes. It does not claim that Docker, PostgreSQL, Redis, SDKMAN, or generated applications for every architecture were exercised.

## Not covered by this CI

- Runtime integration against a real Docker daemon, PostgreSQL or Redis.
- SDKMAN installation/pinning against the live SDKMAN service.
- End-to-end generated application verification for every architecture. The existing real generated-app evidence covers layered and hexagonal; Clean and Modular still need complete runtime verification.
- SAST/DAST, independent security review, or production certification.

For the full test evidence and historical local results, see [TEST_REPORT.md](TEST_REPORT.md). This CI is a development verification gate, not a security certification or production approval.
