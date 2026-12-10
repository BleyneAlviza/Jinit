# Build and verification status — JInit 0.6.0-SNAPSHOT

## Current status

- Branch: `feat/0.6.0` (not pushed; no remote CI run for 0.6.0).
- JInit suite: `mvn --batch-mode --no-transfer-progress clean verify` — **108 tests, 0 failures, 0 errors, 0 skipped**, exit 0 on JDK 21.0.13.1 and Zulu JDK 25.0.1.
- Offline build/self-test: `bash scripts/build.sh` — exit 0, **63 checks passed** on both runtimes.
- Packaging: `bash scripts/package.sh` — creates the Linux runtime tarball and source ZIP for `0.6.0-SNAPSHOT`; see `TEST_REPORT.md`.
- Generated applications: **224 tests, 0 failures**, covering all four architectures on Java 21 (baseline and JWT), Java 17, and Java 25 with Docker/PostgreSQL/Redis/JWT configuration.
- Runtime checks: the four Java 21 baseline applications and the four Java 21 JWT applications started, answered HTTP 200 health/flow requests and shut down gracefully.
- Docker: daemon and Compose plugin confirmed through `jinit doctor` (`Docker 29.1.3`, `Compose v5.5.1`); four Compose files and Dockerfiles validated statically. **No containers were started.**

## Verified matrix

| Matrix | Tests per project | Projects | Result |
|---|---:|---:|---|
| Java 21, four architectures, H2 | 7 | 4 | 28 PASS |
| Java 21, four architectures, H2 + JWT | 21 | 4 | 84 PASS |
| Java 17, four architectures, H2 | 7 | 4 | 28 PASS |
| Java 25, four architectures, Docker + PostgreSQL + Redis + JWT | 21 | 4 | 84 PASS |

## Not covered

- `docker compose up`, container creation, image builds and live PostgreSQL/Redis connectivity.
- `docker compose config` executed by the Docker CLI; Compose YAML was parsed statically instead.
- Java 27 compilation. Docker generation for Java 27 is rejected until an official Maven base image exists.
- SDKMAN installation/pinning against the live service.
- Remote CI for these commits, SAST/DAST, independent security review and production certification.

This is a local development verification gate, not a security certification or production approval. Full evidence, commands and blockers are in [TEST_REPORT.md](TEST_REPORT.md).
