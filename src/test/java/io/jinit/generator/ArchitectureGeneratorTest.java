package io.jinit.generator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchitectureGeneratorTest {
    @TempDir Path temp;

    private ProjectConfig config(String architecture) {
        return new ProjectConfig("api", "ao.demo.api", "21", architecture, "none", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false);
    }

    @Test
    void layeredGeneratesServiceAndPort() throws Exception {
        ArchitectureGenerator.apply(config("layered"), temp);
        String service = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/system/SystemService.java"));
        assertTrue(service.contains("@Service"));
        assertTrue(Files.exists(temp.resolve("src/main/java/ao/demo/api/modules/system/port/SystemGateway.java")));
    }

    @Test
    void hexagonalGeneratesPortsAdaptersAndUseCase() throws Exception {
        ArchitectureGenerator.apply(config("hexagonal"), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        assertTrue(Files.exists(base.resolve("domain/model/HealthStatus.java")));
        assertTrue(Files.exists(base.resolve("application/port/in/HealthQuery.java")));
        assertTrue(Files.exists(base.resolve("application/port/out/HealthGateway.java")));
        assertTrue(Files.exists(base.resolve("infrastructure/adapter/in/web/HealthController.java")));
        assertTrue(Files.exists(base.resolve("infrastructure/adapter/out/health/InMemoryHealthGateway.java")));
        assertTrue(Files.exists(base.resolve("configuration/ArchitectureConfiguration.java")));
    }

    @Test
    void cleanKeepsBusinessRulesIndependent() throws Exception {
        ArchitectureGenerator.apply(config("clean"), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        assertTrue(Files.exists(base.resolve("domain/model/HealthStatus.java")));
        assertTrue(Files.exists(base.resolve("application/usecase/HealthUseCase.java")));
        assertTrue(Files.exists(base.resolve("infrastructure/persistence/InMemoryHealthRepository.java")));
        assertTrue(Files.exists(base.resolve("presentation/HealthController.java")));
    }

    @Test
    void modularArchitectureDoesNotForceOptionalBusinessModules() throws Exception {
        ArchitectureGenerator.apply(config("modular"), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        assertTrue(Files.exists(base.resolve("shared/SharedKernel.java")));
        String sharedKernel = Files.readString(base.resolve("shared/SharedKernel.java"));
        assertTrue(sharedKernel.contains("não é JPMS"), sharedKernel);
        try (var paths = Files.walk(temp)) {
            assertTrue(paths.noneMatch(path -> path.getFileName().toString().equals("module-info.java")),
                    "modular architecture must not pretend to be JPMS");
        }
        assertFalse(Files.exists(base.resolve("modules/users")));
        assertFalse(Files.exists(base.resolve("modules/authentication")));
        assertFalse(Files.exists(base.resolve("modules/notifications")));
        assertFalse(Files.exists(base.resolve("modules/payments")));
    }
}
