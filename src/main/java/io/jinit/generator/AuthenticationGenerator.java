package io.jinit.generator;

import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Gera o fluxo de autenticação local, adaptado à arquitectura escolhida. */
public final class AuthenticationGenerator {
    private AuthenticationGenerator() {}

    public record Layout(String model, String repository, String service, String web, String dto,
                         String security, String root) {}

    public static Layout layout(ProjectConfig config) {
        String p = config.packageName();
        return switch (config.architecture()) {
            case "hexagonal" -> new Layout(p + ".domain.model", p + ".infrastructure.adapter.out.persistence",
                    p + ".application.service", p + ".infrastructure.adapter.in.web", p + ".application.port.in",
                    p + ".configuration", p);
            case "clean" -> new Layout(p + ".domain.model", p + ".infrastructure.persistence",
                    p + ".application.service", p + ".presentation", p + ".application.usecase",
                    p + ".configuration", p);
            case "modular" -> new Layout(p + ".modules.authentication.model", p + ".modules.authentication.repository",
                    p + ".modules.authentication.service", p + ".modules.authentication.web",
                    p + ".modules.authentication.dto", p + ".config.security", p);
            default -> new Layout(p + ".modules.auth.model", p + ".modules.auth.repository",
                    p + ".modules.auth.service", p + ".modules.auth.web", p + ".modules.auth.dto",
                    p + ".config.security", p);
        };
    }

    public static void apply(ProjectConfig config, Path projectRoot) throws IOException {
        if (!config.authenticationEnabled()) return;
        Layout layout = layout(config);
        Path main = projectRoot.resolve("src/main/java").resolve(layout.root().replace('.', '/'));
        Path test = projectRoot.resolve("src/test/java").resolve(layout.root().replace('.', '/'));
        write(main, layout, layout.model(), "AppUser.java", AuthenticationModelTemplates.appUser(layout));
        write(main, layout, layout.model(), "RefreshToken.java", AuthenticationModelTemplates.refreshToken(layout));
        write(main, layout, layout.repository(), "UserRepository.java", AuthenticationModelTemplates.userRepository(layout));
        write(main, layout, layout.repository(), "RefreshTokenRepository.java", AuthenticationModelTemplates.refreshTokenRepository(layout));
        write(main, layout, layout.dto(), "RegisterRequest.java", AuthenticationModelTemplates.registerRequest(layout));
        write(main, layout, layout.dto(), "LoginRequest.java", AuthenticationModelTemplates.loginRequest(layout));
        write(main, layout, layout.dto(), "RefreshRequest.java", AuthenticationModelTemplates.refreshRequest(layout));
        write(main, layout, layout.dto(), "AuthResponse.java", AuthenticationModelTemplates.authResponse(layout));
        write(main, layout, layout.dto(), "UserResponse.java", AuthenticationModelTemplates.userResponse(layout));
        write(main, layout, layout.service(), "AuthException.java", AuthenticationModelTemplates.authException(layout));
        write(main, layout, layout.service(), "SecurityAuditLogger.java", AuthenticationFlowTemplates.auditLogger(layout));
        write(main, layout, layout.service(), "RefreshTokenService.java", AuthenticationFlowTemplates.refreshTokenService(layout, config));
        write(main, layout, layout.service(), "AuthService.java", AuthenticationFlowTemplates.authService(layout, config));
        write(main, layout, layout.web(), "AuthController.java", AuthenticationFlowTemplates.authController(layout, config));
        write(main, layout, layout.web(), "AdminController.java", AuthenticationFlowTemplates.adminController(layout));
        write(main, layout, layout.security(), "AuthExceptionHandler.java", AuthenticationFlowTemplates.authExceptionHandler(layout));
        write(main, layout, layout.security(), "AuthPasswordConfig.java", AuthenticationFlowTemplates.passwordConfig(layout, config));
        write(main, layout, layout.service(), "AdminBootstrapRunner.java", AuthenticationFlowTemplates.adminBootstrapRunner(layout));
        Path docs = projectRoot.resolve("docs");
        Files.createDirectories(docs);
        Files.writeString(docs.resolve("AUTHENTICATION.md"), AuthenticationTestTemplates.generatedAuthenticationDocs(config));
        write(test, layout, layout.service(), "AuthFlowTest.java", AuthenticationTestTemplates.authFlowTest(layout, config));
        write(test, layout, layout.web(), "AuthApiAuthorizationTest.java", AuthenticationTestTemplates.authorizationTest(layout, config.publicRegistration()));
        write(test, layout, layout.root() + ".config.security", "JwtNegativeCasesTest.java",
                AuthenticationTestTemplates.jwtNegativeCasesTest(layout.root() + ".config.security"));
    }

    private static void write(Path base, Layout layout, String packageName, String fileName, String content)
            throws IOException {
        Path file = base.resolve(packageName.substring(layout.root().length() + 1).replace('.', '/')).resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading());
    }

}
