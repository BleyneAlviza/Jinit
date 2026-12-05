package io.jinit.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SecurityProfileTest {
    @Test
    void profilesHaveCoherentDefaults() {
        assertEquals(300, SecurityProfile.DEVELOPMENT.maxRequests());
        assertEquals(120, SecurityProfile.STANDARD.maxRequests());
        assertEquals(60, SecurityProfile.STRICT.maxRequests());
        assertTrue(SecurityProfile.STRICT.failClosedRequired());
    }

    @Test
    void developmentUsesLocalRateLimiterAndOthersUseRedis() {
        ProjectConfig development = new ProjectConfig("api", "ao.demo.api", "21", "layered", "none",
                "development", true, 300, Duration.ofMinutes(1), Duration.ofMinutes(5), false, 12, java.nio.file.Path.of("."), true);
        assertTrue(development.usesInMemoryRateLimit());
        assertFalse(development.usesRedis());

        ProjectConfig standard = new ProjectConfig("api", "ao.demo.api", "21", "layered", "none",
                "standard", true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, java.nio.file.Path.of("."), true);
        assertTrue(standard.usesRedis());
    }
}
