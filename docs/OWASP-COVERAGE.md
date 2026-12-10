# OWASP coverage — JInit 1.0.0-SNAPSHOT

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
| Payments | Authenticated payment endpoint; required Idempotency-Key; subject-scoped SHA-256 key digest and atomic unique insert; fail-closed unconfigured gateway | PARTIAL / SAFE SCAFFOLD | No provider adapter, server-to-server confirmation, reconciliation, expiry/retention, request fingerprint or original-response replay |
| Webhooks | Optional public callback route only when module selected; HMAC-SHA256 constant-time comparison, five-minute timestamp window, required event ID, persistent event ID and payload hash | PARTIAL / SECURITY SCAFFOLD | Confirm provider signing format; implement provider event processing, business effects and payment reconciliation. Generic timestamp.payload is not universal |
| Idempotency | Validates key/namespace, stores only SHA-256 namespaced digest and uses a unique database insert to prevent concurrent duplicate reservation | PARTIAL | No expiry/cleanup, request fingerprint, response storage or replay. It is not a complete financial HTTP idempotency implementation |
| Account recovery | Strong random one-time token generation, SHA-256 hash storage and consumption contract | PARTIAL | No email/SMS delivery, channel verification, abuse throttling or final password-reset workflow |
| Resource ownership / IDOR | Ownership policy contract and checklist | GUIDANCE / CONTRACT | Does not enforce resource ownership automatically; application must load owner from persistence and apply checks in every resource use case |
| Notifications | Channel abstraction and development adapter | SCAFFOLD | SMTP, SMS, WhatsApp and provider delivery require real adapters and credential handling |
| Audit | Structured audit event contract/adapter with sensitive-data warnings | PARTIAL | Central immutable storage, retention, alerting and SIEM export are deployment work |
| Secure uploads | Upload policy starter contract | SCAFFOLD | Content-based MIME detection, size enforcement, storage outside webroot, random names, malware scanning and access controls must be completed |
| MFA TOTP | Provider/verification interfaces | CONTRACT ONLY | Provisioning, RFC 6238 verification, replay prevention, recovery codes and enforcement are not complete |
| WebAuthn | Credential/challenge persistence contracts and model | CONTRACT ONLY | Full FIDO ceremony, RP ID/origin validation, attestation and signature validation require a vetted implementation |
| SSRF protection | Initial exact-host allowlist contract | PARTIAL | DNS rebinding, private/reserved IPs, IPv6, redirects and destination pinning are not fully handled |
| Password breach check | Provider interface | CONTRACT ONLY | Integrate a vetted privacy-preserving breach-check provider; never submit or log plaintext passwords |
| Field encryption | Field encryption provider contract | CONTRACT ONLY | Authenticated encryption, envelope encryption, KMS/Vault, key rotation and migrations are not implemented end-to-end |
| Observability | Actuator dependency and module documentation | BASELINE / PARTIAL | Metrics, traces, centralized logs, alerts, dashboards and retention require operational integration |
| Supply chain | Generated Gitleaks, CodeQL, Trivy, CycloneDX SBOM and Dependabot workflow files | IMPLEMENTED IN GENERATED PROJECT | Does not enable repository 2FA, branch protection, mandatory reviews, secret-scope policy, artifact signing or penetration testing |
| Optional Spring Initializr packages | User-selected additional packages validated against the selected version catalog and recorded in manifest | IMPLEMENTED IN GENERATOR | Package compatibility/transitive behaviour still needs the generated project build and application-level tests |


## Important design notes

- There is no universal input sanitizer that safely prevents SQL injection and XSS. Use parameterized SQL/JPA queries for data access and context-aware output encoding for rendering.
- The generated API does not trust client-supplied roles: public registration assigns ROLE_USER; administrative authority comes from controlled persistence/bootstrap.
- The rate limiter deliberately uses the TCP peer address instead of blindly trusting X-Forwarded-For. Behind a reverse proxy, configure and validate trusted-proxy handling before relying on client-IP limits.
- The default CORS origins are development values. A production deployment must set the exact allowed origins.
- An application that adds file uploads, URL fetching, HTML rendering, multi-tenancy or business-specific resources needs additional controls for those features.
- Payments, Webhooks and Idempotency deliberately generate fail-safe starter code, not a payment-provider integration. An HTTP 202 from a signed webhook means that the callback was accepted/stored, not that a payment has been reconciled or settled.
- The public webhook route is added only when Webhooks is selected. It remains protected by HMAC verification, timestamp validation and unique event IDs; verify the signing scheme against the chosen provider.
- Payment idempotency is scoped to the authenticated subject and stores only a SHA-256 digest. Add expiry, request fingerprinting and response replay before treating it as a complete financial idempotency system.

## Evidence boundary

The JInit self-test validates generated structure and configuration contracts. The Maven test suite validates generator logic. Generated application tests cover authentication flows, authorization-negative cases, JWT validation and refresh-token rotation. Static generation tests do not prove absence of vulnerabilities.

Before production, run the generated application against the selected database/Redis version, inspect dependency advisories, add domain-specific authorization tests, configure TLS and secrets, and perform independent security testing.
