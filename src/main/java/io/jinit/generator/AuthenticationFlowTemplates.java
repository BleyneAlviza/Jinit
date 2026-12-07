package io.jinit.generator;

import io.jinit.generator.AuthenticationGenerator.Layout;

import io.jinit.domain.ProjectConfig;

/** Templates de geração de serviços, controladores e configuração de autenticação. */
final class AuthenticationFlowTemplates {
    private AuthenticationFlowTemplates() {}

    static String auditLogger(Layout layout) { return """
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

    static String refreshTokenService(Layout layout, ProjectConfig config) { return """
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

    static String authService(Layout layout, ProjectConfig config) { return """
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

                static String normalize(String value) { return value == null ? "" : value.strip().toLowerCase(java.util.Locale.ROOT); }
            }
            """.formatted(layout.service(), layout.model(), layout.service(), layout.dto(), layout.dto(), layout.dto(),
            layout.model(), layout.repository(), layout.service(), layout.dto(), layout.service(), layout.repository(),
            layout.dto(), layout.root() + ".config.security", config.loginIdentifier(), config.accessTokenTtl()); }

    static String authController(Layout layout, ProjectConfig config) { return """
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

    static String adminController(Layout layout) { return """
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

    static String authExceptionHandler(Layout layout) { return """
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

    static String passwordConfig(Layout layout, ProjectConfig config) {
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

    static String adminBootstrapRunner(Layout layout) { return """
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
}
