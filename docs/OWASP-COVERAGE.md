# OWASP Coverage Matrix — jinit 0.2.0-rc1

This is an implementation-status map, not an ASVS certification or penetration-test report. ASVS 5.0.0 Level 2 is an engineering reference target for applicable controls; this MVP has not been assessed against every requirement.

| Area | Current implementation | Status / evidence | Important limitation |
|---|---|---|---|
| Authentication | Stateless bearer JWT HS512 validation | PARTIALLY IMPLEMENTED; generated decoder and key-rotation test source | No login, account lifecycle, MFA, refresh tokens or revocation |
| Password storage | BCrypt `PasswordEncoder` bean; strength configurable 10–14 | PARTIALLY IMPLEMENTED; generated bean source | Not connected to user registration or login; Argon2id not generated |
| Authorization | All non-public routes require authentication; method security enabled | PARTIALLY IMPLEMENTED; generated SecurityConfig source | Business roles, resource ownership and per-object policies remain application work |
| JWT validation | Signature, algorithm, `kid`, issuer, audience, subject and temporal claims | IMPLEMENTED IN TEMPLATE; generated rotation test source | Generated app test suite was not run with Maven in this environment |
| Key rotation | Active and previous HS512 key IDs | IMPLEMENTED IN TEMPLATE; helper script and test source | One previous key only; compromise response remains operational responsibility |
| Rate limiting | Redis Lua fixed-window counter and temporary IP ban | IMPLEMENTED IN TEMPLATE when selected | Only by peer IP; Redis integration/concurrency not run here |
| Redis fail behavior | Fail-closed by default; optional fail-open | IMPLEMENTED IN TEMPLATE | Operators must choose based on endpoint sensitivity and availability needs |
| CORS | Explicit origin allowlist; credentials disabled | IMPLEMENTED IN TEMPLATE | Must be configured for the actual frontend/deployment |
| CSRF | Disabled for stateless bearer-header model | CONTEXT-DEPENDENT | Re-enable and configure protection if cookie/session authentication is introduced |
| Security headers | CSP, HSTS, X-Content-Type-Options, frame denial, Referrer-Policy, Permissions-Policy | IMPLEMENTED IN TEMPLATE | CSP must be adapted to application/frontend needs; HSTS requires HTTPS deployment |
| SQL injection | Project guidance recommends parameterized JPA/Spring Data | GUIDANCE ONLY | No business queries are generated; native SQL must be reviewed |
| XSS | CSP and safe-rendering guidance | PARTIALLY IMPLEMENTED | Contextual output encoding and safe frontend rendering are not provided by this API template |
| Error handling | Problem Details with generic unexpected-error response | IMPLEMENTED IN TEMPLATE | No request correlation/centralized audit pipeline yet |
| SSRF, upload, path traversal, deserialization | No business endpoints for these functions | NOT IMPLEMENTED / NOT APPLICABLE TO CURRENT SAMPLE | Must be designed when corresponding features are added |
| Dependency vulnerabilities | No integrated CVE scan | NOT IMPLEMENTED | Use external dependency scanning in CI |
| Security verification | Structural files and Redis consistency | PARTIALLY IMPLEMENTED | Not a vulnerability scanner, SAST, DAST or penetration test |

## Evidence boundary

The generator's offline tests verify parsing, validation, bounded response reading, ZIP path traversal, template consistency, basic project layout and generated shell-script syntax. The generated Spring Boot Maven tests were not executed because Maven is not installed in the build environment and no Initializr project was downloaded.
