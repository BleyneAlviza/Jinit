# Security Profiles

The 0.2.0-rc1 profiles are deliberately narrow. They currently choose default rate-limiting thresholds; they do not represent a complete set of authentication, authorization, session, MFA or OWASP controls.

| Profile | Max requests | Window | Temporary block | Redis unavailable |
|---|---:|---|---|---|
| DEVELOPMENT | 300 | 1 minute | 5 minutes | Fail-closed by default |
| STANDARD | 120 | 1 minute | 15 minutes | Fail-closed by default |
| STRICT | 60 | 1 minute | 30 minutes | Fail-closed; fail-open rejected while rate limiting is enabled |
| CUSTOM | Standard defaults | Configurable | Configurable | Explicitly configurable |

Example:

```bash
./jinit create --non-interactive \
  --name billing-api --package ao.example.billing \
  --security-profile custom \
  --rate-limit true \
  --rate-limit-max 80 \
  --rate-limit-window 1m \
  --rate-limit-ban-duration 10m \
  --rate-limit-fail-mode fail-closed \
  --bcrypt-strength 12
```

Profiles are editable starting points. The generator validates ranges and known incompatible settings, but it does not infer the application's full threat model.
