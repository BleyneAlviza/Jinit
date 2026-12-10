package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Gera apenas as peças escolhidas, respeitando a arquitectura seleccionada. */
public final class ScaffoldComponentGenerator {
    private record Location(String folder, String file) { }

    private static final Map<String, Location> LAYERED = Map.of(
            "controller", new Location("presentation", "ScaffoldController.java"),
            "service", new Location("application", "ScaffoldService.java"),
            "repository", new Location("persistence", "ScaffoldRepository.java"),
            "entity", new Location("domain", "ScaffoldEntity.java"),
            "dto", new Location("dto", "ScaffoldRequest.java"),
            "mapper", new Location("mapper", "ScaffoldMapper.java"),
            "exception", new Location("exception", "ScaffoldException.java"),
            "configuration", new Location("configuration", "ScaffoldConfiguration.java"));

    private static final Map<String, Location> HEXAGONAL = Map.of(
            "controller", new Location("infrastructure/adapter/in/web", "ScaffoldController.java"),
            "service", new Location("application/service", "ScaffoldService.java"),
            "repository", new Location("application/port/out", "ScaffoldRepository.java"),
            "entity", new Location("domain/model", "ScaffoldEntity.java"),
            "dto", new Location("application/dto", "ScaffoldRequest.java"),
            "mapper", new Location("application/mapper", "ScaffoldMapper.java"),
            "exception", new Location("domain/exception", "ScaffoldException.java"),
            "configuration", new Location("configuration", "ScaffoldConfiguration.java"));

    private static final Map<String, Location> CLEAN = Map.of(
            "controller", new Location("presentation", "ScaffoldController.java"),
            "service", new Location("application/service", "ScaffoldService.java"),
            "repository", new Location("application/port/out", "ScaffoldRepository.java"),
            "entity", new Location("domain/model", "ScaffoldEntity.java"),
            "dto", new Location("presentation/dto", "ScaffoldRequest.java"),
            "mapper", new Location("application/mapper", "ScaffoldMapper.java"),
            "exception", new Location("domain/exception", "ScaffoldException.java"),
            "configuration", new Location("configuration", "ScaffoldConfiguration.java"));

    private static final Map<String, Location> MODULAR = Map.of(
            "controller", new Location("modules/scaffold/web", "ScaffoldController.java"),
            "service", new Location("modules/scaffold/application", "ScaffoldService.java"),
            "repository", new Location("modules/scaffold/persistence", "ScaffoldRepository.java"),
            "entity", new Location("modules/scaffold/domain", "ScaffoldEntity.java"),
            "dto", new Location("modules/scaffold/dto", "ScaffoldRequest.java"),
            "mapper", new Location("modules/scaffold/mapper", "ScaffoldMapper.java"),
            "exception", new Location("modules/scaffold/exception", "ScaffoldException.java"),
            "configuration", new Location("modules/scaffold/configuration", "ScaffoldConfiguration.java"));

    private ScaffoldComponentGenerator() { }

    public static String relativePath(ProjectConfig config, String component) {
        Location location = locations(config).get(component);
        if (location == null) throw new IllegalArgumentException("Unknown scaffold component: " + component);
        return location.folder() + "/" + location.file();
    }

    public static void apply(ProjectConfig config, Path root) throws IOException {
        String basePackage = config.packageName();
        boolean pt = config.projectLanguage().equalsIgnoreCase("pt");
        for (String component : config.selectedComponents()) {
            Location location = locations(config).get(component);
            if (location == null) throw new IllegalArgumentException("Unknown scaffold component: " + component);
            String packageSuffix = location.folder().replace('/', '.');
            String targetPackage = packageSuffix.isBlank() ? basePackage : basePackage + "." + packageSuffix;
            Path target = root.resolve("src/main/java")
                    .resolve(basePackage.replace('.', '/'))
                    .resolve(relativePath(config, component));
            String source = switch (component) {
                case "controller" -> controller(targetPackage, pt);
                case "service" -> service(targetPackage, pt);
                case "repository" -> repository(targetPackage, pt);
                case "entity" -> entity(targetPackage, pt);
                case "dto" -> dto(targetPackage, pt);
                case "mapper" -> mapper(targetPackage,
                        basePackage + "." + locations(config).get("entity").folder().replace('/', '.'),
                        basePackage + "." + locations(config).get("dto").folder().replace('/', '.'), pt);
                case "exception" -> exception(targetPackage);
                case "configuration" -> configuration(targetPackage);
                default -> throw new IllegalArgumentException("Unknown scaffold component: " + component);
            };
            write(target, source);
        }
    }

