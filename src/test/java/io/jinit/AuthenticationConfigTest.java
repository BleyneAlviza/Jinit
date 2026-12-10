package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class AuthenticationConfigTest {
    @Test
    void defaultsEnableAuthenticationSecurely() {
        ProjectConfig config = JInit.configFromOptions(java.util.Map.of(), "21");
        assertEquals("jwt", config.authentication());
        assertTrue(config.authenticationEnabled());
        assertFalse(config.publicRegistration());
        assertEquals("bcrypt", config.passwordEncoder());
        assertEquals("email", config.loginIdentifier());
        assertEquals(Duration.ofMinutes(15), config.accessTokenTtl());
        assertEquals(Duration.ofDays(7), config.refreshTokenTtl());
    }

    @Test
    void parsesAuthenticationFlags() {
        ProjectConfig config = JInit.configFromOptions(java.util.Map.of(
                "--authentication", "jwt",
                "--password-encoder", "argon2id",
                "--login-identifier", "email-or-username",
                "--public-registration", "true",
                "--access-token-ttl", "10m",
                "--refresh-token-ttl", "2d"), "21");
        assertTrue(config.authenticationEnabled());
        assertEquals("argon2id", config.passwordEncoder());
        assertEquals("email-or-username", config.loginIdentifier());
        assertTrue(config.publicRegistration());
        assertEquals(Duration.ofMinutes(10), config.accessTokenTtl());
        assertEquals(Duration.ofDays(2), config.refreshTokenTtl());
    }

    @Test
    void rejectsAuthenticationWithoutDatabase() {
        ProjectConfig config = JInit.configFromOptions(java.util.Map.of(
                "--authentication", "jwt", "--db", "none"), "21");
        assertThrows(IllegalArgumentException.class, () -> JInit.validate(config));
    }

    @Test
    void rejectsPublicRegistrationWithoutAuthentication() {
        ProjectConfig config = JInit.configFromOptions(java.util.Map.of(
                "--authentication", "none",
                "--public-registration", "true"), "21");
        assertThrows(IllegalArgumentException.class, () -> JInit.validate(config));
    }

    @Test
    void rejectsInvalidTokenLifetimes() {
        ProjectConfig shortAccess = JInit.configFromOptions(java.util.Map.of(
                "--authentication", "jwt", "--db", "h2", "--access-token-ttl", "30s"), "21");
        assertThrows(IllegalArgumentException.class, () -> JInit.validate(shortAccess));
        ProjectConfig shortRefresh = JInit.configFromOptions(java.util.Map.of(
                "--authentication", "jwt", "--db", "h2", "--refresh-token-ttl", "10m"), "21");
        assertThrows(IllegalArgumentException.class, () -> JInit.validate(shortRefresh));
    }
}
