package io.jinit.generator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScaffoldComponentGeneratorTest {
    @TempDir Path temp;

    private ProjectConfig config(String language, Set<String> components) {
        return new ProjectConfig("api", "ao.demo.api", "21", "layered", "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false,
                "jwt", "bcrypt", "email", false, Duration.ofMinutes(15), Duration.ofDays(7), true,
                "4.2.0", language, Set.of(), components);
    }

    @Test
    void onlySelectedComponentsAreGeneratedAndMethodsFollowProjectLanguage() throws Exception {
        ScaffoldComponentGenerator.apply(config("pt", Set.of("controller", "service")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api/modules/scaffold");
        String controller = Files.readString(base.resolve("web/ScaffoldController.java"));
        assertTrue(controller.contains("obterEstado"));
        assertTrue(Files.exists(base.resolve("application/ScaffoldService.java")));
        assertFalse(Files.exists(base.resolve("persistence/ScaffoldRepository.java")));
    }

    @Test
    void englishProjectGetsEnglishBusinessMethodNames() throws Exception {
        ScaffoldComponentGenerator.apply(config("en", Set.of("service")), temp);
        String service = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/scaffold/application/ScaffoldService.java"));
        assertTrue(service.contains("getStatus"));
        assertFalse(service.contains("obterEstado"));
    }
}
