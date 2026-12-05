# Security Configuration

## Configuration model

This version exposes options through the initial `jinit create` flow and writes the selected values into:

- `src/main/resources/application.yml`
- `.env.example`
- `jinit-manifest.json`
- `README-JINIT.md`
- `docs/SECURITY-BASELINE.md`

The generated application configuration can be overridden through environment variables. Keep secrets outside source control.

## Supported configuration

| Setting | CLI option / environment variable | Current behavior |
|---|---|---|
| Security profile | `--security-profile` | `development`, `standard`, `strict`, `custom` |
| JWT access TTL | `JWT_ACCESS_TTL` | Defaults to 15 minutes; accepts Spring duration syntax |
| JWT key ID | `JWT_CURRENT_KID`, `JWT_PREVIOUS_KID` | Active and previous signing key |
| JWT secrets | `JWT_CURRENT_SECRET`, `JWT_PREVIOUS_SECRET` | Base64-encoded HMAC keys; generated locally |
| CORS origins | `CORS_ALLOWED_ORIGINS` | Explicit allowed-origin list |
| BCrypt work factor | `--bcrypt-strength`, `BCRYPT_STRENGTH` | 10–14; this bean is not yet connected to a login flow |
| Rate limit enabled | `--rate-limit`, `RATE_LIMIT_ENABLED` | Enables/disables Redis filter and Redis infrastructure |
| Requests per window | `--rate-limit-max`, `RATE_LIMIT_MAX_REQUESTS` | 1–1,000,000 |
| Window | `--rate-limit-window`, `RATE_LIMIT_WINDOW` | 1 ms–1 day |
| Temporary block | `--rate-limit-ban-duration`, `RATE_LIMIT_BAN_DURATION` | 1 ms–30 days |
| Redis failure mode | `--rate-limit-fail-mode`, `RATE_LIMIT_FAIL_OPEN` | `fail-closed` by default; strict profile forbids fail-open while enabled |

## Security profiles

Profiles are starting defaults, not complete security certifications:

- `development`: 300 requests per 1 minute; 5-minute temporary block.
- `standard`: 120 requests per 1 minute; 15-minute temporary block.
- `strict`: 60 requests per 1 minute; 30-minute temporary block.
- `custom`: starts from standard defaults and accepts individual overrides.

All profiles retain the same JWT bearer and BCrypt starter mechanisms in this version. The profile does not enable OAuth2, sessions, MFA or refresh-token flows.

## Redis behavior

When rate limiting is enabled, Redis is added as a generated dependency and Compose service. When disabled, those resources are omitted. The filter uses the socket peer address (`getRemoteAddr`) and must not trust arbitrary `X-Forwarded-For` values.

Redis failure defaults to fail-closed (HTTP 503). Fail-open is an explicit operational trade-off. It should not be used for sensitive endpoints without a documented risk decision.

## Authentication and password limitations

Only stateless bearer JWT validation is generated. `JwtTokenService` can issue an access token, but the application does not generate a login endpoint, user store, registration, recovery, MFA, refresh-token persistence or revocation.

The BCrypt bean is a prepared encoder for future identity work; it is not evidence that passwords are already being stored or authenticated.

## Changing configuration after generation

Edit `.env` or the corresponding Spring configuration values, then restart the application and run:

```bash
jinit verify .
./mvnw verify
```

`jinit verify` checks the generated layout and Redis consistency. It does not migrate source code between authentication mechanisms or add modules. There is no `jinit add ...` command in this release candidate.
