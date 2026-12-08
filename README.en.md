# jinit — secure Spring Boot project initializer

**Version 0.5.2-SNAPSHOT** — a Java CLI that queries Spring Initializr and generates configurable Spring Boot projects with architecture, security, database and Docker foundations.

Principle: **Secure by default. Configurable by design. Understandable and maintainable.**

## Capabilities

| Capability | Status |
|---|---|
| Spring Initializr | Official metadata, Boot-version-specific dependency catalog and ZIP generation |
| CLI language | Portuguese and English with persistent preference |
| Generated project language | Portuguese or English documentation and agent instructions |
| Java toolchain | Detect installed JDKs, list releases, install through SDKMAN and pin per project |
| Spring Boot versions | Live supported versions and Initializr default recommendation |
| Architectures | Layered, Hexagonal, Clean and Modular |
| Security profiles | Development, Standard, Strict and Custom |
| Databases | PostgreSQL, H2 and none |
| Docker | Compose, Dockerfile, `.dockerignore`, `.env.example` and Docker profile |
| Authentication | Registration, login, JWT, rotating refresh tokens, logout and basic RBAC |
| Diagnostics and startup | `doctor`, `doctor --fix`, `verify`, `start` and `self-test` |
| Installation | Linux launcher with bundled runtime, PATH install and source archive |

MFA, password recovery, email verification, OAuth2/OIDC and `jinit update` are not implemented.

## Requirements

- JDK 21+ to build JInit from source.
- Java runtime 21+ (JRE or JDK) to run a prebuilt JAR or the PATH installation.
- The Linux `jpackage` distribution bundles its own runtime and does not require Java on the host system.
- Internet access to `start.spring.io` for project generation.
- The selected JDK and Maven Central access to build generated projects.
- Docker is optional. Redis/PostgreSQL can be external services.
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

The wizard lists supported Java and Spring Boot versions, marks recommendations, and identifies the installed JDK. You remain free to choose another compatible version. CLI interface language (`--lang`) is independent from generated documentation language (`--project-language`). Java package names, folders, class names and technical identifiers remain in English by Java ecosystem convention.

Non-interactive example:

```bash
jinit --lang en create --non-interactive --name api \
  --package ao.demo.api --java 21 --spring-boot 4.2.0 \
  --project-language en --architecture modular --db h2 \
  --docker false --security-profile development --authentication jwt
```

Check `jinit versions` for the current Spring Boot catalog rather than assuming the example version remains the default.

## Validate and start

```bash
jinit doctor ./api
jinit doctor --fix ./api
jinit start ./api --dry-run
jinit start ./api --yes
```

`doctor` checks the JDK, `mvnw`, script permissions, `.env`, manifest consistency, security profile, Docker/Redis/PostgreSQL and ports. `doctor --fix` applies only safe repairs: it makes known scripts executable and restores `.env` permissions to `600`; it never follows symlinks or modifies files outside the project.

`start` validates the project, creates `.env` with consent, runs `docker compose up -d` when required services are needed, and only then executes `./mvnw spring-boot:run`. Use `--dry-run` to inspect the plan without changing anything and `--no-docker` when external services are already available.

```bash
./scripts/test.sh
./scripts/package.sh
```

JInit marks the Maven wrapper executable when extracting the Starter ZIP. If another transfer process strips Unix permissions, run `chmod +x mvnw scripts/*.sh` once.

## Distribution packages

Packaging produces exactly two artifacts in `dist/`:

- `jinit-0.5.2-SNAPSHOT-linux.tar.gz` — launcher with a bundled Java runtime for Linux;
- `jinit-0.5.2-SNAPSHOT-source.zip` — complete source code, scripts and documentation.

```bash
tar -xzf jinit-0.5.2-SNAPSHOT-linux.tar.gz
./jinit/bin/jinit --version

unzip jinit-0.5.2-SNAPSHOT-source.zip -d jinit-source
cd jinit-source
./scripts/build.sh
./scripts/package.sh
```

The packaging script verifies extraction of both archives, executable script permissions, required files and the absence of `.env`; it aborts if any check fails. The source archive was also extracted and rebuilt with `scripts/build.sh` during validation.

## Validation status

- 0.5.2 CI: **104 JUnit tests, 0 failures, 0 errors and 0 skipped** on each runtime, Temurin JDK 21.0.13 and JDK 25.0.5 ([run #61](https://github.com/BleyneAlviza/Jinit/actions/runs/48142213631)).
- Offline self-test: **63 checks passed on each JDK**; JInit remains compiled with `javac --release 21`.
- Packaging: `scripts/package.sh` passed on both JDKs, produced the Linux tarball with a bundled runtime and the source ZIP, and verified extraction, permissions, launcher execution and absence of `.env`.
- Historical generated-application evidence from 0.5.0: `auth-demo` (layered) and `auth-hex` (hexagonal), Java 21, Spring Boot 4.2.0, H2 and JWT/BCrypt: **20 tests each, 40 total, 0 failures**. These application tests were not rerun in the 0.5.2 CI.
- Reproduced and fixed defects: invalid JWTs returned HTTP 500 instead of 401; duplicate registration returned HTTP 500 instead of 409.
- Docker/PostgreSQL/Redis/Testcontainers and a real SDKMAN installation were not executed in this environment and remain unvalidated. See `docs/TEST_REPORT.md` for the complete list of blockers.

## Security notes

Never share or commit `.env`. Use `.env.example` and run `./scripts/bootstrap-env.sh` to generate local secrets. Standard/Strict profiles using Redis rate limiting require an accessible Redis server. When Docker generation is disabled, configure Redis externally.

In-memory H2 is for development and tests; its data disappears when the application stops. Do not treat it as production storage.

## Localization conventions

The CLI and generated documentation have separate language settings. Code identifiers (`config`, `modules`, `authentication`, class names and Java packages) stay in English for consistency with the Java/Spring ecosystem and build tools. Localization never renames technical identifiers.

## Documentation

See `docs/CLI_GUIDE.md`, `docs/INITIALIZR_API.md`, `docs/INSTALLATION.md`, `docs/TOOLCHAIN.md`, `docs/I18N.md`, `docs/AUTHENTICATION.md`, `docs/SECURITY_CONFIGURATION.md`, `docs/ARCHITECTURE.md`, `docs/TEST_REPORT.md` and `docs/AUDIT_REPORT.md`.

MIT licensed. Generated applications remain subject to the licenses of their dependencies.
