# jinit — secure Spring Boot project initializer

**Version 1.0.0-SNAPSHOT** — a Java CLI that queries Spring Initializr and generates configurable Spring Boot projects with architecture, security, database and Docker foundations.

Principle: **Secure by default. Configurable by design. Understandable and maintainable.**

## Capabilities

| Capability | Status |
|---|---|
| Spring Initializr | Official metadata, Boot-version-specific dependency catalog and ZIP generation |
| CLI language | Portuguese and English with persistent preference |
| Generated project language | Portuguese or English scaffold comments, documentation and app-specific method names |
| Java toolchain | Detect installed JDKs, list releases, install through SDKMAN and pin per project |
| Spring Boot versions | Live supported versions and Initializr default recommendation |
| Architectures | Layered, Hexagonal, Clean and Modular |
| Security profiles | Development, Standard, Strict and Custom |
| Databases | PostgreSQL, MySQL, H2 and none |
| Docker | Compose, Dockerfile matched to the project Java version, `.dockerignore`, `.env.example` and Docker profile |
| Authentication | Registration, login, JWT, rotating refresh tokens, logout and basic RBAC |
| Diagnostics and startup | `doctor`, `doctor --fix`, `verify`, `start` and `self-test` |
| Modular customization | Selectable building blocks and functional modules with dependency/prerequisite resolution |
| Supply Chain Security | Optional Gitleaks, CodeQL, Trivy, CycloneDX SBOM and Dependabot workflows for generated projects |
| Installation and updates | Linux/Windows app-images with bundled runtime, PATH installation and GitHub Release updater |

MFA TOTP and WebAuthn currently generate starter contracts, not complete protocol implementations. Account Recovery generates strong tokens, hashes and one-time consumption, but does not deliver email/SMS or perform the final password change. OAuth2/OIDC and email verification are not included. `jinit update` updates an installed app from the latest GitHub Release.

## Requirements

- JDK 21+ to build JInit from source.
- Java runtime 21+ only to run a prebuilt JAR directly; Linux/Windows app-image installations include their own runtime.
- Linux and Windows `jpackage` app-images bundle their own runtime and do not require Java on the host system.
- Internet access to `start.spring.io` for project generation.
- The selected JDK and Maven Central access to build generated projects.
- Docker is optional. Redis, PostgreSQL and MySQL can be external services.
- To install additional Java versions through JInit, install SDKMAN once: <https://sdkman.io/install/>.

## Build and run

```bash
./scripts/build.sh
java -jar dist/jinit.jar --version
java -jar dist/jinit.jar --help
java -jar dist/jinit.jar self-test
```

Install a user-local launcher on Linux:

```bash
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
```

The Linux installer copies the app-image with its bundled runtime into `~/.local/lib/jinit/app`; no separate Java runtime is needed on PATH after installation.

## Inspect Java and Spring Boot releases

```bash
jinit versions
jinit java current
jinit java list
```

`jinit versions` queries the official Spring Initializr catalog. The Java recommendation is the newest LTS release also supported by Initializr. The locally installed JDK is shown separately and is preselected by the wizard when compatible.

`jinit java list` detects installed JDKs and, when SDKMAN is installed, displays its remote candidates. Use the exact SDKMAN identifier shown by the command, for example `25-tem`:

```bash
jinit java install 25-tem
jinit java pin 25-tem .
```

Installation is user-scoped through SDKMAN. JInit does not use `sudo` or replace the operating system Java. `pin` creates `.sdkmanrc`; run `sdk env` inside the project to activate it. A CLI process cannot modify its parent terminal environment automatically.

## Create a project

```bash
jinit --lang en create
```

The wizard lists supported Java and Spring Boot versions, marks recommendations, and identifies the installed JDK. You remain free to choose another compatible version. CLI interface language (`--lang`) is independent from generated code/documentation language (`--project-language`). In `pt` projects, JInit-owned scaffold methods and comments are generated in Portuguese; in `en` projects, they are generated in English. Packages, folders, classes, module IDs, options and security attributes remain in English. Java/Spring/JPA framework methods and library contracts also remain in English for compatibility.

