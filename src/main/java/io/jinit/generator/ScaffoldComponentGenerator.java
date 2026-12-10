package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Generates only architecture building blocks explicitly chosen by the user. */
public final class ScaffoldComponentGenerator {
    private ScaffoldComponentGenerator() { }

    public static void apply(ProjectConfig config, Path root) throws IOException {
        String p = config.packageName() + ".modules.scaffold";
        Path base = root.resolve("src/main/java").resolve(p.replace('.', '/'));
        boolean pt = config.projectLanguage().equalsIgnoreCase("pt");
        if (config.selectedComponents().contains("controller")) write(base.resolve("web/ScaffoldController.java"), controller(p, pt));
        if (config.selectedComponents().contains("service")) write(base.resolve("application/ScaffoldService.java"), service(p, pt));
        if (config.selectedComponents().contains("repository")) write(base.resolve("persistence/ScaffoldRepository.java"), repository(p, pt));
        if (config.selectedComponents().contains("entity")) write(base.resolve("domain/ScaffoldEntity.java"), entity(p, pt));
        if (config.selectedComponents().contains("dto")) write(base.resolve("dto/ScaffoldRequest.java"), dto(p, pt));
        if (config.selectedComponents().contains("mapper")) write(base.resolve("mapper/ScaffoldMapper.java"), mapper(p, pt));
        if (config.selectedComponents().contains("exception")) write(base.resolve("exception/ScaffoldException.java"), exception(p));
        if (config.selectedComponents().contains("configuration")) write(base.resolve("configuration/ScaffoldConfiguration.java"), configuration(p));
    }

    private static String controller(String p, boolean pt) { return """
            package %s.web;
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
            package %s.application;
            import org.springframework.stereotype.Service;

            /** Serviço de exemplo; mantém a lógica de aplicação fora do controller. */
            @Service
            public class ScaffoldService {
                public String %s() { return "ready"; }
            }
            """.formatted(p, pt ? "obterEstado" : "getStatus"); }

    private static String repository(String p, boolean pt) { return """
            package %s.persistence;
            import java.util.Optional;

            /** Contrato de acesso a dados: liga-o à tecnologia de persistência escolhida. */
            public interface ScaffoldRepository {
                Optional<String> %s(Long id);
            }
            """.formatted(p, pt ? "procurarTextoPorId" : "findTextById"); }

    private static String entity(String p, boolean pt) { return """
            package %s.domain;
            /** Modelo simples de exemplo; adiciona mapeamento JPA quando necessário. */
            public record ScaffoldEntity(Long id, String %s) { }
            """.formatted(p, pt ? "nome" : "name"); }

    private static String dto(String p, boolean pt) { return """
            package %s.dto;
            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Size;
            /** DTO de entrada. Não uses este tipo como entidade de persistência. */
            public record ScaffoldRequest(@NotBlank @Size(max = 120) String %s) { }
            """.formatted(p, pt ? "nome" : "name"); }

    private static String mapper(String p, boolean pt) { return """
            package %s.mapper;
            import %s.domain.ScaffoldEntity;
            import %s.dto.ScaffoldRequest;
            /** Conversão explícita entre entrada HTTP e modelo interno. */
            public final class ScaffoldMapper {
                private ScaffoldMapper() { }
                public static ScaffoldEntity %s(ScaffoldRequest request) {
                    return new ScaffoldEntity(null, request.%s());
                }
            }
            """.formatted(p, p, p, pt ? "paraEntidade" : "toEntity", pt ? "nome" : "name"); }

    private static String exception(String p) { return """
            package %s.exception;
            /** Excepção de domínio de exemplo; não exponhas detalhes internos na resposta HTTP. */
            public final class ScaffoldException extends RuntimeException {
                public ScaffoldException(String message) { super(message); }
            }
            """.formatted(p); }

    private static String configuration(String p) { return """
            package %s.configuration;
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
