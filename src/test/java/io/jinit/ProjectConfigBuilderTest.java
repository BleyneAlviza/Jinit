package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Scanner;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import org.junit.jupiter.api.Test;

class ProjectConfigBuilderTest {
    @Test
    void invalidDurationRePromptsOnlyTheCurrentField() {
        Scanner scanner = new Scanner(new ByteArrayInputStream(
                "10\n5m\n".getBytes(StandardCharsets.UTF_8)));
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));

        Duration result = builder.askDuration(scanner, Map.of(),
                "--access-token-ttl", "Access token TTL", "15m");

        assertEquals(Duration.ofMinutes(5), result);
    }

    @Test
    void emptyDurationUsesTheCurrentFieldDefault() {
        Scanner scanner = new Scanner(new ByteArrayInputStream(
                "\n".getBytes(StandardCharsets.UTF_8)));
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));

        Duration result = builder.askDuration(scanner, Map.of(),
                "--access-token-ttl", "Access token TTL", "15m");

        assertEquals(Duration.ofMinutes(15), result);
    }
    @Test
    void dataJpaRequiresAConfiguredDatabaseInNonInteractiveMode() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        var config = builder.configFromOptions(Map.of(
                "--db", "none",
                "--authentication", "none",
                "--security-profile", "development",
                "--packages", "data-jpa"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(config));
    }
}