Non-interactive example:

```bash
jinit --lang en create --non-interactive --name api \
  --package ao.demo.api --java 21 --spring-boot 4.2.0 \
  --project-language en --architecture modular --db h2 \
  --docker false --security-profile development --authentication jwt \
  --components controller,service,repository,dto,entity \
  --modules payments,audit
```

### Selectable building blocks and modules

The architecture (Layered, Hexagonal, Clean or Modular) defines the overall organization. Separately, choose the building blocks to generate: `controller`, `service`, `repository`, `entity`, `dto`, `mapper`, `exception` and `configuration`.

You can also select functional modules: `payments`, `webhooks`, `idempotency`, `notifications`, `audit`, `secure-uploads`, `mfa-totp`, `webauthn`, `ssrf-protection`, `password-breach-check`, `field-encryption`, `observability`, `account-recovery`, `resource-ownership` and `supply-chain-security`. JInit resolves known prerequisites and dependencies, validates the choices and records them in `jinit-manifest.json`. For example, `payments` automatically enables `webhooks` and `idempotency`, requires a database and adds JPA.

Use `--components` and `--modules` in non-interactive mode, with comma-separated IDs. Technical module terms and security attributes intentionally remain in English.

**Important limits:** payment, WebAuthn, MFA, upload, SSRF, encryption and breached-password modules provide starter scaffolds/contracts. They do not replace provider integration and validation, atomic storage, antivirus, KMS or a complete protocol implementation. The generated payment gateway fails safely until configured; it never reports a charge as successful by default.

Check `jinit versions` for the current Spring Boot catalog rather than assuming the example version remains the default.

## Validate and start

```bash
jinit doctor ./api
jinit doctor --fix ./api
jinit start ./api --dry-run
jinit start ./api --yes
```

`doctor` checks the JDK, `mvnw`, script permissions, `.env`, manifest consistency, security profile, Docker CLI/daemon/Compose, Redis, PostgreSQL/MySQL and ports. `doctor --fix` applies only safe repairs: it makes known scripts executable and restores `.env` permissions to `600`; it never follows symlinks or modifies files outside the project.

`start` validates the project, creates `.env` with consent, starts `docker compose up -d` when support services are required, and runs the Maven Wrapper. On Windows, use `jinit start .`; you do not need to invoke `mvnw.cmd` manually. Use `--dry-run` to inspect the plan without changing anything and `--no-docker` when external services are already available.

```bash
./scripts/test.sh
./scripts/package.sh
```

JInit marks the Maven wrapper executable when extracting the Starter ZIP. If another transfer process strips Unix permissions, run `chmod +x mvnw scripts/*.sh` once.

## Distribution packages

The packaging phase provides three platform/source artifacts:

- `jinit-0.7.0-SNAPSHOT-linux.tar.gz` — Linux app-image with a bundled Java runtime;
- `jinit-0.7.0-SNAPSHOT-windows-x64.zip` — Windows x64 app-image with `jinit.exe` and a bundled Java runtime;
- `jinit-0.7.0-SNAPSHOT-source.zip` — complete source code, scripts and documentation.

On Linux, extract and run:

```bash
tar -xzf jinit-0.7.0-SNAPSHOT-linux.tar.gz
./jinit/bin/jinit --version
```

On Windows, use `scripts/package-windows.ps1` to create the app-image and `scripts/install.ps1` to install the global `jinit` command in the user's PATH. The ZIP itself contains the executable and runtime; the script configures the installation.

Packaging validates extraction, launchers, required files and the absence of `.env` from the artifacts. Packages are specific to the operating system and architecture on which they were built.

## Validation inherited from 0.6.0

**Note:** the results below belong to the local 0.6.0-SNAPSHOT validation and do not represent complete approval of 0.7.0. For the current phase 7 status, see `docs/BUILD-STATUS.md` and the CI for branch `feat/0.7.0`.

