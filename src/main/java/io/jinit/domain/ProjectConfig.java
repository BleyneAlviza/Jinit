package io.jinit.domain;

import java.nio.file.Path;
import java.time.Duration;

/** Immutable project configuration. Secrets are never stored here. */
public record ProjectConfig(
        String name,
        String packageName,
        String javaVersion,
        String architecture,
        String database,
        String securityProfile,
        boolean rateLimit,
        int rateLimitMaxRequests,
        Duration rateLimitWindow,
        Duration rateLimitBanDuration,
        boolean rateLimitFailOpen,
        int bcryptStrength,
        Path output,
        boolean docker,
        String authentication,
        String passwordEncoder,
        String loginIdentifier,
        boolean publicRegistration,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        boolean rehashOnSuccess,
        String springBootVersion,
        String projectLanguage) {

    /** Compatibility constructor for existing 0.4.1 callers and tests. */
    public ProjectConfig(String name, String packageName, String javaVersion, String architecture,
                         String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                         Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                         int bcryptStrength, Path output, boolean docker, String authentication,
                         String passwordEncoder, String loginIdentifier, boolean publicRegistration,
                         Duration accessTokenTtl, Duration refreshTokenTtl, boolean rehashOnSuccess) {
        this(name, packageName, javaVersion, architecture, database, securityProfile, rateLimit,
                rateLimitMaxRequests, rateLimitWindow, rateLimitBanDuration, rateLimitFailOpen,
                bcryptStrength, output, docker, authentication, passwordEncoder, loginIdentifier,
                publicRegistration, accessTokenTtl, refreshTokenTtl, rehashOnSuccess, "4.2.0", "pt");
    }

    /** Compatibility constructor with explicit Spring Boot version. */
    public ProjectConfig(String name, String packageName, String javaVersion, String architecture,
                         String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                         Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                         int bcryptStrength, Path output, boolean docker, String authentication,
                         String passwordEncoder, String loginIdentifier, boolean publicRegistration,
                         Duration accessTokenTtl, Duration refreshTokenTtl, boolean rehashOnSuccess,
                         String springBootVersion) {
        this(name, packageName, javaVersion, architecture, database, securityProfile, rateLimit,
                rateLimitMaxRequests, rateLimitWindow, rateLimitBanDuration, rateLimitFailOpen,
                bcryptStrength, output, docker, authentication, passwordEncoder, loginIdentifier,
                publicRegistration, accessTokenTtl, refreshTokenTtl, rehashOnSuccess, springBootVersion, "pt");
    }

    /** Compatibility constructor with no local-authentication configuration. */
    public ProjectConfig(String name, String packageName, String javaVersion, String architecture,
                         String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                         Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                         int bcryptStrength, Path output) {
        this(name, packageName, javaVersion, architecture, database, securityProfile, rateLimit,
                rateLimitMaxRequests, rateLimitWindow, rateLimitBanDuration, rateLimitFailOpen,
                bcryptStrength, output, false, "none", "bcrypt", "email", false,
                Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "pt");
    }

    /** Compatibility constructor from 0.3.0 with Docker. */
    public ProjectConfig(String name, String packageName, String javaVersion, String architecture,
                         String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                         Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                         int bcryptStrength, Path output, boolean docker) {
        this(name, packageName, javaVersion, architecture, database, securityProfile, rateLimit,
                rateLimitMaxRequests, rateLimitWindow, rateLimitBanDuration, rateLimitFailOpen,
                bcryptStrength, output, docker, "none", "bcrypt", "email", false,
                Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "pt");
    }

    public SecurityProfile profile() { return SecurityProfile.fromId(securityProfile); }
    public boolean authenticationEnabled() { return !authentication.equals("none"); }
    public AuthenticationOption authenticationOption() { return AuthenticationOption.fromId(authentication); }
    public PasswordEncoderOption passwordEncoderOption() { return PasswordEncoderOption.fromId(passwordEncoder); }
    public LoginIdentifierOption loginIdentifierOption() { return LoginIdentifierOption.fromId(loginIdentifier); }

    /** Development uses an in-memory limiter; other profiles use Redis when enabled. */
    public boolean usesRedis() { return rateLimit && profile().rateLimitStorage().equals("redis"); }
    public boolean usesInMemoryRateLimit() { return rateLimit && profile().rateLimitStorage().equals("memory"); }
}
