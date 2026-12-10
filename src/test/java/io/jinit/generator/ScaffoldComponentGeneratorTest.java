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

    private ProjectConfig config(String language, String architecture, Set<String> components) {
        return new ProjectConfig("api", "ao.demo.api", "21", architecture, "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false,
                "jwt", "bcrypt", "email", false, Duration.ofMinutes(15), Duration.ofDays(7), true,
                "4.2.0", language, Set.of(), components);
    }

    @Test
    void onlySelectedLayeredComponentsAreGeneratedAndMethodsFollowProjectLanguage() throws Exception {
        ScaffoldComponentGenerator.apply(config("pt", "layered", Set.of("controller", "service")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        String controller = Files.readString(base.resolve("presentation/ScaffoldController.java"));
        assertTrue(controller.contains("obterEstado"));
        assertTrue(Files.exists(base.resolve("application/ScaffoldService.java")));
        assertFalse(Files.exists(base.resolve("persistence/ScaffoldRepository.java")));
    }

    @Test
    void englishProjectGetsEnglishBusinessMethodNames() throws Exception {
        ScaffoldComponentGenerator.apply(config("en", "layered", Set.of("service")), temp);
        String service = Files.readString(temp.resolve(
                "src/main/java/ao/demo/api/application/ScaffoldService.java"));
        assertTrue(service.contains("getStatus"));
        assertFalse(service.contains("obterEstado"));
    }

    @Test
    void hexagonalComponentsUsePortsAdaptersAndCorrectMapperImports() throws Exception {
        ScaffoldComponentGenerator.apply(config("pt", "hexagonal",
                Set.of("controller", "repository", "entity", "dto", "mapper")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        assertTrue(Files.exists(base.resolve("infrastructure/adapter/in/web/ScaffoldController.java")));
        assertTrue(Files.exists(base.resolve("application/port/out/ScaffoldRepository.java")));
        assertTrue(Files.exists(base.resolve("domain/model/ScaffoldEntity.java")));
        assertTrue(Files.exists(base.resolve("application/dto/ScaffoldRequest.java")));
        String mapper = Files.readString(base.resolve("application/mapper/ScaffoldMapper.java"));
        assertTrue(mapper.contains("import ao.demo.api.domain.model.ScaffoldEntity;"));
        assertTrue(mapper.contains("import ao.demo.api.application.dto.ScaffoldRequest;"));
        assertTrue(mapper.contains("paraEntidade"));
    }

    @Test
    void cleanComponentsUsePresentationApplicationAndDomainBoundaries() throws Exception {
        ScaffoldComponentGenerator.apply(config("en", "clean",
                Set.of("controller", "service", "repository", "entity", "dto", "mapper", "exception")), temp);
        Path base = temp.resolve("src/main/java/ao/demo/api");
        assertTrue(Files.exists(base.resolve("presentation/ScaffoldController.java")));
        assertTrue(Files.exists(base.resolve("application/service/ScaffoldService.java")));
        assertTrue(Files.exists(base.resolve("application/port/out/ScaffoldRepository.java")));
        assertTrue(Files.exists(base.resolve("domain/model/ScaffoldEntity.java")));
        assertTrue(Files.exists(base.resolve("presentation/dto/ScaffoldRequest.java")));
        assertTrue(Files.exists(base.resolve("application/mapper/ScaffoldMapper.java")));
        assertTrue(Files.exists(base.resolve("domain/exception/ScaffoldException.java")));
    }
}
