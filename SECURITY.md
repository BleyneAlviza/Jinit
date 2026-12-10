# Security Policy

## Reporting a vulnerability

Please do not publish exploitable details in public issues or discussions. Use GitHub's private vulnerability reporting / Security Advisories feature for this repository. Include the affected version or commit, impact, reproduction steps, and any safe proof-of-concept that does not expose real user data.

Do not include credentials, access tokens, personal data or production customer information in a report.

## Maintainer response

The maintainers will triage the report, determine affected releases, coordinate a fix and publish an advisory when disclosure is appropriate. Response and remediation times depend on severity and the ability to reproduce the issue.

## Supported release

Until the first stable release is published, the active development branch is feat/1.0.0. A snapshot build is not a production-supported security release.

## Security controls

The repository runs automated tests, secret scanning, CodeQL analysis, Trivy filesystem scanning and dependency update checks. Scanner outputs are retained as workflow artifacts. These controls do not replace manual review, penetration testing or deployment hardening.
