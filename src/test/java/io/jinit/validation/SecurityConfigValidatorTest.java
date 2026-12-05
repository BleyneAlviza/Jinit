package io.jinit.validation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class SecurityConfigValidatorTest {
    private ProjectConfig config(String profile, boolean rateLimit, boolean failOpen, String database, boolean docker) {
        return new ProjectConfig("api", "ao.demo.api", "21", "layered", database, profile,
                rateLimit, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), failOpen, 12, Path.of("."), docker);
    }

    @Test
    void standardConfigurationPassesWithRuntimeRedisWarning() {
        List<SecurityConfigValidator.Finding> findings = SecurityConfigValidator.validate(config("standard", true, false, "postgres", true));
        assertTrue(findings.stream().anyMatch(f -> f.status() == SecurityConfigValidator.Status.PASS));
        assertTrue(findings.stream().anyMatch(f -> f.code().equals("REDIS_RUNTIME")));
        assertFalse(SecurityConfigValidator.blocksGeneration(findings));
    }

    @Test
    void strictFailOpenBlocksGeneration() {
        List<SecurityConfigValidator.Finding> findings = SecurityConfigValidator.validate(config("strict", true, true, "none", false));
        assertTrue(findings.stream().anyMatch(f -> f.code().equals("STRICT_FAIL_OPEN")));
        assertTrue(SecurityConfigValidator.blocksGeneration(findings));
    }

    @Test
    void disabledRateLimitAndDevelopmentShortcutsAreWarnings() {
        List<SecurityConfigValidator.Finding> findings = SecurityConfigValidator.validate(config("development", false, false, "h2", true));
        assertTrue(findings.stream().anyMatch(f -> f.code().equals("RATE_LIMIT_DISABLED")));
        assertTrue(findings.stream().anyMatch(f -> f.code().equals("DEV_SHORTCUTS")));
        assertFalse(SecurityConfigValidator.blocksGeneration(findings));
    }

    @Test
    void invalidProfileBlocksGeneration() {
        assertTrue(SecurityConfigValidator.blocksGeneration(SecurityConfigValidator.validate(config("unknown", true, false, "none", false))));
    }
}
