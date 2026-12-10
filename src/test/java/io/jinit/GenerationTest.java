package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenerationTest {
    private ProjectConfig config(String database, String profile, boolean rateLimit, boolean docker, boolean inMemory) {
        return new ProjectConfig("lumi", "lumi", "21", "layered", database, profile, rateLimit,
                120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), docker);
    }

    @Test
    void singleSegmentPackageDerivesValidGroupId() {
        assertEquals("lumi", JInit.groupIdFromPackage("lumi"));
        assertEquals("ao.tech360", JInit.groupIdFromPackage("ao.tech360.lumi"));
        assertEquals("lumi", JInit.groupIdFromPackage("lumi.api"));
    }

    @Test
    void dockerWithPostgresAndStandardGeneratesBothServices() {
        ProjectConfig config = config("postgres", "standard", true, true, false);
        String compose = JInit.compose(config);
        assertTrue(compose.contains("  postgres:"));
        assertTrue(compose.contains("  redis:"));
        assertTrue(compose.contains("healthcheck:"));
        assertTrue(compose.contains("postgres_data:") && compose.contains("redis_data:"));
        assertTrue(compose.contains("restart: unless-stopped"));
        assertTrue(JInit.dependenciesFor(config).containsAll(List.of("postgresql", "data-jpa", "data-redis", "h2")));
    }

    @Test
    void h2WithDevelopmentDoesNotGenerateDatabaseOrRedisServices() {
        ProjectConfig config = config("h2", "development", true, true, true);
        String compose = JInit.compose(config);
        assertFalse(compose.contains("  postgres:"));
        assertFalse(compose.contains("  redis:"));
        assertTrue(JInit.applicationYml(config, JInit.dependenciesFor(config)).contains("jdbc:h2:mem:app_db"));
        assertFalse(JInit.envExample(config).contains("DATABASE_PASSWORD"));
        assertTrue(JInit.dependenciesFor(config).contains("h2"));
        assertFalse(JInit.dependenciesFor(config).contains("postgresql"));
    }

    @Test
    void dockerfileUsesTheSelectedJavaVersion() {
        String dockerfile = ProjectTemplates.dockerfile(config("postgres", "standard", true, true, false));
        assertTrue(dockerfile.contains("ARG JAVA_VERSION=21"), dockerfile);
        assertTrue(dockerfile.contains("maven:3.9-eclipse-temurin-${JAVA_VERSION}"), dockerfile);
        assertTrue(dockerfile.contains("eclipse-temurin:${JAVA_VERSION}-jre"), dockerfile);
        assertFalse(dockerfile.contains("temurin-21"), dockerfile);
    }

    @Test
    void dockerGuideSeparatesHostAndContainerProfiles() {
        String guide = ProjectTemplates.dockerGuide(config("postgres", "standard", true, true, false));
        assertTrue(guide.contains("docker compose up -d"), guide);
        assertTrue(guide.contains("./mvnw spring-boot:run"), guide);
        assertFalse(guide.contains("SPRING_PROFILES_ACTIVE=docker ./mvnw"), guide);
    }

    @Test
    void dockerGenerationRejectsJava27UntilOfficialMavenImageExists() {
        ProjectConfig java27 = new ProjectConfig("lumi", "lumi", "27", "layered", "postgres", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true,
                "none", "bcrypt", "email", false, Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "en");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> JInit.validate(java27));
        assertTrue(error.getMessage().contains("Java 27"), error.getMessage());
    }

    @Test
    void dockerDisabledDoesNotGenerateComposeFile() {
        assertTrue(JInit.compose(config("none", "standard", false, false, false)).isEmpty());
    }

    @Test
    void developmentUsesInMemoryFilterWithoutRedisDependency() {
        ProjectConfig config = config("h2", "development", true, true, true);
        String filter = JInit.inMemoryRateLimitFilter(config.packageName());
        assertTrue(filter.contains("ConcurrentHashMap"));
        assertTrue(filter.contains("not distributed"));
        assertFalse(JInit.dependenciesFor(config).contains("data-redis"));
        assertEquals("InMemoryRateLimitFilter", JInit.manifest(config, JInit.dependenciesFor(config)).contains("\"rateLimitStorage\": \"memory\"")
                ? "InMemoryRateLimitFilter" : "other");
    }

    @Test
    void containerProfileUsesServiceNamesNotLocalhost() {
        String dockerYml = JInit.applicationDockerYml(config("postgres", "standard", true, true, false));
        assertTrue(dockerYml.contains("jdbc:postgresql://postgres:5432/app_db"));
        assertTrue(dockerYml.contains("host: ${REDIS_HOST:redis}"));
        assertFalse(dockerYml.contains("jdbc:postgresql://localhost"));
        assertFalse(dockerYml.contains("host: localhost"));
    }

    @Test
    void malformedJsonBodiesAreClientErrorsNotServerErrors() {
        String handler = JInit.exceptionHandler(config("h2", "standard", true, false, false));
        assertTrue(handler.contains("HttpMessageNotReadableException"), handler);
        assertTrue(handler.contains("badRequest"), handler);
        assertTrue(handler.contains("malformado"), handler);
    }

    @Test
    void invalidJwtIsAnAuthenticationFailureNotAServerError() {
        String decoder = JInit.jwtDecoder("ao.demo.api");
        assertTrue(decoder.contains("new BadJwtException"), decoder);
        assertFalse(decoder.contains("new JwtException"), decoder);
        assertTrue(decoder.contains("catch (BadJwtException ex)"), decoder);
    }

    @Test
    void h2ConsoleIsDisabledInMainConfiguration() {
        String yaml = JInit.applicationYml(config("h2", "standard", true, true, false), List.of("h2"));
        assertTrue(yaml.contains("enabled: false"));
        assertTrue(yaml.contains("web-allow-others: false"));
    }
}
