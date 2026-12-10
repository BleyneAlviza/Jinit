# OWASP coverage — JInit 0.7.0-SNAPSHOT

This matrix describes the generated Spring Boot API baseline when the corresponding JInit options are enabled. It is not a certification, penetration-test report, or guarantee that an application built on top of the starter is secure.

| Area | Generated control | Status | Remaining boundary |
|---|---|---|---|
| Authentication | Register, login, refresh, logout and current-user endpoints when JWT authentication is selected | IMPLEMENTED IN TEMPLATE | MFA, password recovery, email verification, OAuth2/OIDC login and external identity providers are not generated |
| Password storage | Delegating password encoder with configurable BCrypt or Argon2id; encoded hashes only | IMPLEMENTED IN TEMPLATE | Password policy, compromise checks, credential-stuffing detection and operational rotation remain application/operator responsibilities |
| Access tokens | HS512 validation with key ID, signature, issuer, audience, subject and temporal-claim checks | IMPLEMENTED IN TEMPLATE | Access JWTs remain valid until expiry; use short TTLs and protect signing secrets with a production secret manager |
| Refresh tokens | 256-bit opaque tokens; SHA-256 hashes stored; one-time rotation, family reuse detection and revocation | IMPLEMENTED IN TEMPLATE | Raw refresh tokens are returned in the JSON response; browser clients must not put them in persistent script-readable storage |
| Concurrent refresh | Database row locking and transaction boundary around rotation/reuse detection | IMPLEMENTED IN TEMPLATE | Validate under the actual production database and multi-instance deployment |
| Authorization | Authenticated-by-default API, method security, ROLE_ADMIN routes and registration restricted to administrators unless explicitly enabled | IMPLEMENTED IN TEMPLATE | Business roles, tenant isolation, ownership checks and per-resource authorization must be added for each domain |
| Bootstrap administrator | Explicit opt-in bootstrap; no hard-coded credentials; skipped when an administrator already exists | IMPLEMENTED IN TEMPLATE | Set a one-time secret securely, then disable bootstrap and remove the password from the environment |
| Brute-force protection | Redis Lua fixed-window limiter with temporary IP bans; fail-closed default and configurable behaviour | IMPLEMENTED WHEN SELECTED | Primarily keyed by TCP peer IP; no per-account/per-identifier quota, WAF or managed IP reputation. Configure trusted proxies carefully |
| SQL injection | Spring Data derived queries and parameterized JPQL for generated authentication persistence; secure-query guidance | BASELINE + GUIDANCE | Any application-specific native SQL, dynamic query or external data access must use parameters and be reviewed |
| XSS | Strict response/error handling and Content-Security-Policy headers for the generated API | PARTIAL / CONTEXTUAL | The generator does not sanitize arbitrary strings or generate a frontend. Encode output for its HTML/JavaScript/URL context and never render untrusted data as HTML |
| CORS | Explicit origin allowlist, bounded methods/headers and credentials disabled | IMPLEMENTED IN TEMPLATE | Replace localhost defaults with the exact production frontend origins |
| CSRF | Disabled for stateless bearer-header authentication; no authentication cookie is issued by the generated flow | CONTEXT-DEPENDENT | Re-enable and configure CSRF protection if cookie/session authentication is introduced |
| Security headers | CSP, HSTS, X-Content-Type-Options, frame denial, Referrer-Policy and Permissions-Policy | IMPLEMENTED IN TEMPLATE | HTTPS and reverse-proxy configuration are deployment responsibilities; test CSP against the real frontend |
| Request validation | Bean Validation on generated auth DTOs, bounded field sizes/patterns and rejection of unknown JSON properties | IMPLEMENTED IN TEMPLATE | Add domain-specific validation and payload limits to new endpoints |
| Error disclosure | Problem Details with generic unexpected-error responses; stack traces, SQL details and exception messages are not returned to clients | IMPLEMENTED IN TEMPLATE | Add correlation IDs and centralized operational monitoring without logging secrets or request bodies |
| Audit events | Structured registration, login, refresh, reuse, logout and authorization-denial events; tokens and request bodies are not logged | IMPLEMENTED IN TEMPLATE | Retention, alerting, tamper resistance and export to a central audit system are operational work |
| Secrets | Random local secret bootstrap, .env exclusion, Unix mode 600, Windows user-only ACL and JWT key-rotation scripts | IMPLEMENTED FOR LOCAL DEVELOPMENT | Production should use a dedicated secret manager; never commit, share or bake .env into images |
| Dependency vulnerabilities | Maven dependency versions and build tests | NOT A VULNERABILITY SCAN | No automated CVE/SCA gate, SBOM generation or dependency policy is currently included |
| Security verification | Generated authentication, authorization, JWT-negative, refresh-rotation and structural regression tests | PARTIAL | Tests are not SAST, DAST, fuzzing, load testing or an independent penetration test |

## Important design notes

- There is no universal input sanitizer that safely prevents SQL injection and XSS. Use parameterized SQL/JPA queries for data access and context-aware output encoding for rendering.
- The generated API does not trust client-supplied roles: public registration assigns ROLE_USER; administrative authority comes from controlled persistence/bootstrap.
- The rate limiter deliberately uses the TCP peer address instead of blindly trusting X-Forwarded-For. Behind a reverse proxy, configure and validate trusted-proxy handling before relying on client-IP limits.
- The default CORS origins are development values. A production deployment must set the exact allowed origins.
- An application that adds file uploads, URL fetching, HTML rendering, multi-tenancy or business-specific resources needs additional controls for those features.

## Evidence boundary

The JInit self-test validates generated structure and configuration contracts. The Maven test suite validates generator logic. Generated application tests cover authentication flows, authorization-negative cases, JWT validation and refresh-token rotation. Static generation tests do not prove absence of vulnerabilities.

Before production, run the generated application against the selected database/Redis version, inspect dependency advisories, add domain-specific authorization tests, configure TLS and secrets, and perform independent security testing.
