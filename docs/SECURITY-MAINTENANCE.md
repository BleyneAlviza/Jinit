# Security Maintenance

## Current automated capabilities

- `jinit verify` / `jinit doctor`: validates generated baseline files and consistency between the rate-limit selection, Spring configuration and Docker Compose.
- Generated JUnit source tests: JWT key rotation and structural guardrails.
- `scripts/rotate-jwt-keys.sh`: creates a new active JWT signing key and keeps the previous key during a planned rotation window.
- `scripts/bootstrap-env.sh`: creates local environment secrets and sets `.env` permissions to `600`.

These features do not automatically monitor CVEs or prove runtime security.

## Manual maintenance checklist

1. Review Spring Boot and Spring Security release notes before upgrades.
2. Keep Maven dependencies updated and inspect transitive dependency changes.
3. Enable Dependabot or Renovate in the generated Git repository.
4. Consider OWASP Dependency-Check and generate an SBOM in CI.
5. Run tests and review security-sensitive diffs before merging.
6. Rotate JWT keys using the documented overlap procedure; remove old keys after old tokens have expired, unless compromise requires immediate invalidation.
7. Store production secrets in a secret manager rather than a committed file or shared `.env`.
8. Monitor authentication failures, authorization denials, rate-limit events and operational errors after the identity lifecycle is implemented.
9. Configure TLS, trusted reverse proxies, firewall rules, backups, retention and incident response for the deployment environment.

## Not implemented in this release

- Automated CVE scanning from the `jinit` CLI.
- Automatic dependency upgrades.
- SBOM generation/signing.
- SAST/DAST orchestration.
- Centralized security event export/retention management.
- `jinit update` or scheduled maintenance commands.

Do not interpret this guide as evidence that these controls are already wired into the project.
