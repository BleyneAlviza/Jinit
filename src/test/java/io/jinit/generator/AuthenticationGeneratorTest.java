package io.jinit.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AuthenticationGeneratorTest {
    @TempDir Path temp;

    private ProjectConfig config(String architecture, String encoder, boolean auth) {
        return new ProjectConfig("api", "ao.demo.api", "21", architecture, "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false,
                auth ? "jwt" : "none", encoder, "email", true,
                Duration.ofMinutes(15), Duration.ofDays(7), true);
    }

    @Test
    void disabledAuthenticationGeneratesNothing() throws Exception {
        AuthenticationGenerator.apply(config("layered", "bcrypt", false), temp);
        assertEquals(0, Files.walk(temp).filter(Files::isRegularFile).count());
    }

    @Test
    void layeredUsesModulePackages() throws Exception {
        AuthenticationGenerator.apply(config("layered", "bcrypt", true), temp);
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/modules/auth/service/AuthService.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/modules/auth/web/AuthController.java")));
        assertTrue(Files.exists(temp.resolve("src/test/java/ao/demo/api/modules/auth/service/AuthFlowTest.java")));
    }

    @Test
    void hexagonalUsesPortsAndAdapters() throws Exception {
        AuthenticationGenerator.apply(config("hexagonal", "bcrypt", true), temp);
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/domain/model/AppUser.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/application/port/out/UserRepository.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/infrastructure/adapter/out/persistence/JpaUserRepositoryAdapter.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/infrastructure/adapter/in/web/AuthController.java")));
        String domain = Files.readString(temp.resolve("src/main/java/ao/demo/api/domain/model/AppUser.java"));
        assertFalse(domain.contains("jakarta.persistence"), domain);
        assertFalse(domain.contains("org.springframework"), domain);
        assertTrue(Files.exists(temp.resolve("src/test/java/ao/demo/api/config/security/JwtNegativeCasesTest.java")));
        assertFalse(Files.exists(temp.resolve("src/test/java/ao/demo/api/configuration/JwtNegativeCasesTest.java")));
    }

    @Test
    void cleanAndModularHaveDistinctBoundaries() throws Exception {
        AuthenticationGenerator.apply(config("clean", "bcrypt", true), temp);
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/presentation/AuthController.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/application/port/out/UserRepository.java")));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/infrastructure/persistence/JpaUserRepositoryAdapter.java")));
        Path modular = temp.resolve("modules");
        AuthenticationGenerator.apply(config("modular", "argon2id", true), modular);
        assertTrue(Files.exists(modular.resolve("src/main/java/ao/demo/api/modules/authentication/service/AuthService.java")));
        String config = Files.readString(modular.resolve("src/main/java/ao/demo/api/config/security/AuthPasswordConfig.java"));
        assertTrue(config.contains("argon2id"));
    }

    @Test
    void generatedSourcesContainRealSecurityLogic() throws Exception {
        AuthenticationGenerator.apply(config("layered", "bcrypt", true), temp);
        String auth = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/auth/service/AuthService.java"));
        assertTrue(auth.contains("ROLE_USER"));
        assertTrue(auth.contains("upgradeEncoding"));
        assertTrue(auth.contains("revokeFamily"));
        String refresh = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/auth/service/RefreshTokenService.java"));
        assertTrue(refresh.contains("new byte[32]"));
        assertFalse(refresh.contains("setRawToken"));
        String audit = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/auth/service/SecurityAuditLogger.java"));
        assertFalse(audit.contains("password"));
        String handler = Files.readString(temp.resolve("src/main/java/ao/demo/api/config/security/AuthExceptionHandler.java"));
        assertTrue(handler.contains("@Order(Ordered.HIGHEST_PRECEDENCE)"), handler);
        String authorization = Files.readString(temp.resolve("src/test/java/ao/demo/api/modules/auth/web/AuthApiAuthorizationTest.java"));
        assertTrue(authorization.contains("duplicateRegistrationIsRejectedWithConflict"), authorization);
        assertTrue(authorization.contains("loginEndpointEnforcesItsDedicatedPerIpRateLimit"), authorization);
        assertTrue(authorization.contains("status().isTooManyRequests()"), authorization);
        String jwtNegative = Files.readString(temp.resolve("src/test/java/ao/demo/api/config/security/JwtNegativeCasesTest.java"));
        assertTrue(jwtNegative.contains("unknownKidAndWrongSignatureAreRejected"), jwtNegative);
        assertTrue(jwtNegative.contains("expiredWrongIssuerAndWrongAudienceAreRejected"), jwtNegative);
        assertTrue(jwtNegative.contains("AlgorithmNone"), jwtNegative);
    }
}