    private static Map<String, Location> locations(ProjectConfig config) {
        return switch (config.architecture()) {
            case "layered" -> LAYERED;
            case "hexagonal" -> HEXAGONAL;
            case "clean" -> CLEAN;
            case "modular" -> MODULAR;
            default -> throw new IllegalArgumentException("Unsupported architecture: " + config.architecture());
        };
    }

    private static String controller(String p, boolean pt) { return """
            package %s;
            import java.util.Map;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RequestMapping;
            import org.springframework.web.bind.annotation.RestController;

            /** Exemplo mínimo de endpoint; substitui-o pela regra de negócio real. */
            @RestController
            @RequestMapping("/api/scaffold")
            public class ScaffoldController {
                @GetMapping("/status")
                public Map<String, String> %s() { return Map.of("status", "ok"); }
            }
            """.formatted(p, pt ? "obterEstado" : "getStatus"); }

    private static String service(String p, boolean pt) { return """
            package %s;
            import org.springframework.stereotype.Service;

            /** Serviço de exemplo; mantém a lógica de aplicação fora do controller. */
            @Service
            public class ScaffoldService {
                public String %s() { return "ready"; }
            }
            """.formatted(p, pt ? "obterEstado" : "getStatus"); }

    private static String repository(String p, boolean pt) { return """
            package %s;
            import java.util.Optional;

            /** Contrato de acesso a dados: liga-o à tecnologia de persistência escolhida. */
            public interface ScaffoldRepository {
                Optional<String> %s(Long id);
            }
            """.formatted(p, pt ? "procurarTextoPorId" : "findTextById"); }

    private static String entity(String p, boolean pt) { return """
            package %s;
            /** Modelo simples de exemplo; adiciona mapeamento JPA quando necessário. */
            public record ScaffoldEntity(Long id, String %s) { }
            """.formatted(p, pt ? "nome" : "name"); }

    private static String dto(String p, boolean pt) { return """
            package %s;
            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;
            /** DTO de entrada. Não uses este tipo como entidade de persistência. */
            public record ScaffoldRequest(@NotBlank @Size(max = 120) String %s) { }
            """.formatted(p, pt ? "nome" : "name"); }

    private static String mapper(String targetPackage, String entityPackage, String dtoPackage, boolean pt) { return """
            package %s;
            import %s.ScaffoldEntity;
            import %s.ScaffoldRequest;
            /** Conversão explícita entre entrada HTTP e modelo interno. */
            public final class ScaffoldMapper {
                private ScaffoldMapper() { }
                public static ScaffoldEntity %s(ScaffoldRequest request) {
                    return new ScaffoldEntity(null, request.%s());
                }
            }
            """.formatted(targetPackage, entityPackage, dtoPackage, pt ? "paraEntidade" : "toEntity", pt ? "nome" : "name"); }

    private static String exception(String p) { return """
            package %s;
            /** Excepção de domínio de exemplo; não exponhas detalhes internos na resposta HTTP. */
            public final class ScaffoldException extends RuntimeException {
                public ScaffoldException(String message) { super(message); }
            }
            """.formatted(p); }

    private static String configuration(String p) { return """
            package %s;
            import org.springframework.context.annotation.Configuration;
            /** Ponto de composição para beans específicos desta aplicação. */
            @Configuration
            public class ScaffoldConfiguration { }
            """.formatted(p); }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading());
    }
}
