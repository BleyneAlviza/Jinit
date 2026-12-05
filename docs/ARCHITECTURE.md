# Architecture — jinit 0.2.0-rc1

## Generator architecture

The generator is a standalone Java 21 command-line application using the JDK standard library.

Current execution flow:

1. Parse command and options.
2. Resolve interactive or non-interactive configuration.
3. Validate package names, syntactic Java version format and security parameters.
4. Fetch Spring Initializr HAL/JSON metadata (`Accept: application/vnd.initializr.v2.3+json`) and check Java version and dependency IDs against the live capability list.
5. Build the Spring Initializr request and dependency list.
6. Download the ZIP with a response-size limit.
7. Extract into a temporary sibling directory with path and decompression limits.
8. Render the selected layered Spring Boot baseline and project documentation.
9. Run structural verification.
10. Move the complete generated project into its final destination.

The final destination is not populated until generation and structural verification succeed.

## Current generator implementation

- Entry point: `src/main/java/io/jinit/JInit.java`
- Build: `scripts/build.sh`
- Packaging: executable JAR under `dist/jinit.jar`
- Generated application dependencies: selected through Spring Initializr
- Project build system: Maven
- Generated architecture: layered only

The generator implementation remains concentrated in a single source file with static template methods. This is functional for the current MVP but is an architectural maintenance risk.

## Generated layered architecture

The starter groups code under the selected Java package:

- `modules`: API controllers and future business modules
- `common`: cross-cutting exceptions and shared components
- `config/security`: Spring Security, JWT, CORS and optional Redis rate limiting
- `src/test`: JWT rotation and structural regression tests

Controllers are expected to delegate to services/use cases and must not access repositories directly.

## Security architecture currently generated

- Stateless Spring Security resource server.
- HS512 JWT decoder with active and previous key IDs.
- JWT token issuer service intended to be called only after authenticating a real user.
- BCrypt `PasswordEncoder` bean with configurable strength; no login or password persistence flow yet.
- Optional Redis rate limit filter implemented as a Spring Security-chain filter.
- CORS allowlist and security headers.
- Problem Details error responses.

## Not currently supported

- Hexagonal, Clean Architecture or Modular Monolith generation.
- Session authentication, OAuth2 login/OIDC client or hybrid login.
- User registration/login, account recovery, MFA and refresh tokens.
- Per-user/per-route rate limiting.
- Post-generation code mutation commands such as `jinit add security`.
- Automated dependency scanning or full application security analysis.

These are roadmap items, not hidden or partially claimed features.
