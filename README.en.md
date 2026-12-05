# jinit — Secure Spring Boot Project Initializer

**Version 0.3.0-SNAPSHOT** — Java CLI that uses the official Spring Initializr API and applies an architecture, security, database and Docker baseline.

Principle: **Secure by default. Configurable by design. Easy to understand. Continuously maintained.**

## Actual status

| Capability | Status |
|---|---|
| Spring Initializr metadata + `starter.zip` | Implemented with caching and dynamic validation |
| Languages | Portuguese and English with persisted preference |
| Numbered menus | Implemented with descriptions and defaults |
| Architectures | `layered`, `hexagonal`, `clean`, `modular` with real templates |
| Security profiles | `development`, `standard`, `strict`, `custom` with coherent defaults |
| Rate limiting | Redis (standard/strict/custom) or in-memory (development) |
| Databases | PostgreSQL, H2, none |
| Docker | Compose, Dockerfile, `.dockerignore`, `.env.example`, `docker` profile |
| Verification | `jinit doctor` / `jinit verify` with environment diagnostics |
| Linux installation | `~/.local/bin`, `jpackage`, `.tar.gz` |
| Login, registration, MFA, refresh tokens, sessions, OAuth2/OIDC | **Not implemented** and not advertised |
| `jinit add ...` / `jinit update` | **Not implemented** |
| Windows/macOS installers | Not built here; CI matrix prepared |

Java 21+, internet for start.spring.io and Maven Central. Docker, Redis and PostgreSQL are runtime-only requirements.

## Install

```bash
./scripts/build.sh
./scripts/install.sh
export PATH="$HOME/.local/bin:$PATH"
jinit --version
```

## Use

```bash
jinit --lang en create
jinit config set language pt
jinit create --non-interactive --name api --package ao.demo.api \
  --db h2 --security-profile development --docker false --output .
jinit doctor .
```

See `docs/CLI_GUIDE.md`, `docs/I18N.md`, `docs/DOCKER_GUIDE.md`, `docs/DATABASE_GUIDE.md`, `docs/INITIALIZR_API.md`, `docs/ARCHITECTURE.md`, `docs/TEST_REPORT.md` and `docs/NAME_COLLISION_RESEARCH.md`.

MIT license.
