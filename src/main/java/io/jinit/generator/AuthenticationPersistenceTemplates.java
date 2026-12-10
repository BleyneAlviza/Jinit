package io.jinit.generator;

import io.jinit.generator.AuthenticationGenerator.Layout;

/** Templates de persistência JPA e adaptadores para arquitecturas com portas de saída. */
final class AuthenticationPersistenceTemplates {
    private AuthenticationPersistenceTemplates() {}

    static String appUserEntity(Layout layout) { return """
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
            public class AppUserEntity {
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
                public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
                public Instant getUpdatedAt() { return updatedAt; }
                public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

                @PreUpdate
                void touch() { this.updatedAt = Instant.now(); }
            }
            """.formatted(layout.persistence()); }

    static String refreshTokenEntity(Layout layout) { return """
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

            @Entity
            @Table(name = "refresh_tokens", indexes = @Index(name = "idx_refresh_family", columnList = "family_id"))
            public class RefreshTokenEntity {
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
            """.formatted(layout.persistence()); }

    static String springDataUserRepository(Layout layout) { return """
            package %s;

            import %s.AppUserEntity;
            import java.util.Optional;
            import org.springframework.data.jpa.repository.JpaRepository;

            interface SpringDataUserRepository extends JpaRepository<AppUserEntity, Long> {
                Optional<AppUserEntity> findByUsernameIgnoreCase(String username);
                Optional<AppUserEntity> findByEmailIgnoreCase(String email);
                boolean existsByUsernameIgnoreCase(String username);
                boolean existsByEmailIgnoreCase(String email);
                boolean existsByRoles(String role);
            }
            """.formatted(layout.persistence(), layout.persistence()); }

    static String springDataRefreshTokenRepository(Layout layout) { return """
            package %s;

            import %s.RefreshTokenEntity;
            import java.util.List;
            import java.util.Optional;
            import org.springframework.data.jpa.repository.JpaRepository;
            import org.springframework.data.jpa.repository.Lock;
            import org.springframework.data.jpa.repository.Query;
            import org.springframework.data.repository.query.Param;
            import jakarta.persistence.LockModeType;

            interface SpringDataRefreshTokenRepository extends JpaRepository<RefreshTokenEntity, Long> {
                Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshTokenEntity token where token.tokenHash = :tokenHash")
                Optional<RefreshTokenEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshTokenEntity token where token.familyId = :familyId")
                List<RefreshTokenEntity> findByFamilyIdForUpdate(@Param("familyId") String familyId);

                @Lock(LockModeType.PESSIMISTIC_WRITE)
                @Query("select token from RefreshTokenEntity token where token.userId = :userId")
                List<RefreshTokenEntity> findByUserIdForUpdate(@Param("userId") Long userId);
            }
            """.formatted(layout.persistence(), layout.persistence()); }

    static String jpaUserRepositoryAdapter(Layout layout) { return """
            package %s;

            import %s.AppUser;
            import %s.UserRepository;
            import java.util.Optional;
            import org.springframework.stereotype.Component;

            /** Infrastructure adapter: maps the pure domain model to the JPA entity. */
            @Component
            public class JpaUserRepositoryAdapter implements UserRepository {
                private final SpringDataUserRepository repository;

                public JpaUserRepositoryAdapter(SpringDataUserRepository repository) {
                    this.repository = repository;
                }

                @Override public Optional<AppUser> findByUsernameIgnoreCase(String username) {
                    return repository.findByUsernameIgnoreCase(username).map(JpaUserRepositoryAdapter::toDomain);
                }

                @Override public Optional<AppUser> findByEmailIgnoreCase(String email) {
                    return repository.findByEmailIgnoreCase(email).map(JpaUserRepositoryAdapter::toDomain);
                }

                @Override public boolean existsByUsernameIgnoreCase(String username) {
                    return repository.existsByUsernameIgnoreCase(username);
                }

                @Override public boolean existsByEmailIgnoreCase(String email) {
                    return repository.existsByEmailIgnoreCase(email);
                }

                @Override public boolean existsByRoles(String role) { return repository.existsByRoles(role); }

                @Override public Optional<AppUser> findById(Long id) {
                    return repository.findById(id).map(JpaUserRepositoryAdapter::toDomain);
                }

                @Override public AppUser save(AppUser user) { return copy(repository.save(toEntity(user)), user); }

                @Override public AppUser saveAndFlush(AppUser user) {
                    return copy(repository.saveAndFlush(toEntity(user)), user);
                }

                private static AppUser copy(AppUserEntity source, AppUser target) {
                    target.setId(source.getId());
                    target.setUsername(source.getUsername());
                    target.setEmail(source.getEmail());
                    target.setPasswordHash(source.getPasswordHash());
                    target.setEnabled(source.isEnabled());
                    target.setRoles(source.getRoles());
                    target.setCreatedAt(source.getCreatedAt());
                    target.setUpdatedAt(source.getUpdatedAt());
                    return target;
                }

                private static AppUser toDomain(AppUserEntity source) {
                    AppUser target = new AppUser();
                    return copy(source, target);
                }

                private static AppUserEntity toEntity(AppUser source) {
                    AppUserEntity target = new AppUserEntity();
                    target.setId(source.getId());
                    target.setUsername(source.getUsername());
                    target.setEmail(source.getEmail());
                    target.setPasswordHash(source.getPasswordHash());
                    target.setEnabled(source.isEnabled());
                    target.setRoles(source.getRoles());
                    target.setCreatedAt(source.getCreatedAt());
                    target.setUpdatedAt(source.getUpdatedAt());
                    return target;
                }
            }
            """.formatted(layout.persistence(), layout.model(), layout.repository()); }

