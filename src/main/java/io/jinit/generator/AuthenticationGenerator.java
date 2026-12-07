package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Gera o fluxo de autenticação local, adaptado à arquitectura escolhida. */
public final class AuthenticationGenerator {
    private AuthenticationGenerator() {}

    public record Layout(String model, String repository, String service, String web, String dto,
                         String security, String root) {}

    public static Layout layout(ProjectConfig config) {
        String p = config.packageName();
        return switch (config.architecture()) {
            case "hexagonal" -> new Layout(p + ".domain.model", p + ".infrastructure.adapter.out.persistence",
                    p + ".application.service", p + ".infrastructure.adapter.in.web", p + ".application.port.in",
                    p + ".configuration", p);
            case "clean" -> new Layout(p + ".domain.model", p + ".infrastructure.persistence",
                    p + ".application.service", p + ".presentation", p + ".application.usecase",
                    p + ".configuration", p);
            case "modular" -> new Layout(p + ".modules.authentication.model", p + ".modules.authentication.repository",
                    p + ".modules.authentication.service", p + ".modules.authentication.web",
                    p + ".modules.authentication.dto", p + ".config.security", p);
            default -> new Layout(p + ".modules.auth.model", p + ".modules.auth.repository",
                    p + ".modules.auth.service", p + ".modules.auth.web", p + ".modules.auth.dto",
                    p + ".config.security", p);
        };
    }

    public static void apply(ProjectConfig config, Path projectRoot) throws IOException {
        if (!config.authenticationEnabled()) return;
        Layout layout = layout(config);
        Path main = projectRoot.resolve("src/main/java").resolve(layout.root().replace('.', '/'));
        Path test = projectRoot.resolve("src/test/java").resolve(layout.root().replace('.', '/'));
        write(main, layout, layout.model(), "AppUser.java", appUser(layout));
        write(main, layout, layout.model(), "RefreshToken.java", refreshToken(layout));
        write(main, layout, layout.repository(), "UserRepository.java", userRepository(layout));
        write(main, layout, layout.repository(), "RefreshTokenRepository.java", refreshTokenRepository(layout));
        write(main, layout, layout.dto(), "RegisterRequest.java", registerRequest(layout));
        write(main, layout, layout.dto(), "LoginRequest.java", loginRequest(layout));
        write(main, layout, layout.dto(), "RefreshRequest.java", refreshRequest(layout));
        write(main, layout, layout.dto(), "AuthResponse.java", authResponse(layout));
        write(main, layout, layout.dto(), "UserResponse.java", userResponse(layout));
        write(main, layout, layout.service(), "AuthException.java", authException(layout));
        write(main, layout, layout.service(), "SecurityAuditLogger.java", auditLogger(layout));
        write(main, layout, layout.service(), "RefreshTokenService.java", refreshTokenService(layout, config));
        write(main, layout, layout.service(), "AuthService.java", authService(layout, config));
        write(main, layout, layout.web(), "AuthController.java", authController(layout, config));
        write(main, layout, layout.web(), "AdminController.java", adminController(layout));
        write(main, layout, layout.security(), "AuthExceptionHandler.java", authExceptionHandler(layout));
        write(main, layout, layout.security(), "AuthPasswordConfig.java", passwordConfig(layout, config));
        write(main, layout, layout.service(), "AdminBootstrapRunner.java", adminBootstrapRunner(layout));
        Path docs = projectRoot.resolve("docs");
        Files.createDirectories(docs);
        Files.writeString(docs.resolve("AUTHENTICATION.md"), generatedAuthenticationDocs(config));
        write(test, layout, layout.service(), "AuthFlowTest.java", authFlowTest(layout, config));
        write(test, layout, layout.web(), "AuthApiAuthorizationTest.java", authorizationTest(layout, config.publicRegistration()));
        write(test, layout, layout.root() + ".config.security", "JwtNegativeCasesTest.java",
                jwtNegativeCasesTest(layout.root() + ".config.security"));
    }

