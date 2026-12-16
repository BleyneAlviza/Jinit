# jinit — Modular and secure Spring Boot project initializer

**Development version: 1.1.0-SNAPSHOT.** JInit uses Spring Initializr for project creation and adds architecture choices, selectable building blocks, functional modules, optional dependencies, a security baseline, developer tooling and cross-platform distribution.

**Secure by default. Configurable by design. Understandable in Portuguese or English.**

## Capabilities

| Area | What JInit provides |
|---|---|
| Spring Initializr | Official metadata, Boot-version-specific dependency catalog and project ZIP generation |
| Architecture | Layered, Hexagonal, Clean and Modular (packages in a single Maven module; not JPMS) |
| Structure | Independent selection of Controller, Service, Repository, Entity, DTO, Mapper, Exception and Configuration |
| Modules | Payments, Webhooks, Idempotency, Notifications, Audit, Secure Uploads, MFA TOTP, WebAuthn, SSRF Protection, Password Breach Check, Field Encryption, Observability, Account Recovery, Resource Ownership and Supply Chain Security |
| Additional packages | Search the Spring Initializr catalogue by ID/name for the selected Boot version without repeating dependencies already included |
| Security | Development, Standard, Strict and Custom profiles, JWT authentication, refresh rotation, rate limiting and mandatory security controls |
| Databases | PostgreSQL, MySQL, H2 or none |
| Infrastructure | Docker Compose, Dockerfile, .dockerignore, .env.example and Docker-aware configuration |
| Languages | Portuguese/English CLI and Portuguese/English generated application code/documentation |
| Toolchain | JDK detection/management, SDKMAN, doctor, verify, start and self-test |
| Distribution | Linux/Windows app-images with bundled runtime, PATH installers, uninstallers and GitHub Release updater |

## Requirements

- JDK 21+ to build JInit from source.
- Linux/Windows app-images bundle a Java runtime; end users do not need to install Java separately.
- Internet access to query start.spring.io and download dependencies from Maven Central.
- Docker is optional. PostgreSQL, MySQL and Redis may run as external services.
- SDKMAN is only needed when using JInit to install additional Java versions.

## Build, run and install locally

    ./scripts/build.sh
    java -jar dist/jinit.jar --version
    java -jar dist/jinit.jar --help
    java -jar dist/jinit.jar self-test

Install locally on Linux:

    ./scripts/install.sh
    export PATH="$HOME/.local/bin:$PATH"
    jinit --version

On Windows PowerShell, from the repository root:

    .\scripts\build.ps1
    .\scripts\package-windows.ps1
    .\scripts\install.ps1 -NoBuild
    jinit --version

Installation is per-user. On Linux, the launcher is stored in ~/.local/bin/jinit and the app-image in ~/.local/lib/jinit/app. On Windows, the install directory is %LOCALAPPDATA%\Programs\JInit.

## Create a project

    jinit --lang en create

The wizard collects the selected options through multi-select menus. On supported interactive terminals, use arrow keys to navigate, Space to toggle, C to clear and Enter to confirm. The layout adapts to terminal width with one, two or three columns. Non-TTY terminals and CI retain a numbered input fallback for automation.

Non-interactive example:

    jinit --lang en create --non-interactive --name payments-api --package ao.demo.payments --java 21 --spring-boot 4.2.0 --project-language en --architecture modular --db h2 --docker false --security-profile standard --authentication jwt --components controller,service,repository,entity,dto,mapper --modules payments,audit --packages lombok,mapstruct --output ./payments-api

Check jinit versions first; the example version is not a promise that it will remain available or be the default.

### Assemble a project from building blocks

The user makes three independent selections:

1. **Architecture:** Layered, Hexagonal, Clean or Modular. The Modular option organises the project by packages in a single Maven module; it does not generate `module-info.java` (JPMS) — see `docs/MODULAR.md`.
2. **Structural components:** controller, service, repository, entity, dto, mapper, exception and configuration. Generated files are placed in architecture-appropriate folders.
3. **Modules and packages:** modules add features, folders, classes and known dependencies; --packages adds other dependencies available in the Spring Initializr catalog for the selected Spring Boot version.

For example, selecting payments automatically adds webhooks and idempotency, enables the required persistence dependencies and records the selections in jinit-manifest.json. --modules and --components accept comma-separated IDs; --packages accepts Spring Initializr dependency IDs.

### Payments and webhooks