    static String jpaRefreshTokenRepositoryAdapter(Layout layout) { return """
            package %s;

            import %s.RefreshToken;
            import %s.RefreshTokenRepository;
            import java.util.List;
            import java.util.Optional;
            import org.springframework.stereotype.Component;

            /** Infrastructure adapter: pure refresh-token domain, JPA persistence and locking. */
            @Component
            public class JpaRefreshTokenRepositoryAdapter implements RefreshTokenRepository {
                private final SpringDataRefreshTokenRepository repository;

                public JpaRefreshTokenRepositoryAdapter(SpringDataRefreshTokenRepository repository) {
                    this.repository = repository;
                }

                @Override public Optional<RefreshToken> findByTokenHash(String tokenHash) {
                    return repository.findByTokenHash(tokenHash).map(JpaRefreshTokenRepositoryAdapter::toDomain);
                }

                @Override public Optional<RefreshToken> findByTokenHashForUpdate(String tokenHash) {
                    return repository.findByTokenHashForUpdate(tokenHash).map(JpaRefreshTokenRepositoryAdapter::toDomain);
                }

                @Override public List<RefreshToken> findByFamilyIdForUpdate(String familyId) {
                    return repository.findByFamilyIdForUpdate(familyId).stream()
                            .map(JpaRefreshTokenRepositoryAdapter::toDomain).toList();
                }

                @Override public List<RefreshToken> findByUserIdForUpdate(Long userId) {
                    return repository.findByUserIdForUpdate(userId).stream()
                            .map(JpaRefreshTokenRepositoryAdapter::toDomain).toList();
                }

                @Override public RefreshToken save(RefreshToken token) {
                    return copy(repository.save(toEntity(token)), token);
                }

                @Override public List<RefreshToken> saveAll(List<RefreshToken> tokens) {
                    for (RefreshToken token : tokens) copy(repository.save(toEntity(token)), token);
                    return tokens;
                }

                private static RefreshToken copy(RefreshTokenEntity source, RefreshToken target) {
                    target.setId(source.getId());
                    target.setTokenHash(source.getTokenHash());
                    target.setFamilyId(source.getFamilyId());
                    target.setUserId(source.getUserId());
                    target.setExpiresAt(source.getExpiresAt());
                    target.setRevokedAt(source.getRevokedAt());
                    target.setReplacedByHash(source.getReplacedByHash());
                    target.setCreatedAt(source.getCreatedAt());
                    target.setVersion(source.getVersion());
                    return target;
                }

                private static RefreshToken toDomain(RefreshTokenEntity source) {
                    return copy(source, new RefreshToken());
                }

                private static RefreshTokenEntity toEntity(RefreshToken source) {
                    RefreshTokenEntity target = new RefreshTokenEntity();
                    target.setId(source.getId());
                    target.setTokenHash(source.getTokenHash());
                    target.setFamilyId(source.getFamilyId());
                    target.setUserId(source.getUserId());
                    target.setExpiresAt(source.getExpiresAt());
                    target.setRevokedAt(source.getRevokedAt());
                    target.setReplacedByHash(source.getReplacedByHash());
                    target.setCreatedAt(source.getCreatedAt());
                    target.setVersion(source.getVersion());
                    return target;
                }
            }
            """.formatted(layout.persistence(), layout.model(), layout.repository()); }
}
