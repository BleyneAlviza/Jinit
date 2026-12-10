package io.jinit.generator;

import io.jinit.generator.AuthenticationGenerator.Layout;

import io.jinit.domain.ProjectConfig;

/** Templates de geração de modelos, repositórios e DTOs. */
final class AuthenticationModelTemplates {
    private AuthenticationModelTemplates() {}

    static String appUser(Layout layout) { return """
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

    static String refreshToken(Layout layout) { return """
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

    static String userRepository(Layout layout) { return """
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

    static String refreshTokenRepository(Layout layout) { return """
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

    static String registerRequest(Layout layout) { return """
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

    static String loginRequest(Layout layout) { return """
            package %s;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;

            public record LoginRequest(
                    @NotBlank @Size(max = 160) String identifier,
                    @NotBlank @Size(max = 128) String password) { }
            """.formatted(layout.dto()); }

    static String refreshRequest(Layout layout) { return """
            package %s;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;

            public record RefreshRequest(@NotBlank @Size(max = 256) String refreshToken) { }
            """.formatted(layout.dto()); }

    static String authResponse(Layout layout) { return """
            package %s;

            public record AuthResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) { }
            """.formatted(layout.dto()); }

    static String userResponse(Layout layout) { return """
            package %s;

            public record UserResponse(Long id, String username, String email, String roles, boolean enabled) { }
            """.formatted(layout.dto()); }

    static String authException(Layout layout) { return """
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

    static String domainAppUser(Layout layout) { return """
            package %s;

            import java.time.Instant;

            /** Pure domain model: no persistence or framework annotations. */
            public class AppUser {
                private Long id;
                private String username;
                private String email;
                private String passwordHash;
                private boolean enabled = true;
                private String roles = "ROLE_USER";
                private Instant createdAt = Instant.now();
                private Instant updatedAt = Instant.now();

                public AppUser() { }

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
                public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
                public Instant getUpdatedAt() { return updatedAt; }
                public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
            }
            """.formatted(layout.model()); }

    static String domainRefreshToken(Layout layout) { return """
            package %s;

            import java.time.Instant;

            /** Pure domain model: only hashes are stored. The raw token is returned once and never persisted. */
            public class RefreshToken {
                private Long id;
                private String tokenHash;
                private String familyId;
                private Long userId;
                private Instant expiresAt;
                private Instant revokedAt;
                private String replacedByHash;
                private Instant createdAt = Instant.now();
                private long version;

                public RefreshToken() { }

                public Long getId() { return id; }
                public void setId(Long id) { this.id = id; }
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
                public Instant getCreatedAt() { return createdAt; }
                public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
                public long getVersion() { return version; }
                public void setVersion(long version) { this.version = version; }
            }
            """.formatted(layout.model()); }

    static String userRepositoryPort(Layout layout) { return """
            package %s;

            import %s.AppUser;
            import java.util.Optional;

            /** Output port: the application owns the contract, infrastructure provides the adapter. */
            public interface UserRepository {
                Optional<AppUser> findByUsernameIgnoreCase(String username);
                Optional<AppUser> findByEmailIgnoreCase(String email);
                boolean existsByUsernameIgnoreCase(String username);
                boolean existsByEmailIgnoreCase(String email);
                boolean existsByRoles(String role);
                Optional<AppUser> findById(Long id);
                AppUser save(AppUser user);
                AppUser saveAndFlush(AppUser user);
            }
            """.formatted(layout.repository(), layout.model()); }

    static String refreshTokenRepositoryPort(Layout layout) { return """
            package %s;

            import %s.RefreshToken;
            import java.util.List;
            import java.util.Optional;

            /** Output port: locking is part of the persistence adapter, not the domain. */
            public interface RefreshTokenRepository {
                Optional<RefreshToken> findByTokenHash(String tokenHash);
                Optional<RefreshToken> findByTokenHashForUpdate(String tokenHash);
                List<RefreshToken> findByFamilyIdForUpdate(String familyId);
                List<RefreshToken> findByUserIdForUpdate(Long userId);
                RefreshToken save(RefreshToken token);
                List<RefreshToken> saveAll(List<RefreshToken> tokens);
            }
            """.formatted(layout.repository(), layout.model()); }
}