- JInit CLI: **108 JUnit tests, 0 failures, 0 errors and 0 skipped** on JDK 21.0.13.1 and Zulu JDK 25.0.1; `BUILD SUCCESS` on both runtimes.
- Offline self-test: **63 checks passed** on JDK 21 and JDK 25; JInit remains compiled with `--release 21`.
- Java 21 architectures (no authentication, H2): Layered, Hexagonal, Clean and Modular, **7 tests each (28 total)**; all four compiled, started, returned HTTP 200 from `/actuator/health` and shut down gracefully.
- Java 17: all four architectures passed `./mvnw clean verify` with **7 tests each (28)** on OpenJDK 17.0.21.1.
- Java 25 + Docker/PostgreSQL/Redis/JWT: all four architectures passed `clean verify` with **21 tests each (84)** on Zulu JDK 25.0.1. Containers were not started.
- Java 21 authentication: all four architectures passed **21 tests each (84)**; all four started and returned 200 for registration, login, `/api/auth/me` and refresh, and 403 for `/api/admin/ping` with `ROLE_USER`.
- Docker: all four `compose.yaml` files passed static YAML validation (services, healthchecks, loopback ports, volumes and required secrets); Dockerfiles use `ARG JAVA_VERSION` matching the project. `jinit doctor` confirmed Docker **29.1.3** and Docker Compose **v5.5.1** with an accessible daemon. Maven/Temurin 17, 21 and 25 images exist on Docker Hub.
- 0.6.0 packaging produced Linux and source artifacts; Windows distribution was added in 0.7.0.

Not executed / blocked: `docker compose up`, container creation, live PostgreSQL/Redis connectivity, `docker compose config` through the CLI (the harness blocks direct Docker commands; configuration was validated with a YAML parser) and a real SDKMAN installation. Java 27 was not compiled; Docker generation for Java 27 is rejected because the official Maven image does not exist yet.

History: the 0.5.2 CI ([run #61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631)) passed **104 tests** on JDK 21 and 25. That run does not cover 0.6.0, which has not been pushed.

## Security notes

Never share or commit `.env`. Use `.env.example` and run `./scripts/bootstrap-env.sh` to generate local secrets. Standard/Strict profiles using Redis rate limiting require an accessible Redis server. When Docker generation is disabled, configure Redis externally. `docker compose up -d` starts support services only; the host application uses `localhost`, while `SPRING_PROFILES_ACTIVE=docker` is only for running inside the Compose network.

In-memory H2 is for development and tests; its data disappears when the application stops. Do not treat it as production storage.

## Localization conventions

The CLI and generated documentation have separate language settings. Code identifiers (`config`, `modules`, `authentication`, class names and Java packages) stay in English for consistency with the Java/Spring ecosystem and build tools. Localization never renames technical identifiers.

## Documentation

See `docs/CLI_GUIDE.md`, `docs/INITIALIZR_API.md`, `docs/INSTALLATION.md`, `docs/TOOLCHAIN.md`, `docs/I18N.md`, `docs/AUTHENTICATION.md`, `docs/SECURITY_CONFIGURATION.md`, `docs/ARCHITECTURE.md`, `docs/TEST_REPORT.md` and `docs/AUDIT_REPORT.md`.

MIT licensed. Generated applications remain subject to the licenses of their dependencies.

 
## Database, Docker and security in 0.7.0

- Available databases: PostgreSQL, MySQL, H2, or none (without local authentication).
- With Docker enabled, the main configuration is `application.yml` and infrastructure is defined in `compose.yaml`.
- With Docker disabled, the main configuration is `application.properties`; provide PostgreSQL/MySQL/Redis externally.
- Local JWT authentication is enabled by default. Use `--authentication none` only when integrating an external identity provider or when authentication should not be generated.
- No administrator is created with a preset password. Administrator bootstrap remains explicit and requires secrets supplied by the operator.

## Windows installation

A JDK 21+ is required to build the package. From the repository folder in PowerShell:

```powershell
.\scripts\package-windows.ps1
.\scripts\install.ps1
jinit --version
```

The Windows x64 package bundles its own Java runtime. Installation is per-user under `%LOCALAPPDATA%\Programs\JInit` and adds the `jinit` command to the user's PATH. Open a new terminal after installation. Uninstall with `pwsh -File .\scripts\uninstall.ps1`.