    private static void write(Path base, Layout layout, String packageName, String fileName, String content)
            throws IOException {
        Path file = base.resolve(packageName.substring(layout.root().length() + 1).replace('.', '/')).resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading());
    }

    private static String appUser(Layout layout) { return """
            package %s;

            import jakarta.persistence.Column;
            import jakarta.persistence.Entity;
            import jakarta.persistence.GeneratedValue;
            import jakarta.persistence.GenerationType;
            import jakarta.persistence.Id;
            import jakarta.persistence.PreUpdate;
            import jakarta.persistence.Table;
            import jakarta.persistence.UniqueConstraint;
            import java.time.Instant;

            @Entity
            @Table(name = "app_users", uniqueConstraints = {
                    @UniqueConstraint(name = "uk_app_users_username", columnNames = "username"),
                    @UniqueConstraint(name = "uk_app_users_email", columnNames = "email")})
            public class AppUser {
                @Id
                @GeneratedValue(strategy = GenerationType.IDENTITY)
                private Long id;

                @Column(length = 80)
                private String username;

                @Column(length = 160)
                private String email;

                @Column(name = "password_hash", nullable = false, length = 256)
                private String passwordHash;

                @Column(nullable = false)
                private boolean enabled = true;

                @Column(nullable = false, length = 160)
                private String roles = "ROLE_USER";

                @Column(name = "created_at", nullable = false, updatable = false)
                private Instant createdAt = Instant.now();

                @Column(name = "updated_at", nullable = false)
                private Instant updatedAt = Instant.now();

                public Long getId() { return id; }
                public void setId(Long id) { this.id = id; }
                public String getUsername() { return username; }
                public void setUsername(String username) { this.username = username; }
                public String getEmail() { return email; }
                public void setEmail(String email) { this.email = email; }
                public String getPasswordHash() { return passwordHash; }
                public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
                public boolean isEnabled() { return enabled; }
                public void setEnabled(boolean enabled) { this.enabled = enabled; }
                public String getRoles() { return roles; }
                public void setRoles(String roles) { this.roles = roles; }
                public Instant getCreatedAt() { return createdAt; }
                public Instant getUpdatedAt() { return updatedAt; }

                @PreUpdate
                void touch() { this.updatedAt = Instant.now(); }
            }
            """.formatted(layout.model()); }

    private static String refreshToken(Layout layout) { return """
            package %s;

            import jakarta.persistence.Column;
            import jakarta.persistence.Entity;
            import jakarta.persistence.GeneratedValue;
            import jakarta.persistence.GenerationType;
            import jakarta.persistence.Id;
            import jakarta.persistence.Index;
            import jakarta.persistence.Table;
            import jakarta.persistence.Version;
            import java.time.Instant;

            /** Only hashes are stored. The raw token is returned once and never persisted. */
            @Entity
            @Table(name = "refresh_tokens", indexes = @Index(name = "idx_refresh_family", columnList = "family_id"))
            public class RefreshToken {
                @Id
                @GeneratedValue(strategy = GenerationType.IDENTITY)
                private Long id;

                @Column(name = "token_hash", nullable = false, unique = true, length = 64)
                private String tokenHash;

                @Column(name = "family_id", nullable = false, length = 64)
                private String familyId;

                @Column(name = "user_id", nullable = false)
                private Long userId;

                @Column(name = "expires_at", nullable = false)
                private Instant expiresAt;

                @Column(name = "revoked_at")
                private Instant revokedAt;

                @Column(name = "replaced_by_hash", length = 64)
                private String replacedByHash;

                @Column(name = "created_at", nullable = false, updatable = false)
                private Instant createdAt = Instant.now();

                @Version
                private long version;

                public Long getId() { return id; }
                public String getTokenHash() { return tokenHash; }
                public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
                public String getFamilyId() { return familyId; }
                public void setFamilyId(String familyId) { this.familyId = familyId; }
                public Long getUserId() { return userId; }
                public void setUserId(Long userId) { this.userId = userId; }
                public Instant getExpiresAt() { return expiresAt; }
                public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
                public Instant getRevokedAt() { return revokedAt; }
                public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }
                public String getReplacedByHash() { return replacedByHash; }
                public void setReplacedByHash(String replacedByHash) { this.replacedByHash = replacedByHash; }
                public long getVersion() { return version; }
            }
            """.formatted(layout.model()); }

    private static String userRepository(Layout layout) { return """
            package %s;

            import %s.AppUser;
            import java.util.Optional;
            import org.springframework.data.jpa.repository.JpaRepository;

            public interface UserRepository extends JpaRepository<AppUser, Long> {
                Optional<AppUser> findByUsernameIgnoreCase(String username);
                Optional<AppUser> findByEmailIgnoreCase(String email);
                boolean existsByUsernameIgnoreCase(String username);
                boolean existsByEmailIgnoreCase(String email);
                boolean existsByRoles(String role);
            }
            """.formatted(layout.repository(), layout.model()); }

    private static String refreshTokenRepository(Layout layout) { return """
            package %s;

            import %s.RefreshToken;
            import java.util.List;
            import java.util.Optional;
            import org.springframework.data.jpa.repository.JpaRepository;
            import org.springframework.data.jpa.repository.Lock;
            import org.springframework.data.jpa.repository.Query;
            import org.springframework.data.repository.query.Param;
            import jakarta.persistence.LockModeType;

            public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {
                Optional<RefreshToken> findByTokenHash(String tokenHash);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshToken token where token.tokenHash = :tokenHash")
                Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshToken token where token.familyId = :familyId")
                List<RefreshToken> findByFamilyIdForUpdate(@Param("familyId") String familyId);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshToken token where token.userId = :userId")
                List<RefreshToken> findByUserIdForUpdate(@Param("userId") Long userId);
            }
            """.formatted(layout.repository(), layout.model()); }

    private static String registerRequest(Layout layout) { return """
            package %s;

            import jakarta.validation.constraints.Email;
            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Pattern;
            import jakarta.validation.constraints.Size;

            /** Never accepts roles: public registration cannot assign privileged roles. */
            public record RegisterRequest(
                    @Size(max = 80) @Pattern(regexp = "^[A-Za-z0-9._-]*$") String username,
                    @Email @Size(max = 160) String email,
                    @NotBlank @Size(min = 12, max = 128) String password) { }
            """.formatted(layout.dto()); }

    private static String loginRequest(Layout layout) { return """
            package %s;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;

            public record LoginRequest(
                    @NotBlank @Size(max = 160) String identifier,
                    @NotBlank @Size(max = 128) String password) { }
            """.formatted(layout.dto()); }

    private static String refreshRequest(Layout layout) { return """
            package %s;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;

            public record RefreshRequest(@NotBlank @Size(max = 256) String refreshToken) { }
            """.formatted(layout.dto()); }

    private static String authResponse(Layout layout) { return """
            package %s;

            public record AuthResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) { }
            """.formatted(layout.dto()); }

    private static String userResponse(Layout layout) { return """
            package %s;

            public record UserResponse(Long id, String username, String email, String roles, boolean enabled) { }
            """.formatted(layout.dto()); }

    private static String authException(Layout layout) { return """
            package %s;

            import org.springframework.http.HttpStatus;

            /** Generic authentication error: messages never reveal which identifier failed. */
            public class AuthException extends RuntimeException {
                private final HttpStatus status;
                private final String code;

                public AuthException(HttpStatus status, String code, String message) {
                    super(message);
                    this.status = status;
                    this.code = code;
                }

                public HttpStatus status() { return status; }
                public String code() { return code; }

                public static AuthException invalidCredentials() {
                    return new AuthException(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Invalid credentials.");
                }

                public static AuthException conflict(String message) {
                    return new AuthException(HttpStatus.CONFLICT, "duplicate_identifier", message);
                }

                public static AuthException revoked() {
                    return new AuthException(HttpStatus.UNAUTHORIZED, "token_revoked", "Refresh token is no longer valid.");
                }
            }
            """.formatted(layout.service()); }

    private static String auditLogger(Layout layout) { return """
            package %s;

            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.stereotype.Component;

            /** Structured audit events. Never logs secrets, tokens, hashes or request bodies. */
            @Component
            public class SecurityAuditLogger {
                private static final Logger log = LoggerFactory.getLogger(SecurityAuditLogger.class);

                public void registrationSucceeded(Long userId) {
                    log.info("event=REGISTER outcome=SUCCESS userId={}", userId);
                }

                public void registrationRejected(String reason) {
                    log.warn("event=REGISTER outcome=REJECTED reason={}", reason);
                }

                public void loginSucceeded(Long userId) {
                    log.info("event=LOGIN outcome=SUCCESS userId={}", userId);
                }

                public void loginFailed(String reason) {
                    log.warn("event=LOGIN outcome=FAILURE reason={}", reason);
                }

                public void refreshRotated(Long userId, String familyId) {
                    log.info("event=REFRESH outcome=ROTATED userId={} family={}", userId, familyId);
                }

                public void reuseDetected(String familyId) {
                    log.warn("event=REFRESH outcome=REUSE_DETECTED family={}", familyId);
                }

                public void refreshRejected(Long userId, String reason) {
                    log.warn("event=REFRESH outcome=REJECTED userId={} reason={}", userId, reason);
                }

                public void logout(Long userId) {
                    log.info("event=LOGOUT outcome=SUCCESS userId={}", userId);
                }

                public void authorizationDenied(String path) {
                    log.warn("event=AUTHORIZATION outcome=DENIED path={}", path);
                }
            }
            """.formatted(layout.service()); }

    private static String refreshTokenService(Layout layout, ProjectConfig config) { return """
            package %s;

            import %s.RefreshToken;
            import %s.RefreshTokenRepository;
            import java.nio.charset.StandardCharsets;
            import java.security.MessageDigest;
            import java.security.SecureRandom;
            import java.time.Duration;
            import java.time.Instant;
            import java.util.Base64;
            import java.util.HexFormat;
            import java.util.UUID;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.stereotype.Service;
            import org.springframework.transaction.annotation.Transactional;

            /** Opaque refresh tokens: 256 bits of randomness, only SHA-256 hashes are stored. */
            @Service
            public class RefreshTokenService {
                private final RefreshTokenRepository repository;
                private final SecureRandom random = new SecureRandom();
                private final Duration ttl;

                public RefreshTokenService(RefreshTokenRepository repository,
                                           @Value("${jinit.security.tokens.refresh-expiration:%s}") Duration ttl) {
                    this.repository = repository;
                    this.ttl = ttl;
                }

                @Transactional
                public IssuedToken issue(Long userId, String familyId) {
                    byte[] bytes = new byte[32];
                    random.nextBytes(bytes);
                    String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
                    RefreshToken token = new RefreshToken();
                    token.setTokenHash(hash(raw));
                    token.setFamilyId(familyId);
                    token.setUserId(userId);
                    token.setExpiresAt(Instant.now().plus(ttl));
                    repository.save(token);
                    return new IssuedToken(raw, token.getTokenHash());
                }

                /** Revokes the complete family in the caller transaction. */
                @Transactional
                public void revokeFamily(String familyId) {
                    revoke(repository.findByFamilyIdForUpdate(familyId));
                }

                @Transactional
                public void revokeAllForUser(Long userId) {
                    revoke(repository.findByUserIdForUpdate(userId));
                }

                private void revoke(java.util.List<RefreshToken> tokens) {
                    Instant now = Instant.now();
                    for (RefreshToken token : tokens) {
                        if (token.getRevokedAt() == null) token.setRevokedAt(now);
                    }
                    repository.saveAll(tokens);
                }

                public String hash(String rawToken) {
                    try {
                        byte[] digest = MessageDigest.getInstance("SHA-256")
                                .digest(rawToken.getBytes(StandardCharsets.UTF_8));
                        return HexFormat.of().formatHex(digest);
                    } catch (Exception ex) {
                        throw new IllegalStateException("SHA-256 indisponível.", ex);
                    }
                }

                public String newFamilyId() { return UUID.randomUUID().toString(); }

                public record IssuedToken(String raw, String hash) { }
            }
            """.formatted(layout.service(), layout.model(), layout.repository(), config.refreshTokenTtl()); }

    private static String authService(Layout layout, ProjectConfig config) { return """
            package %s;

            import %s.AppUser;
            import %s.AuthException;
            import %s.AuthResponse;
            import %s.LoginRequest;
            import %s.RefreshRequest;
            import %s.RefreshToken;
            import %s.RefreshTokenRepository;
            import %s.RefreshTokenService;
            import %s.RegisterRequest;
            import %s.SecurityAuditLogger;
            import %s.UserRepository;
            import %s.UserResponse;
            import %s.JwtTokenService;
            import java.time.Duration;
            import java.time.Instant;
            import java.util.List;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.security.crypto.password.PasswordEncoder;
            import org.springframework.stereotype.Service;
            import org.springframework.transaction.PlatformTransactionManager;
            import org.springframework.transaction.support.TransactionTemplate;
            import org.springframework.transaction.annotation.Transactional;

            @Service
            public class AuthService {
                private final UserRepository users;
                private final RefreshTokenRepository refreshTokens;
                private final RefreshTokenService refreshTokenService;
                private final PasswordEncoder encoder;
                private final JwtTokenService jwt;
                private final SecurityAuditLogger audit;
                private final String loginIdentifier;
                private final Duration accessTtl;
                private final boolean rehashOnSuccess;
                private final TransactionTemplate transactions;

                public AuthService(UserRepository users, RefreshTokenRepository refreshTokens,
                                   RefreshTokenService refreshTokenService, PasswordEncoder encoder,
                                   JwtTokenService jwt, SecurityAuditLogger audit,
                                   PlatformTransactionManager transactionManager,
                                   @Value("${jinit.security.authentication.identifier:%s}") String loginIdentifier,
                                   @Value("${security.jwt.access-token-ttl:%s}") Duration accessTtl,
                                   @Value("${jinit.security.authentication.rehash-on-success:true}") boolean rehashOnSuccess) {
                    this.users = users;
                    this.refreshTokens = refreshTokens;
                    this.refreshTokenService = refreshTokenService;
                    this.encoder = encoder;
                    this.jwt = jwt;
                    this.audit = audit;
                    this.loginIdentifier = loginIdentifier;
                    this.accessTtl = accessTtl;
                    this.rehashOnSuccess = rehashOnSuccess;
                    this.transactions = new TransactionTemplate(transactionManager);
                }

                @Transactional
                public UserResponse register(RegisterRequest request) {
                    String username = normalize(request.username());
                    String email = normalize(request.email());
                    if (username.isEmpty() && email.isEmpty()) {
                        audit.registrationRejected("missing-identifier");
                        throw new IllegalArgumentException("An identifier is required.");
                    }
                    if (email.isEmpty() && loginIdentifier.equals("email")) {
                        audit.registrationRejected("email-required");
                        throw new IllegalArgumentException("Email is required.");
                    }
                    if (username.isEmpty() && loginIdentifier.equals("username")) {
                        audit.registrationRejected("username-required");
                        throw new IllegalArgumentException("Username is required.");
                    }
                    if ((!email.isEmpty() && users.existsByEmailIgnoreCase(email))
                            || (!username.isEmpty() && users.existsByUsernameIgnoreCase(username))) {
                        audit.registrationRejected("duplicate-identifier");
                        throw AuthException.conflict("Identifier already registered.");
                    }
                    AppUser user = new AppUser();
                    user.setUsername(username);
                    user.setEmail(email);
                    user.setPasswordHash(encoder.encode(request.password()));
                    user.setRoles("ROLE_USER");
                    user.setEnabled(true);
                    users.save(user);
                    audit.registrationSucceeded(user.getId());
                    return toResponse(user);
                }

                @Transactional
                public AuthResponse login(LoginRequest request) {
                    String identifier = normalize(request.identifier());
                    AppUser user = findByIdentifier(identifier);
                    if (user == null || !user.isEnabled() || !encoder.matches(request.password(), user.getPasswordHash())) {
                        audit.loginFailed("invalid-credentials");
                        throw AuthException.invalidCredentials();
                    }
                    if (rehashOnSuccess && encoder.upgradeEncoding(user.getPasswordHash())) {
                        user.setPasswordHash(encoder.encode(request.password()));
                        users.save(user);
                    }
                    String family = refreshTokenService.newFamilyId();
                    RefreshTokenService.IssuedToken issued = refreshTokenService.issue(user.getId(), family);
                    audit.loginSucceeded(user.getId());
                    return response(user, issued.raw());
                }

                /**
                 * The token row is locked inside one transaction. A concurrent refresh waits,
                 * observes the committed rotation, revokes the family, and is rejected only
                 * after that revocation has committed.
                 */
                public AuthResponse refresh(RefreshRequest request) {
                    String hash = refreshTokenService.hash(request.refreshToken());
                    RefreshOutcome outcome = transactions.execute(status -> {
                        RefreshToken current = refreshTokens.findByTokenHashForUpdate(hash).orElse(null);
                        if (current == null) {
                            audit.refreshRejected(null, "unknown-token");
                            return RefreshOutcome.rejected();
                        }

                        if (current.getRevokedAt() != null || current.getReplacedByHash() != null) {
                            refreshTokenService.revokeFamily(current.getFamilyId());
                            audit.reuseDetected(current.getFamilyId());
                            return RefreshOutcome.rejected();
                        }
                        if (!current.getExpiresAt().isAfter(Instant.now())) {
                            refreshTokenService.revokeFamily(current.getFamilyId());
                            audit.refreshRejected(current.getUserId(), "expired-token");
                            return RefreshOutcome.rejected();
                        }

                        AppUser user = users.findById(current.getUserId()).orElse(null);
                        if (user == null || !user.isEnabled()) {
                            refreshTokenService.revokeAllForUser(current.getUserId());
                            audit.refreshRejected(current.getUserId(), user == null ? "user-not-found" : "account-disabled");
                            return RefreshOutcome.rejected();
                        }

                        RefreshTokenService.IssuedToken next = refreshTokenService.issue(current.getUserId(), current.getFamilyId());
                        current.setReplacedByHash(next.hash());
                        current.setRevokedAt(Instant.now());
                        refreshTokens.save(current);
                        audit.refreshRotated(current.getUserId(), current.getFamilyId());
                        return RefreshOutcome.success(response(user, next.raw()));
                    });
                    if (outcome == null || outcome.isRejected()) throw AuthException.revoked();
                    return outcome.response();
                }

                private record RefreshOutcome(AuthResponse response, boolean isRejected) {
                    static RefreshOutcome success(AuthResponse response) { return new RefreshOutcome(response, false); }
                    static RefreshOutcome rejected() { return new RefreshOutcome(null, true); }
                }

                @Transactional
                public void logout(RefreshRequest request, Long authenticatedUserId) {
                    String hash = refreshTokenService.hash(request.refreshToken());
                    refreshTokens.findByTokenHashForUpdate(hash)
                            .filter(token -> token.getUserId().equals(authenticatedUserId))
                            .ifPresent(token -> {
                                refreshTokenService.revokeFamily(token.getFamilyId());
                                audit.logout(token.getUserId());
                            });
                }

                @Transactional(readOnly = true)
                public UserResponse me(Long userId) {
                    return users.findById(userId).map(AuthService::toResponse).orElseThrow(AuthException::revoked);
                }

                private AppUser findByIdentifier(String identifier) {
                    return switch (loginIdentifier) {
                        case "username" -> users.findByUsernameIgnoreCase(identifier).orElse(null);
                        case "email-or-username" -> users.findByEmailIgnoreCase(identifier)
                                .or(() -> users.findByUsernameIgnoreCase(identifier)).orElse(null);
                        default -> users.findByEmailIgnoreCase(identifier).orElse(null);
                    };
                }

                private AuthResponse response(AppUser user, String refreshToken) {
                    return new AuthResponse(jwt.issueForAuthenticatedUser(user.getId().toString(), List.of(user.getRoles())),
                            refreshToken, "Bearer", accessTtl.toSeconds());
                }

                private static UserResponse toResponse(AppUser user) {
                    return new UserResponse(user.getId(), user.getUsername(), user.getEmail(), user.getRoles(), user.isEnabled());
                }

                private static String normalize(String value) { return value == null ? "" : value.strip().toLowerCase(java.util.Locale.ROOT); }
            }
            """.formatted(layout.service(), layout.model(), layout.service(), layout.dto(), layout.dto(), layout.dto(),
            layout.model(), layout.repository(), layout.service(), layout.dto(), layout.service(), layout.repository(),
            layout.dto(), layout.root() + ".config.security", config.loginIdentifier(), config.accessTokenTtl()); }

    private static String authController(Layout layout, ProjectConfig config) { return """
            package %s;

            import %s.AuthResponse;
            import %s.AuthService;
            import %s.LoginRequest;
            import %s.RefreshRequest;
            import %s.RegisterRequest;
            import %s.UserResponse;
            import jakarta.validation.Valid;
            import org.springframework.http.ResponseEntity;
            import org.springframework.security.access.prepost.PreAuthorize;
            import org.springframework.security.core.annotation.AuthenticationPrincipal;
            import org.springframework.security.oauth2.jwt.Jwt;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.PostMapping;
            import org.springframework.web.bind.annotation.RequestBody;
            import org.springframework.web.bind.annotation.RequestMapping;
            import org.springframework.web.bind.annotation.RestController;

            @RestController
            @RequestMapping("/api/auth")
            public class AuthController {
                private final AuthService service;

                public AuthController(AuthService service) { this.service = service; }

                @PostMapping("/register")
                @PreAuthorize("%s")
                public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
                    return ResponseEntity.ok(service.register(request));
                }

                @PostMapping("/login")
                @PreAuthorize("permitAll()")
                public AuthResponse login(@Valid @RequestBody LoginRequest request) {
                    return service.login(request);
                }

                @PostMapping("/refresh")
                @PreAuthorize("permitAll()")
                public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
                    return service.refresh(request);
                }

                @PostMapping("/logout")
                @PreAuthorize("isAuthenticated()")
                public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request,
                                                   @AuthenticationPrincipal Jwt jwt) {
                    service.logout(request, Long.valueOf(jwt.getSubject()));
                    return ResponseEntity.noContent().build();
                }

                @GetMapping("/me")
                @PreAuthorize("isAuthenticated()")
                public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
                    return service.me(Long.valueOf(jwt.getSubject()));
                }
            }
            """.formatted(layout.web(), layout.dto(), layout.service(), layout.dto(), layout.dto(), layout.dto(),
            layout.dto(), config.publicRegistration() ? "permitAll()" : "hasRole('ADMIN')"); }

    private static String adminController(Layout layout) { return """
            package %s;

            import java.util.Map;
            import org.springframework.security.access.prepost.PreAuthorize;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RequestMapping;
            import org.springframework.web.bind.annotation.RestController;

            @RestController
            @RequestMapping("/api/admin")
            public class AdminController {
                @GetMapping("/ping")
                @PreAuthorize("hasRole('ADMIN')")
                public Map<String, String> ping() { return Map.of("scope", "admin", "status", "ok"); }
            }
            """.formatted(layout.web()); }

    private static String authExceptionHandler(Layout layout) { return """
            package %s;

            import %s.AuthException;
            import org.springframework.core.Ordered;
            import org.springframework.core.annotation.Order;
            import org.springframework.dao.DataIntegrityViolationException;
            import org.springframework.http.HttpStatus;
            import org.springframework.http.ProblemDetail;
            import org.springframework.http.ResponseEntity;
            import org.springframework.web.bind.MethodArgumentNotValidException;
            import org.springframework.web.bind.annotation.ExceptionHandler;
            import org.springframework.web.bind.annotation.RestControllerAdvice;

            @Order(Ordered.HIGHEST_PRECEDENCE)
            @RestControllerAdvice
            public class AuthExceptionHandler {
                @ExceptionHandler(AuthException.class)
                public ResponseEntity<ProblemDetail> handle(AuthException ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(ex.status());
                    problem.setTitle(ex.code());
                    problem.setDetail(ex.getMessage());
                    return ResponseEntity.status(ex.status()).body(problem);
                }

                @ExceptionHandler({IllegalArgumentException.class, MethodArgumentNotValidException.class})
                public ResponseEntity<ProblemDetail> handleInvalidRequest(Exception ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
                    problem.setTitle("invalid_request");
                    problem.setDetail("The request contains invalid or missing fields.");
                    return ResponseEntity.badRequest().body(problem);
                }

                @ExceptionHandler(DataIntegrityViolationException.class)
                public ResponseEntity<ProblemDetail> handleConflict(DataIntegrityViolationException ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
                    problem.setTitle("duplicate_identifier");
                    problem.setDetail("An account with one of these identifiers already exists.");
                    return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
                }
            }
            """.formatted(layout.security(), layout.service()); }

    private static String passwordConfig(Layout layout, ProjectConfig config) {
        String argonImport = config.passwordEncoder().equals("argon2id")
                ? "import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;\n            " : "";
        String argonEntry = config.passwordEncoder().equals("argon2id")
                ? "encoders.put(\"argon2id\", new Argon2PasswordEncoder(16, 32, 1, 65536, 2));\n                    " : "";
        return """
            package %s;

            import java.util.HashMap;
            import java.util.Map;
            %simport org.springframework.beans.factory.annotation.Value;
            import org.springframework.context.annotation.Bean;
            import org.springframework.context.annotation.Configuration;
            import org.springframework.context.annotation.Primary;
            import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
            import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
            import org.springframework.security.crypto.password.PasswordEncoder;

            /** Prefixed hashes allow future encoder migration without invalidating existing passwords. */
            @Configuration
            public class AuthPasswordConfig {
                @Bean
                @Primary
                PasswordEncoder authPasswordEncoder(@Value("${security.passwords.bcrypt-strength:12}") int strength) {
                    if (strength < 10 || strength > 14) throw new IllegalStateException("BCRYPT_STRENGTH inválido.");
                    Map<String, PasswordEncoder> encoders = new HashMap<>();
                    encoders.put("bcrypt", new BCryptPasswordEncoder(strength));
                    %sreturn new DelegatingPasswordEncoder("%s", encoders);
                }
            }
            """.formatted(layout.security(), argonImport, argonEntry, config.passwordEncoder());
    }

    private static String adminBootstrapRunner(Layout layout) { return """
            package %s;

            import %s.AppUser;
            import %s.UserRepository;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.boot.ApplicationArguments;
            import org.springframework.boot.ApplicationRunner;
            import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
            import org.springframework.security.crypto.password.PasswordEncoder;
            import org.springframework.stereotype.Component;
            import org.springframework.transaction.annotation.Transactional;

            /** One-time bootstrap controlled exclusively by explicit environment configuration. */
            @Component
            @ConditionalOnProperty(prefix = "jinit.security.bootstrap-admin", name = "enabled", havingValue = "true")
            public class AdminBootstrapRunner implements ApplicationRunner {
                private final UserRepository users;
                private final PasswordEncoder encoder;
                private final String username;
                private final String email;
                private final String password;

                public AdminBootstrapRunner(UserRepository users, PasswordEncoder encoder,
                        @Value("${jinit.security.bootstrap-admin.username:}") String username,
                        @Value("${jinit.security.bootstrap-admin.email:}") String email,
                        @Value("${jinit.security.bootstrap-admin.password:}") String password) {
                    this.users = users;
                    this.encoder = encoder;
                    this.username = username == null ? "" : username.strip().toLowerCase(java.util.Locale.ROOT);
                    this.email = email == null ? "" : email.strip().toLowerCase(java.util.Locale.ROOT);
                    this.password = password == null ? "" : password;
                }

                @Override
                @Transactional
                public void run(ApplicationArguments args) {
                    if (users.existsByRoles("ROLE_ADMIN")) return;
                    if (username.isBlank() || email.isBlank() || password.length() < 16) {
                        throw new IllegalStateException("Admin bootstrap is enabled but username, email, or a 16+ character password is missing.");
                    }
                    if (users.existsByUsernameIgnoreCase(username) || users.existsByEmailIgnoreCase(email)) {
                        throw new IllegalStateException("Admin bootstrap identifiers already belong to another account.");
                    }
                    AppUser admin = new AppUser();
                    admin.setUsername(username);
                    admin.setEmail(email);
                    admin.setPasswordHash(encoder.encode(password));
                    admin.setRoles("ROLE_ADMIN");
                    admin.setEnabled(true);
                    users.save(admin);
                    org.slf4j.LoggerFactory.getLogger(AdminBootstrapRunner.class)
                            .info("event=ADMIN_BOOTSTRAP outcome=CREATED userId={}", admin.getId());
                }
            }
            """.formatted(layout.service(), layout.model(), layout.repository()); }

    private static String generatedAuthenticationDocs(ProjectConfig config) {
        String registration = config.publicRegistration() ? (config.projectLanguage().equals("en") ? "enabled" : "activa")
                : (config.projectLanguage().equals("en") ? "disabled; ROLE_ADMIN required" : "desactivada; exige ROLE_ADMIN");
        if (config.projectLanguage().equals("en")) return """
                # JInit-generated authentication

                This application includes local JWT authentication.

                ## Endpoints

                | Method | Endpoint | Access |
                |---|---|---|
                | POST | `/api/auth/register` | Public registration: %s |
                | POST | `/api/auth/login` | Public |
                | POST | `/api/auth/refresh` | Public, valid refresh token required |
                | POST | `/api/auth/logout` | Authenticated user |
                | GET | `/api/auth/me` | Authenticated user |
                | GET | `/api/admin/ping` | `ROLE_ADMIN` |

                ## Creating the first administrator

                Bootstrap is disabled by default. For the first startup, temporarily configure:

                ```bash
                BOOTSTRAP_ADMIN_ENABLED=true
                BOOTSTRAP_ADMIN_USERNAME=admin
                BOOTSTRAP_ADMIN_EMAIL=admin@example.com
                BOOTSTRAP_ADMIN_PASSWORD=<a unique password of at least 16 characters>
                ```

                After confirming `ADMIN_BOOTSTRAP outcome=CREATED`, disable bootstrap and remove the password
                from the environment. Never store these values in Git or logs. An existing administrator is
                not recreated. A normal account is never promoted automatically.

                ## Tokens

                Access tokens are HS512 JWTs with a `roles` claim. Refresh tokens are opaque random values
                stored only as SHA-256 hashes. Refresh rotates the previous token; reuse revokes the family.
                Concurrent rotation is serialized while the token record is locked.

                Disabling an account blocks new logins and revokes refresh tokens. Previously issued access
                tokens remain valid until expiry; this starter does not maintain an access-token denylist.

                Login identifier: `%s`; password encoder: `%s`.
                Public registration is a generation-time policy.

                ## Not included

                MFA, password recovery, email verification, OAuth2/OIDC, and full session management are not
                included. Before production, configure TLS, strong secrets, backups, database migrations, and
                integration tests against the database engine you intend to use.
                """.formatted(registration, config.loginIdentifier(), config.passwordEncoder());
        return """
                # Autenticação gerada pelo JInit

                Esta aplicação inclui autenticação local com JWT.

                ## Endpoints

                | Método | Endpoint | Acesso |
                |---|---|---|
                | POST | `/api/auth/register` | Registo público: %s |
                | POST | `/api/auth/login` | Público |
                | POST | `/api/auth/refresh` | Público, exige refresh token válido |
                | POST | `/api/auth/logout` | Utilizador autenticado |
                | GET | `/api/auth/me` | Utilizador autenticado |
                | GET | `/api/admin/ping` | `ROLE_ADMIN` |

                ## Criar o primeiro administrador

                O bootstrap está desactivado por padrão. No primeiro arranque, configura temporariamente:

                ```bash
                BOOTSTRAP_ADMIN_ENABLED=true
                BOOTSTRAP_ADMIN_USERNAME=admin
                BOOTSTRAP_ADMIN_EMAIL=admin@example.com
                BOOTSTRAP_ADMIN_PASSWORD=<uma palavra-passe única com pelo menos 16 caracteres>
                ```

                Depois de confirmar `ADMIN_BOOTSTRAP outcome=CREATED`, desactiva o bootstrap e remove a palavra-passe
                do ambiente. Nunca guardes estes valores no Git nem nos logs. Um administrador existente não é
                recriado e uma conta normal nunca é promovida automaticamente.

                ## Tokens

                Access tokens são JWT HS512 com a claim `roles`. Refresh tokens são valores opacos aleatórios
                armazenados apenas como hashes SHA-256. Cada refresh roda o token anterior; reutilização revoga
                a família. A rotação concorrente é serializada enquanto o registo do token está bloqueado.

                Desactivar uma conta impede novos logins e revoga refresh tokens. Access tokens anteriormente
                emitidos continuam válidos até expirarem; este starter não mantém uma denylist de access tokens.

                Identificador de login: `%s`; codificador: `%s`.
                O registo público é uma política definida durante a geração do projecto.

                ## Não incluído

                MFA, recuperação de password, verificação de email, OAuth2/OIDC e gestão completa de sessões
                não estão incluídos. Antes de produção, configura TLS, segredos fortes, backups, migrations de
                base de dados e testes de integração com o motor que pretendes utilizar.
                """.formatted(registration, config.loginIdentifier(), config.passwordEncoder());
    }

    private static String authorizationTest(Layout layout, boolean publicRegistration) { return """
            package %s;

            import %s.AuthResponse;
            import %s.AuthService;
            import %s.LoginRequest;
            import %s.RegisterRequest;
            import %s.AppUser;
            import %s.UserRepository;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
            import org.springframework.boot.test.context.SpringBootTest;
            import org.springframework.http.MediaType;
            import org.springframework.test.web.servlet.MockMvc;

            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
            import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

            @SpringBootTest
            @AutoConfigureMockMvc
            class AuthApiAuthorizationTest {
                @Autowired MockMvc mvc;
                @Autowired AuthService service;
                @Autowired UserRepository users;

                @Test
                void anonymousAndRegularUserCannotAccessAdminEndpoint() throws Exception {
                    mvc.perform(get("/api/admin/ping")).andExpect(status().isUnauthorized());

                    String identifier = "rbac-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "rbac-" + java.util.UUID.randomUUID();
                    service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));

                    mvc.perform(get("/api/admin/ping")
                                    .header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isForbidden());

                    mvc.perform(get("/api/auth/me")
                                    .header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isOk());
                }

                @Test
                void publicRegistrationRejectsRoleEscalationAttempt() throws Exception {
                    org.junit.jupiter.api.Assumptions.assumeTrue(%s);
                    String body = "{\\\"username\\\":\\\"esc-" + java.util.UUID.randomUUID()
                            + "\\\",\\\"email\\\":\\\"esc-" + java.util.UUID.randomUUID()
                            + "@example.test\\\",\\\"password\\\":\\\"StrongPass123!\\\",\\\"roles\\\":[\\\"ROLE_ADMIN\\\"]}";
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isBadRequest());
                }

                @Test
                void duplicateRegistrationIsRejectedWithConflict() throws Exception {
                    org.junit.jupiter.api.Assumptions.assumeTrue(%s);
                    String identifier = "dup-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "dup-" + java.util.UUID.randomUUID();
                    String body = "{\\\"username\\\":\\\"" + username + "\\\",\\\"email\\\":\\\"" + identifier
                            + "\\\",\\\"password\\\":\\\"StrongPass123!\\\"}";
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isOk());
                    mvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andExpect(status().isConflict());
                }

                @Test
                void administratorRoleCanAccessAdminEndpoint() throws Exception {
                    String identifier = "admin-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "admin-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AppUser user = users.findById(registered.id()).orElseThrow();
                    user.setRoles("ROLE_ADMIN");
                    users.saveAndFlush(user);
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + auth.accessToken()))
                            .andExpect(status().isOk());
                }
            }
            """.formatted(layout.web(), layout.dto(), layout.service(), layout.dto(), layout.dto(), layout.model(), layout.repository(), publicRegistration, publicRegistration); }

    private static String jwtNegativeCasesTest(String securityPackage) { return """
            package %s;

            import com.nimbusds.jose.JOSEObjectType;
            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.JWSHeader;
            import com.nimbusds.jose.crypto.MACSigner;
            import com.nimbusds.jwt.JWTClaimsSet;
            import com.nimbusds.jwt.SignedJWT;
            import java.nio.charset.StandardCharsets;
            import java.time.Instant;
            import java.util.Base64;
            import java.util.Date;
            import java.util.List;
            import java.util.UUID;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.test.context.SpringBootTest;
            import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
            import org.springframework.test.web.servlet.MockMvc;

            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
            import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

            @SpringBootTest
            @AutoConfigureMockMvc
            class JwtNegativeCasesTest {
                @Autowired MockMvc mvc;
                @Autowired JwtProperties properties;
                @Autowired JwtTokenService tokens;

                @Test
                void validApplicationTokenIsAccepted() throws Exception {
                    String token = tokens.issueForAuthenticatedUser("jwt-negative", List.of("ROLE_ADMIN"));
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                            .andExpect(status().isOk());
                }

                @Test
                void malformedAndAlgorithmNoneTokensAreRejected() throws Exception {
                    expectUnauthorized("not-a-jwt");
                    String header = base64Url("{\\\"alg\\\":\\\"none\\\",\\\"typ\\\":\\\"JWT\\\"}");
                    long expires = Instant.now().plusSeconds(300).getEpochSecond();
                    String payload = base64Url("{\\\"sub\\\":\\\"jwt-negative\\\",\\\"iss\\\":\\\"" + properties.issuer()
                            + "\\\",\\\"aud\\\":[\\\"" + properties.audience() + "\\\"],\\\"exp\\\":" + expires + "}");
                    expectUnauthorized(header + "." + payload + ".");
                }

                @Test
                void unknownKidAndWrongSignatureAreRejected() throws Exception {
                    Instant now = Instant.now();
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), "unknown-kid",
                            randomSecret(), now.minusSeconds(5), now.plusSeconds(300)));
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), properties.currentKid(),
                            randomSecret(), now.minusSeconds(5), now.plusSeconds(300)));
                }

                @Test
                void expiredWrongIssuerAndWrongAudienceAreRejected() throws Exception {
                    Instant now = Instant.now();
                    byte[] currentSecret = Base64.getDecoder().decode(properties.currentSecret());
                    expectUnauthorized(sign(properties.issuer(), properties.audience(), properties.currentKid(),
                            currentSecret, now.minusSeconds(600), now.minusSeconds(300)));
                    expectUnauthorized(sign("https://evil.invalid/issuer", properties.audience(),
                            properties.currentKid(), currentSecret, now.minusSeconds(5), now.plusSeconds(300)));
                    expectUnauthorized(sign(properties.issuer(), "other-api", properties.currentKid(),
                            currentSecret, now.minusSeconds(5), now.plusSeconds(300)));
                }

                private void expectUnauthorized(String token) throws Exception {
                    mvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                            .andExpect(status().isUnauthorized());
                }

                private static String sign(String issuer, String audience, String kid, byte[] secret,
                                           Instant issuedAt, Instant expiresAt) throws Exception {
                    JWTClaimsSet claims = new JWTClaimsSet.Builder()
                            .issuer(issuer).audience(audience).subject("jwt-negative")
                            .jwtID(UUID.randomUUID().toString())
                            .issueTime(Date.from(issuedAt)).notBeforeTime(Date.from(issuedAt))
                            .expirationTime(Date.from(expiresAt))
                            .claim("roles", List.of("ROLE_ADMIN")).build();
                    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS512)
                            .keyID(kid).type(JOSEObjectType.JWT).build(), claims);
                    jwt.sign(new MACSigner(secret));
                    return jwt.serialize();
                }

                private static byte[] randomSecret() {
                    byte[] secret = new byte[64];
                    new java.security.SecureRandom().nextBytes(secret);
                    return secret;
                }

                private static String base64Url(String value) {
                    return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
                }
            }
            """.formatted(securityPackage); }

    private static String authFlowTest(Layout layout, ProjectConfig config) { return """
            package %s;

            import %s.AuthException;
            import %s.AuthResponse;
            import %s.AuthService;
            import %s.LoginRequest;
            import %s.RefreshRequest;
            import %s.RegisterRequest;
            import %s.UserRepository;
            import %s.AppUser;
            import org.junit.jupiter.api.Test;
            import org.springframework.beans.factory.annotation.Autowired;
            import org.springframework.boot.test.context.SpringBootTest;

            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertNotEquals;
            import static org.junit.jupiter.api.Assertions.assertNotNull;
            import static org.junit.jupiter.api.Assertions.assertFalse;
            import static org.junit.jupiter.api.Assertions.assertThrows;
            import static org.junit.jupiter.api.Assertions.assertTrue;

            @SpringBootTest
            class AuthFlowTest {
                @Autowired AuthService service;
                @Autowired UserRepository users;

                @Test
                void passwordIsStoredHashedWithConfiguredEncoder() {
                    String identifier = "hash-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "hash-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    String hash = users.findById(registered.id()).orElseThrow().getPasswordHash();
                    assertTrue(hash.startsWith("{%s}"));
                    assertFalse(hash.contains("StrongPass123!"));
                }

                @Test
                void registrationLoginRefreshReuseDetectionAndLogout() {
                    String identifier = "user-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "user-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    assertEquals("ROLE_USER", registered.roles());
                    assertNotNull(registered.id());

                    AuthResponse first = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    assertNotNull(first.accessToken());
                    assertNotNull(first.refreshToken());

                    AuthResponse rotated = service.refresh(new RefreshRequest(first.refreshToken()));
                    assertNotEquals(first.refreshToken(), rotated.refreshToken());

                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(first.refreshToken())));
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(rotated.refreshToken())));

                    AuthResponse again = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    Long ownUserId = users.findByEmailIgnoreCase(identifier).orElseThrow().getId();
                    service.logout(new RefreshRequest(again.refreshToken()), ownUserId);
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(again.refreshToken())));
                }

                @Test
                void logoutCannotRevokeAnotherUsersRefreshToken() {
                    String firstEmail = "logout-a-" + java.util.UUID.randomUUID() + "@example.test";
                    String secondEmail = "logout-b-" + java.util.UUID.randomUUID() + "@example.test";
                    service.register(new RegisterRequest("logout-a-" + java.util.UUID.randomUUID(), firstEmail, "StrongPass123!"));
                    service.register(new RegisterRequest("logout-b-" + java.util.UUID.randomUUID(), secondEmail, "StrongPass123!"));
                    AuthResponse first = service.login(new LoginRequest(firstEmail, "StrongPass123!"));
                    AuthResponse second = service.login(new LoginRequest(secondEmail, "StrongPass123!"));
                    Long firstUserId = users.findByEmailIgnoreCase(firstEmail).orElseThrow().getId();
                    service.logout(new RefreshRequest(second.refreshToken()), firstUserId);
                    assertNotNull(service.refresh(new RefreshRequest(second.refreshToken())).refreshToken());
                    assertNotNull(first.accessToken());
                }

                @Test
                void concurrentRefreshRequestsCannotCreateTwoValidSuccessors() throws Exception {
                    String identifier = "race-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "race-" + java.util.UUID.randomUUID();
                    service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));

                    java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);
                    java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
                    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
                    java.util.concurrent.Callable<AuthResponse> refresh = () -> {
                        ready.countDown();
                        if (!start.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                        try { return service.refresh(new RefreshRequest(auth.refreshToken())); }
                        catch (AuthException rejected) { return null; }
                    };
                    try {
                        var first = executor.submit(refresh);
                        var second = executor.submit(refresh);
                        assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
                        start.countDown();
                        AuthResponse one = first.get(15, java.util.concurrent.TimeUnit.SECONDS);
                        AuthResponse two = second.get(15, java.util.concurrent.TimeUnit.SECONDS);
                        assertNotEquals(one == null, two == null, "exactly one concurrent refresh is initially accepted");
                        AuthResponse accepted = one == null ? two : one;
                        assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(accepted.refreshToken())));
                    } finally {
                        executor.shutdownNow();
                    }
                }

                @Test
                void disabledAccountCannotRefresh() {
                    String identifier = "disabled-" + java.util.UUID.randomUUID() + "@example.test";
                    String username = "disabled-" + java.util.UUID.randomUUID();
                    var registered = service.register(new RegisterRequest(username, identifier, "StrongPass123!"));
                    AuthResponse auth = service.login(new LoginRequest(identifier, "StrongPass123!"));
                    AppUser user = users.findById(registered.id()).orElseThrow();
                    user.setEnabled(false);
                    users.saveAndFlush(user);
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(auth.refreshToken())));
                    assertThrows(AuthException.class, () -> service.refresh(new RefreshRequest(auth.refreshToken())));
                }

                @Test
                void invalidCredentialsAreRejected() {
                    assertThrows(AuthException.class,
                            () -> service.login(new LoginRequest("nobody@example.test", "StrongPass123!")));
                }
            }
            """.formatted(layout.service(), layout.service(), layout.dto(), layout.service(), layout.dto(),
            layout.dto(), layout.dto(), layout.repository(), layout.model(), config.passwordEncoder()); }

}
