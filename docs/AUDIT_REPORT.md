# jinit — Codebase Audit Report

**Audited baseline:** `jinit-mvp-0.1.0.zip`  
**Updated candidate:** `jinit 0.2.0-rc1`  
**Audit date:** 2026-12-05  
**Scope:** generator source, build scripts, generated templates, CLI argument handling, ZIP/network handling, documentation and offline tests.

## Executive summary

The original MVP is a compact Java 21 CLI that downloads a Maven project from Spring Initializr and writes a layered Spring Boot security baseline. It is not yet the broad, pluggable security platform described in the long-term product vision.

The audit found concrete resource-handling and configuration-validation weaknesses. These were corrected in this candidate. The implementation also had a mismatch where disabling rate limiting still retained Redis dependencies and infrastructure; that has been corrected.

The audit does **not** conclude that the generated Spring Boot application is production-ready or ASVS Level 2 compliant. A real Initializr download, generated-project Maven build, and Redis/PostgreSQL integration test could not be performed in this environment.

## Findings

| ID | Severity | Finding | Status |
|---|---|---|---|
| JINIT-001 | HIGH | Initializr response was buffered without a maximum response size. | FIXED: streamed response with a 50 MiB cap and Content-Length pre-check. |
| JINIT-002 | HIGH | ZIP extraction had path traversal protection but no entry-count, per-entry, or total expanded-size quotas. | FIXED: 10,000 entries, 50 MiB per file, 250 MiB total. |
| JINIT-003 | MEDIUM | Unknown CLI options and malformed boolean values could be silently accepted or interpreted as false. | FIXED: strict option allowlist, duplicate rejection, strict booleans and fail-mode parser. |
| JINIT-004 | MEDIUM | Java package validation accepted reserved Java keywords such as `class`. | FIXED: Java identifier and keyword validation for each package segment. |
| JINIT-005 | MEDIUM | Redis dependency/configuration/Compose service remained present even when rate limiting was disabled. | FIXED: Redis dependency, YAML configuration, environment values and service are conditional. |
| JINIT-006 | MEDIUM | A failed generation could leave a partially populated final project directory. | FIXED: generation takes place in a temporary sibling directory and is moved into place only after structural verification. |
| JINIT-007 | MEDIUM | `doctor` checked required files but did not check the consistency of Redis selections. | PARTIALLY FIXED: verifies manifest, application YAML and Compose Redis consistency. It remains a structural checker, not a security scanner. |
| JINIT-008 | MEDIUM | The generator was a large single Java class with inline templates, increasing change risk. | OPEN: documented architectural debt; no full refactor attempted in this release candidate. |
| JINIT-009 | HIGH | The generated starter has no user identity lifecycle: login, registration, recovery, MFA, refresh-token rotation or revocation. | OPEN / PRODUCT LIMITATION: explicitly documented; no fake implementation added. |
| JINIT-010 | MEDIUM | Architecture generation only supports layered architecture. | OPEN / PRODUCT LIMITATION: Hexagonal, Clean and Modular Monolith remain future work. |
| JINIT-011 | MEDIUM | Security customization is limited to the supported JWT/BCrypt/rate-limit settings; it is not a general pluggable authentication engine. | OPEN / PRODUCT LIMITATION: profiles and rate-limit/BCrypt parameters are configurable, unsupported mechanisms are not exposed as false options. |
| JINIT-012 | HIGH | Generated application build and live service behavior were not independently verifiable in the available environment. | OPEN / ENVIRONMENT LIMITATION: Maven is absent and no live Initializr download was performed. |
| JINIT-013 | MEDIUM | No automated dependency vulnerability scanner or SBOM workflow is wired into the CLI. | OPEN / PRODUCT LIMITATION: maintenance guidance is documented, but no scanner result is claimed. |
| JINIT-014 | MEDIUM | `doctor`/`verify` does not validate business authorization, token issuance correctness in a running service, or application vulnerabilities. | OPEN / SCOPE LIMITATION: it checks generated structure and selected Redis consistency only. |
| JINIT-016 | HIGH | O comando relatado pelo utilizador (`Package Java: lumi` com espaços à direita) era rejeitado: a expressão exigia pelo menos um ponto e o modo não-interactivo não normalizava a entrada. | FIXED: normalização centralizada e validação por segmento; `lumi` é aceite com aviso de estilo. |
| JINIT-015 | MEDIUM | Java versions and dependency IDs were previously hard-coded and could drift from Spring Initializr capabilities. | FIXED: fetches the Initializr v2.3 metadata and validates Java/dependency IDs before requesting a project. Live metadata retrieval was not testable in this network-restricted environment. |

## Findings adicionais em 0.3.0-SNAPSHOT

| ID | Severity | Finding | Status |
|---|---|---|---|
| JINIT-017 | HIGH | `groupId` derivado de package de segmento único causava excepção na geração real. | FIXED e coberto por teste de regressão. |
| JINIT-018 | HIGH | Projecto gerado não compilava: classe `RedisRateLimitFilter` em ficheiro `DisabledRateLimitFilter.java` e chamada CORS sem argumentos. | FIXED; verificado por `mvn test` em projectos gerados. |
| JINIT-019 | MEDIUM | Testes gerados referenciavam variáveis não declaradas e a arquitectura hexagonal criava bean duplicado. | FIXED; 6/6 testes passam em quatro arquitecturas. |
| JINIT-020 | MEDIUM | Contexto de testes Spring falhava sem segredos JWT. | FIXED com configuração de teste fictícia, nunca usada em produção. |
| JINIT-021 | MEDIUM | Nome `jinit` tem colisões em repositórios e executáveis; risco de marca não confirmado. | DOCUMENTADO em `docs/NAME_COLLISION_RESEARCH.md`; identidade centralizada em `io.jinit.Brand`. |

## Changes implemented in 0.3.0-SNAPSHOT

- Centralized input normalization (leading/trailing whitespace and blank-as-default).
- Java package validation based on `SourceVersion` identifier/keyword rules, with precise issue codes and a style warning for single-segment packages.
- Automated JUnit 5 regression tests for normalization and package validation.
- Build artifacts removed from version control.

## Changes implemented in 0.2.0-rc1

- Bounded Initializr response download.
- Bounded ZIP expansion with ZIP Slip checks retained.
- Strict CLI option validation and duplicate-option rejection.
- Live Spring Initializr metadata validation for Java versions and dependency IDs (HAL/JSON v2.3).
- Strict boolean and rate-limit failure-mode parsing.
- Java package identifier and reserved-keyword validation.
- Security profile defaults: development, standard, strict, custom.
- Configurable rate-limit maximum, window, temporary-block duration and Redis failure mode.
- Configurable BCrypt strength with range validation.
- Redis resources generated only when rate limiting is enabled.
- Transactional project generation using a temporary directory.
- `jinit verify` alias and additional structural consistency checks.
- Expanded offline self-tests and documentation.

## Residual risks

- No external Initializr response has been validated in this run.
- No generated Spring Boot project was compiled with Maven.
- Redis Lua behavior has not been integration-tested against a live Redis server in this run.
- Generated Java templates are source-inspected and structure-checked, but not compiled against the current Spring Boot dependency graph here.
- Security policy still requires application-specific threat modeling, authorization rules, deployment hardening and maintenance.

## Audit conclusion

The 0.2.0-rc1 candidate is a more defensive and configurable evolution of the existing MVP, but it is not the complete security platform described in the product vision. The remaining work is explicitly listed rather than represented as implemented.
