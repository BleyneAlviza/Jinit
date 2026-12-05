package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Gera a estrutura de pastas e classes que materializam a arquitectura escolhida. */
public final class ArchitectureGenerator {
    private ArchitectureGenerator() {}

    public static void apply(ProjectConfig config, Path root) throws IOException {
        Path javaRoot = root.resolve("src/main/java").resolve(config.packageName().replace('.', '/'));
        switch (config.architecture()) {
            case "layered" -> layered(javaRoot, config);
            case "hexagonal" -> hexagonal(javaRoot, config);
            case "clean" -> clean(javaRoot, config);
            case "modular" -> modular(javaRoot, config);
            default -> throw new IllegalArgumentException("Arquitectura sem template implementado: " + config.architecture());
        }
    }

    private static void layered(Path javaRoot, ProjectConfig config) throws IOException {
        write(javaRoot.resolve("modules/system/SystemService.java"), """
                package %s.modules.system;

                import org.springframework.stereotype.Service;

                /** Camada de aplicação: os controllers delegam casos de uso para serviços. */
                @Service
                public class SystemService {
                    public String status() { return "ok"; }
                }
                """.formatted(config.packageName()));
        write(javaRoot.resolve("modules/system/port/SystemGateway.java"), """
                package %s.modules.system.port;

                /** Porta de saída: a implementação de infraestrutura depende desta interface. */
                public interface SystemGateway {
                    String readStatus();
                }
                """.formatted(config.packageName()));
    }

    private static void hexagonal(Path javaRoot, ProjectConfig config) throws IOException {
        String p = config.packageName();
        write(javaRoot.resolve("domain/model/HealthStatus.java"), """
                package %s.domain.model;

                public record HealthStatus(String status) { }
                """.formatted(p));
        write(javaRoot.resolve("application/port/in/HealthQuery.java"), """
                package %s.application.port.in;

                import %s.domain.model.HealthStatus;

                public interface HealthQuery {
                    HealthStatus execute();
                }
                """.formatted(p, p));
        write(javaRoot.resolve("application/port/out/HealthGateway.java"), """
                package %s.application.port.out;

                import %s.domain.model.HealthStatus;

                public interface HealthGateway {
                    HealthStatus read();
                }
                """.formatted(p, p));
        write(javaRoot.resolve("application/service/HealthService.java"), """
                package %s.application.service;

                import %s.application.port.in.HealthQuery;
                import %s.application.port.out.HealthGateway;
                import %s.domain.model.HealthStatus;
                import org.springframework.stereotype.Service;

                @Service
                public class HealthService implements HealthQuery {
                    private final HealthGateway gateway;

                    public HealthService(HealthGateway gateway) { this.gateway = gateway; }

                    @Override public HealthStatus execute() { return gateway.read(); }
                }
                """.formatted(p, p, p, p));
        write(javaRoot.resolve("infrastructure/adapter/in/web/HealthController.java"), """
                package %s.infrastructure.adapter.in.web;

                import %s.application.port.in.HealthQuery;
                import %s.domain.model.HealthStatus;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                @RestController
                @RequestMapping("/api/public")
                public class HealthController {
                    private final HealthQuery query;

                    public HealthController(HealthQuery query) { this.query = query; }

                    @GetMapping("/health")
                    public HealthStatus health() { return query.execute(); }
                }
                """.formatted(p, p, p));
        write(javaRoot.resolve("infrastructure/adapter/out/health/InMemoryHealthGateway.java"), """
                package %s.infrastructure.adapter.out.health;

                import %s.application.port.out.HealthGateway;
                import %s.domain.model.HealthStatus;
                import org.springframework.stereotype.Component;

                @Component
                public class InMemoryHealthGateway implements HealthGateway {
                    @Override public HealthStatus read() { return new HealthStatus("ok"); }
                }
                """.formatted(p, p, p));
        write(javaRoot.resolve("configuration/ArchitectureConfiguration.java"), """
                package %s.configuration;

                import org.springframework.context.annotation.Configuration;

                /** Marca a fronteira de composição; HealthService é injectado pela porta de entrada. */
                @Configuration
                public class ArchitectureConfiguration { }
                """.formatted(p));
    }

    private static void clean(Path javaRoot, ProjectConfig config) throws IOException {
        String p = config.packageName();
        write(javaRoot.resolve("domain/model/HealthStatus.java"), """
                package %s.domain.model;

                public record HealthStatus(String status) { }
                """.formatted(p));
        write(javaRoot.resolve("application/usecase/HealthUseCase.java"), """
                package %s.application.usecase;

                import %s.domain.model.HealthStatus;

                public interface HealthUseCase {
                    HealthStatus status();
                }
                """.formatted(p, p));
        write(javaRoot.resolve("application/service/HealthService.java"), """
                package %s.application.service;

                import %s.application.usecase.HealthUseCase;
                import %s.domain.model.HealthStatus;
                import org.springframework.stereotype.Service;

                @Service
                public class HealthService implements HealthUseCase {
                    @Override public HealthStatus status() { return new HealthStatus("ok"); }
                }
                """.formatted(p, p, p));
        write(javaRoot.resolve("infrastructure/persistence/InMemoryHealthRepository.java"), """
                package %s.infrastructure.persistence;

                import org.springframework.stereotype.Repository;

                /** Exemplo de adaptador de infraestrutura; a regra de negócio não depende dele. */
                @Repository
                public class InMemoryHealthRepository {
                    public String readStatus() { return "ok"; }
                }
                """.formatted(p));
        write(javaRoot.resolve("presentation/HealthController.java"), """
                package %s.presentation;

                import %s.application.usecase.HealthUseCase;
                import %s.domain.model.HealthStatus;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                @RestController
                @RequestMapping("/api/public")
                public class HealthController {
                    private final HealthUseCase useCase;

                    public HealthController(HealthUseCase useCase) { this.useCase = useCase; }

                    @GetMapping("/health")
                    public HealthStatus health() { return useCase.status(); }
                }
                """.formatted(p, p, p));
    }

    private static void modular(Path javaRoot, ProjectConfig config) throws IOException {
        String p = config.packageName();
        for (String module : new String[]{"users", "authentication", "notifications", "payments"}) {
            String className = Character.toUpperCase(module.charAt(0)) + module.substring(1) + "Module";
            write(javaRoot.resolve("modules/" + module + "/" + className + ".java"), """
                    package %s.modules.%s;

                    import org.springframework.context.annotation.Configuration;

                    /** Fronteira explícita do módulo %s. */
                    @Configuration
                    public class %s { }
                    """.formatted(p, module, module, className));
        }
        write(javaRoot.resolve("shared/SharedKernel.java"), """
                package %s.shared;

                /** Tipos e utilitários partilhados; os módulos não se acedem directamente. */
                public final class SharedKernel {
                    private SharedKernel() {}
                }
                """.formatted(p));
        write(javaRoot.resolve("modules/authentication/AuthenticationFacade.java"), """
                package %s.modules.authentication;

                import org.springframework.stereotype.Service;

                /** API pública do módulo de autenticação para os restantes módulos. */
                @Service
                public class AuthenticationFacade {
                    public boolean isAuthenticated(String subject) {
                        return subject != null && !subject.isBlank();
                    }
                }
                """.formatted(p));
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading());
    }
}
