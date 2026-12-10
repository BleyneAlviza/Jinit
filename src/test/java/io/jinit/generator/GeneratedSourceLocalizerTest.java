package io.jinit.generator;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import io.jinit.domain.ProjectConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneratedSourceLocalizerTest {
    @TempDir Path temp;

    private ProjectConfig config(String language, String architecture) {
        return new ProjectConfig("api", "ao.demo.api", "21", architecture, "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp, false,
                "jwt", "bcrypt", "email", false, Duration.ofMinutes(15), Duration.ofDays(7), true,
                "4.2.0", language, Set.of(), Set.of());
    }

    @Test
    void portugueseLayeredMethodsAreTranslated() throws Exception {
        ArchitectureGenerator.apply(config("pt", "layered"), temp);
        GeneratedSourceLocalizer.apply(config("pt", "layered"), temp);
        String service = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/system/SystemService.java"));
        String gateway = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/system/port/SystemGateway.java"));
        assertTrue(service.contains("obterEstado()"));
        assertTrue(gateway.contains("lerEstado()"));
    }

    @Test
    void englishArchitectureCommentsAreTranslated() throws Exception {
        ArchitectureGenerator.apply(config("en", "layered"), temp);
        GeneratedSourceLocalizer.apply(config("en", "layered"), temp);
        String service = Files.readString(temp.resolve("src/main/java/ao/demo/api/modules/system/SystemService.java"));
        assertTrue(service.contains("Application layer: controllers delegate use cases to services."));
    }

    @Test
    void portugueseAuthenticationMethodsAreLocalizedAcrossApplicationAndGeneratedTests() throws Exception {
        ProjectConfig config = config("pt", "layered");
        AuthenticationGenerator.apply(config, temp);
        GeneratedSourceLocalizer.apply(config, temp);

        Path base = temp.resolve("src/main/java/ao/demo/api/modules/auth");
        String service = Files.readString(base.resolve("service/AuthService.java"));
        String controller = Files.readString(base.resolve("web/AuthController.java"));
        String refreshTokens = Files.readString(base.resolve("service/RefreshTokenService.java"));
        String handler = Files.readString(temp.resolve("src/main/java/ao/demo/api/config/security/AuthExceptionHandler.java"));
        String generatedTest = Files.readString(temp.resolve(
                "src/test/java/ao/demo/api/modules/auth/web/AuthApiAuthorizationTest.java"));

        assertTrue(service.contains("public UserResponse registar("));
        assertTrue(service.contains("public AuthResponse iniciarSessao("));
        assertTrue(service.contains("outcome.resposta()"));
        assertTrue(service.contains("outcome.rejeitado()"));
        assertTrue(service.contains("RefreshOutcome.recusado()"));
        assertTrue(service.contains("private record RefreshOutcome(AuthResponse resposta, boolean rejeitado)"));
        assertFalse(service.contains("outcome.criarResposta()"));
        assertFalse(service.contains("outcome.isRejected()"));
        assertTrue(service.contains("AuthException::tokenRevogado"));
        assertTrue(controller.contains("service.registar("));
        assertTrue(controller.contains("service.iniciarSessao("));
        assertTrue(refreshTokens.contains("calcularHash(raw)"));
        assertTrue(refreshTokens.contains("String calcularHash("));
        assertTrue(refreshTokens.contains("revogar("));
        assertTrue(handler.contains("ex.estado()"));
        assertTrue(generatedTest.contains("service.registar("));
        assertTrue(generatedTest.contains("service.iniciarSessao("));

        String allGeneratedSources;
        try (var files = Files.walk(temp.resolve("src/main/java"))) {
            allGeneratedSources = String.join("\\n", files
                    .filter(Files::isRegularFile)
                    .filter(file -> file.toString().endsWith(".java"))
                    .map(file -> {
                        try { return Files.readString(file); }
                        catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
                    }).toList());
        }
        assertTrue(allGeneratedSources.contains("Eventos de auditoria estruturados."));
        assertTrue(allGeneratedSources.contains("Nunca aceita roles:"));
        assertTrue(allGeneratedSources.contains("Erro genérico de autenticação:"));
        assertFalse(allGeneratedSources.contains("Structured audit events."));
        assertFalse(allGeneratedSources.contains("Never accepts roles:"));
        assertFalse(allGeneratedSources.contains("Generic authentication error:"));
    }

}
