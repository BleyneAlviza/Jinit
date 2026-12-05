# Changelog

## 0.2.0-rc1 — 2026-12-05

### Added
- Security profiles: development, standard, strict and custom (rate-limit presets).
- Configurable rate-limit thresholds, window, temporary block and Redis failure mode.
- Configurable BCrypt strength (10–14) for the generated PasswordEncoder bean.
- `jinit verify` alias for structural verification.
- Dynamic Java-version and dependency-ID validation from Spring Initializr v2.3 metadata.
- Extended offline tests and security/architecture documentation.

### Changed
- Redis dependency, application configuration, Compose service and environment settings are now conditional on rate limiting.
- Package names now reject Java keywords and invalid Java identifiers.
- CLI flags, duplicate options, booleans, durations and failure modes are validated strictly before network access in non-interactive mode.
- Generation uses a temporary sibling folder and only publishes the project after verification.

### Security hardening
- Initializr download is streamed and capped at 50 MiB.
- ZIP extraction rejects traversal and enforces entry-count, per-file and total expanded-size limits.
- Generated runtime configuration validates BCrypt and Redis rate-limit ranges.

### Known limitations
- No full identity lifecycle, refresh token family management, MFA, OAuth2/OIDC login or session authentication.
- No hexagonal/clean/modular-monolith generators.
- No post-generation `jinit add ...` or automated dependency scanner.
- Generated Spring application compilation and live Redis/PostgreSQL tests remain unverified in this environment.
