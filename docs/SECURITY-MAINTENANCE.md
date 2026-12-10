# Security Maintenance

## Automated controls in the JInit repository

- GitHub Actions CI runs Maven tests, CLI self-tests, app-image packaging and Linux/Windows install smoke tests.
- .github/workflows/security.yml runs Gitleaks secret scanning, CodeQL SAST, and Trivy filesystem checks for vulnerabilities, misconfiguration, secrets and licenses.
- The security workflow creates CodeQL/Trivy SARIF reports and a CycloneDX SBOM as downloadable workflow artifacts. It deliberately does not upload SARIF to GitHub Code Scanning, which may require Code Security to be enabled for private repositories.
- .github/dependabot.yml checks Maven and GitHub Actions dependencies weekly.
- The generated supply-chain-security module provides the same starter workflow and Dependabot configuration for projects that select it.
- jinit verify / jinit doctor validate generated baseline files and consistency between rate-limit selection, Spring configuration and Docker Compose.
- Generated JUnit tests cover JWT key rotation and structural guardrails.
- scripts/rotate-jwt-keys.sh rotates JWT signing keys with an overlap period.
- scripts/bootstrap-env.sh creates local environment secrets and applies .env mode 600.

## Manual controls still required

1. Protect the default branch in GitHub settings: require pull requests, at least one review, status checks and restrict force pushes/deletion.
2. Enable 2FA/passkeys for maintainers and apply least-privilege repository access.
3. Review Dependabot PRs and scanner artefacts; a successful workflow does not mean zero risk.
4. Run a human code review and penetration test before a production release and periodically thereafter.
5. Configure TLS 1.2+ (prefer TLS 1.3), private database networking, backups, firewall/WAF, trusted reverse proxies and deployment secret management.
6. Configure container runtime hardening, non-root execution, read-only filesystem where compatible, network segmentation and image patching.
7. Add an incident-response contact, notification path, runbook and restoration exercise.
8. Review authorization and resource ownership for every endpoint; generic IDOR protection cannot be inferred from the scaffold alone.

## Scope and limitations

- SAST and dependency/secret scanning are analysis aids, not proof of security; review findings and false positives.
- Scanner output is stored as workflow artifacts. Uploading SARIF to GitHub Code Scanning is optional and depends on Code Security availability for the repository.
- MFA TOTP, WebAuthn, payment-provider integrations, account-recovery delivery, antivirus, KMS/Vault and webhook provider signatures require application/provider-specific implementation and integration tests.
- resource-ownership generates a policy contract and test checklist; it does not automatically secure every route or tenant boundary.
- Backups, TLS, WAF, branch protection, 2FA, code review and pentests require deployment or GitHub configuration outside the generated Java source.

Do not interpret the presence of a workflow or scaffold as certification or a guarantee that an application is secure.