The Payments scaffold requires authentication and a database. Its endpoint requires Idempotency-Key and runs a reservation lifecycle (`IN_PROGRESS`, `SUCCEEDED`, `RETRYABLE_FAILURE`, `PERMANENT_FAILURE`, `UNKNOWN`) scoped to the authenticated subject, with a SHA-256 request fingerprint, reservation expiry and a stable provider idempotency key. The same key with a different request is rejected; `SUCCEEDED` responses replay without another gateway call; retryable failures may be retried with the same key; an `UNKNOWN` outcome is reconciled before any new charge — never blindly re-charged. The default gateway fails safely: it does not confirm or simulate a completed payment.

The Webhooks module permits the callback route only when selected. The route verifies the HMAC-SHA256 signature before trusting the payload, requires a timestamp within a five-minute window and an event ID, and stores the ID with a canonical fingerprint of the verified payload (formatting differences do not count as a different payload). An identical repeat is an accepted replay with no repeated side effects; the same ID with different data is rejected with `409` and recorded as a security conflict, never replacing the original event. The full payload is never stored.

**External integration is still required:** implement the chosen provider adapter forwarding the stable idempotency key on every attempt, confirm the provider's actual signing format, process provider events, reconcile payments server-to-server and define retention policies. The internal idempotency and webhook deduplication behaviour is covered by generated-project tests; no real provider was exercised without credentials. Do not use the demonstration gateway in production.

### Generated code language

--lang selects the CLI language; --project-language pt|en selects the generated project language. In pt projects, business methods and comments authored by JInit are in Portuguese; in en projects, they are in English. Class names, packages, folders, modules, options and security attributes remain in English. Java/Spring/JPA-required methods and library contracts retain the names defined by their frameworks.

## Validate and start

    jinit doctor ./payments-api
    jinit verify ./payments-api
    jinit start ./payments-api --dry-run
    jinit start ./payments-api --yes

doctor checks the toolchain, permissions, .env, manifest, security configuration, Docker/Compose, Redis, databases and ports. Authenticated Redis verification uses only credentials from the process environment (`REDIS_PASSWORD`); passwords stored in the project `.env` are never sent by diagnostics. doctor --fix applies only known safe repairs. start validates the project, prepares .env with consent, starts required support services and runs the Maven Wrapper.

Run JInit's own tests and packaging scripts:

    ./scripts/test.sh
    ./scripts/build.sh
    ./scripts/package.sh

## Security profiles and limits

JInit maintains a mandatory baseline: input validation, errors without internal details, security headers, configurable CORS, authentication/authorization when selected, profile-based rate limiting and secret handling. Optional modules resolve known dependencies.

Not every option is a ready-to-use integration. MFA TOTP, WebAuthn, Secure Uploads, SSRF Protection, Password Breach Check and Field Encryption include contracts/scaffolds that require further implementation and configuration. Resource Ownership provides a policy/checklist that the developer must apply to each use case. Supply Chain Security generates workflows and tools; it does not automatically enable 2FA, branch protection, human review or penetration testing. No profile certifies an application or guarantees that it has no vulnerabilities.

In-memory H2 is for development/testing; its data disappears when the application stops. Do not use it as production storage.

## Remote installation and updates

The remote installer and jinit update query the latest GitHub Release, verify SHA-256 and check the executable version before replacing the app-image. Expected release artifacts are:

- jinit-<version>-linux.tar.gz;
- jinit-<version>-windows-x64.zip;
- jinit-<version>-source.zip;
- SHA256SUMS.txt.

**Distribution status:** the repository is public. Prerelease `v1.0.0-rc.2` is published and verified (assets and checksums checked); tag `v1.0.0-rc.3` exists, but its Release awaits a workflow rerun after the GitHub account billing block is resolved — only download releases that actually appear on the Releases page. The stable `v1.0.0` tag has not been published yet; manual validation is pending (`docs/RC_TESTING_LINUX.md`).

See docs/INSTALLATION.md for remote installation commands and requirements. Do not create the v1.0.0 tag until CI and generated-project tests have been approved.

## Documentation

- docs/ARCHITECTURE.md — JInit architecture.
- docs/MODULAR.md — what the Modular architecture is (packages in a single Maven module) and why it is not JPMS.
- docs/CLI_GUIDE.md — CLI commands and options.
- docs/I18N.md — Portuguese/English conventions.
- docs/INSTALLATION.md — local/remote installation, updates and removal.
- docs/SECURITY-SCOPE.md and docs/OWASP-COVERAGE.md — actual security coverage and limits.
- docs/BUILD-STATUS.md and docs/TEST_REPORT.md — CI validation and test results.

MIT licensed. Generated applications remain subject to the licenses of their dependencies.
