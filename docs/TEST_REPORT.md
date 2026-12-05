# Test Report — jinit 0.2.0-rc1

**Environment:** OpenJDK 21.0.12; Maven executable not installed.  
**Scope:** generator compilation, offline CLI tests, generated template structure and shell scripts.

## Executed successfully

| Test | Command / method | Result |
|---|---|---|
| Compile generator | `./scripts/build.sh` (`javac --release 21`) | PASS |
| Build executable JAR | `jar --create ...` via build script | PASS |
| Offline unit/behavior checks | `java -jar dist/jinit.jar self-test` | PASS — 28 checks |
| Generated baseline structural check, Redis disabled | Temporary fixture generated in `self-test`, then `doctor` | PASS |
| Generated baseline structural check, Redis enabled | Temporary fixture generated in `self-test`, then `doctor` | PASS |
| Generated bootstrap script syntax | `bash -n scripts/bootstrap-env.sh` in temporary fixture | PASS |
| Generated key rotation script syntax | `bash -n scripts/rotate-jwt-keys.sh` in temporary fixture | PASS |
| ZIP Slip traversal rejection | Offline self-test | PASS |
| Bounded response reader | Offline self-test | PASS |
| Spring Initializr metadata parser | Offline mocked HAL/JSON sample, including `_links.dependencies` and nested dependency IDs | PASS |
| Metadata compatibility rejection | Offline mocked metadata missing a requested dependency | PASS |
| Redis omission when disabled | Dependency/YAML/Compose/env template checks | PASS |
| CLI help and version | `./jinit --help`, `./jinit --version` | PASS |
| Non-interactive preflight | Invalid boolean and failure-mode values rejected before network lookup | PASS |

The offline self-test currently reports `28 verificações passaram`.

## Not executed

| Test | Reason |
|---|---|
| Live Spring Initializr metadata request and project download | Container DNS cannot resolve `start.spring.io`; a real metadata response and generation ZIP could not be retrieved |
| Generated project's `./mvnw verify` | No generated project was downloaded; system Maven is absent |
| Generated Spring source compilation | Requires Spring/Maven dependencies from Maven Central |
| Redis integration/concurrency test | No live Redis instance was used |
| PostgreSQL integration test | No live PostgreSQL instance was used |
| DAST, SAST or penetration test | No such scan was executed |
| OWASP ASVS assessment | No complete requirement-by-requirement assessment was performed |

## Reproduction

From the project root:

```bash
./scripts/build.sh
./jinit --help
./jinit --version
./jinit self-test
```

A real generated application must be tested on a machine with network access:

```bash
./jinit create
cd <generated-project>
./scripts/bootstrap-env.sh
docker compose up -d
set -a && . ./.env && set +a
./mvnw verify
./mvnw spring-boot:run
```

Do not treat the generator's successful build as proof that every generated Spring Boot template compiles or behaves securely at runtime.
