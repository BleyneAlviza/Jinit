package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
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
        assertTrue(filter.contains("state.bannedUntil - now"), filter);
        assertTrue(filter.contains("LOGIN_MAX_REQUESTS = 10"), filter);
        assertTrue(filter.contains("LOGIN_WINDOW = Duration.ofMinutes(5)"), filter);
        assertTrue(filter.contains("LOGIN_BAN_DURATION = Duration.ofMinutes(15)"), filter);
        assertFalse(JInit.dependenciesFor(config).contains("data-redis"));
        assertEquals("InMemoryRateLimitFilter", JInit.manifest(config, JInit.dependenciesFor(config)).contains("\"rateLimitStorage\": \"memory\"")
                ? "InMemoryRateLimitFilter" : "other");
    }

    @Test
    void redisRateLimitUsesRouteSpecificLoginBudgetAndRemainingBanTtl() {
        String filter = RateLimitTemplates.rateLimitFilter("ao.example");
        assertTrue(filter.contains("LOGIN_MAX_REQUESTS = 10"), filter);
        assertTrue(filter.contains("LOGIN_WINDOW = Duration.ofMinutes(5)"), filter);
        assertTrue(filter.contains("LOGIN_BAN_DURATION = Duration.ofMinutes(15)"), filter);
        assertTrue(filter.contains("/api/auth/login"), filter);
        assertTrue(filter.contains("redis.getExpire(banKey, TimeUnit.SECONDS)"), filter);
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
    @Test
    void mysqlAddsDriverComposeServiceAndDockerDatasource() {
        ProjectConfig config = config("mysql", "standard", true, true, false);
        String compose = JInit.compose(config);
        assertTrue(compose.contains("  mysql:"));
        assertTrue(compose.contains("image: mysql:8.4"));
        assertTrue(compose.contains("MYSQL_ROOT_PASSWORD"));
        assertTrue(compose.contains("mysql_data:"));
        assertFalse(compose.contains("  postgres:"));
        assertTrue(JInit.dependenciesFor(config).containsAll(List.of("mysql", "data-jpa", "data-redis", "h2")));
        String dockerYml = JInit.applicationDockerYml(config);
        assertTrue(dockerYml.contains("jdbc:mysql://mysql:3306/app_db"));
        assertTrue(JInit.envExample(config).contains("MYSQL_ROOT_PASSWORD=GERADO_PELO_SCRIPT"));
    }

    @Test
    void dockerDisabledUsesPropertiesInsteadOfYaml() {
        ProjectConfig config = config("postgres", "standard", true, false, false);
        String properties = ProjectTemplates.applicationProperties(config);
        assertTrue(properties.contains("spring.datasource.url=${DATABASE_URL:jdbc:postgresql://localhost:5432/app_db}"));
        assertTrue(properties.contains("spring.data.redis.host=${REDIS_HOST:localhost}"));
        assertTrue(properties.contains("security.jwt.current-secret=${JWT_CURRENT_SECRET:}"));
        assertFalse(properties.contains("jdbc:mysql:"));
    }

    @Test
    void noAuthenticationIsNowAnExplicitOptOut() {
        assertEquals("jwt", JInit.configFromOptions(Map.of("--name", "api"), "21").authentication());
        assertEquals("none", JInit.configFromOptions(Map.of("--name", "api", "--authentication", "none"), "21").authentication());
    }

    @Test
    void generatedPowerShellScriptsProtectSecretsAndExcludeTheEnvFile() {
        ProjectConfig config = config("mysql", "standard", true, true, false);
        String bootstrap = ProjectTemplates.bootstrapEnvPs1(config);
        String rotation = ProjectTemplates.rotateKeysPs1(config);
        String packaging = ProjectTemplates.packageProjectPs1(config);
        assertTrue(bootstrap.contains("RandomNumberGenerator"), bootstrap);
        assertTrue(bootstrap.contains("icacls.exe"), bootstrap);
        assertTrue(bootstrap.contains("MYSQL_ROOT_PASSWORD"), bootstrap);
        assertTrue(rotation.contains("JWT_PREVIOUS_SECRET"), rotation);
        assertTrue(packaging.contains(".env"), packaging);
        assertTrue(packaging.contains("Compress-Archive"), packaging);
    }

    @Test
    void mysqlWithoutDockerUsesJdbcProperties() {
        ProjectConfig config = config("mysql", "standard", true, false, false);
        String properties = ProjectTemplates.applicationProperties(config);
        assertTrue(properties.contains("jdbc:mysql://localhost:3306/app_db"), properties);
        assertTrue(properties.contains("spring.datasource.username="), properties);
        assertTrue(properties.contains("spring.datasource.password="), properties);
        assertFalse(properties.contains("spring.datasource.url: "), properties);
    }

}
