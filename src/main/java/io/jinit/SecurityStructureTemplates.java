package io.jinit;

/** Testes estruturais da baseline de segurança gerados no projecto. */
final class SecurityStructureTemplates {
    private SecurityStructureTemplates() {}

    static String securityStructureTest(String p, String filterClass, boolean redis, String architectureLiteral) { return """
            package %s.architecture;

            import static org.junit.jupiter.api.Assertions.assertFalse;
            import static org.junit.jupiter.api.Assertions.assertTrue;
            import java.io.IOException;
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.util.List;
            import org.junit.jupiter.api.Test;

            /**
             * Guardrail against accidental deletion or bypass of the generated baseline.
             * This is intentionally a source-structure test, not a substitute for security review.
             */
            class SecurityBaselineStructureTest {
                private static final Path MAIN = Path.of("src/main/java");
                private static final boolean REDIS = %s;
                private static final String ARCHITECTURE = %s;

                @Test
                void mandatorySecurityComponentsMustRemainPresent() throws IOException {
                    List<String> required = List.of(
                            "SecurityConfig.java", "JwtProperties.java", "JwtKeyRing.java",
                            "RotatingJwtDecoder.java", "JwtTokenService.java", "GlobalExceptionHandler.java",
                            "%s.java");
                    List<String> files;
                    try (var paths = Files.walk(MAIN)) {
                        files = paths.filter(Files::isRegularFile)
                                .map(path -> path.getFileName().toString()).toList();
                    }
                    required.forEach(name -> assertTrue(files.contains(name), "Missing baseline component: " + name));
                    assertTrue(files.contains(architectureFile(ARCHITECTURE)), "Missing architecture component: " + ARCHITECTURE);

                    String securityConfig = readSource("SecurityConfig.java");
                    assertTrue(securityConfig.contains("anyRequest().authenticated()"), "Default route policy must require authentication");
                    assertTrue(securityConfig.contains("oauth2ResourceServer"), "JWT resource server must remain enabled");
                    assertTrue(securityConfig.contains("contentSecurityPolicy"), "CSP header must remain configured");
                    assertTrue(securityConfig.contains("cors("), "CORS policy must remain configured");
                }

                @Test
                void rateLimitMustRemainWiredWhenEnabled() throws IOException {
                    String manifest = Files.readString(Path.of("jinit-manifest.json"));
                    if (manifest.contains("\\\"rateLimit\\\": true")) {
                        String source = readSource("%s.java");
                        if (REDIS) assertTrue(source.contains("redis.execute"), "Redis Lua rate limiter must remain active");
                        else assertTrue(source.contains("ConcurrentHashMap"), "In-memory rate limiter must remain active");
                        assertTrue(source.contains("request.getRemoteAddr()"), "IP must come from the socket peer by default");
                        assertTrue(source.contains("Retry-After"), "Rate-limit response must expose Retry-After");
                    }
                }

                @Test
                void controllersMustNotDependDirectlyOnRepositories() throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        for (Path path : paths.filter(Files::isRegularFile)
                                .filter(file -> file.getFileName().toString().endsWith("Controller.java")).toList()) {
                            String source = Files.readString(path);
                            assertFalse(source.contains(".repository."), path + " must not import repositories directly");
                            assertFalse(source.contains("extends JpaRepository"), path + " must not implement a repository");
                        }
                    }
                }

                @Test
                void cleanAndHexagonalKeepCoreIndependentFromInfrastructure() throws IOException {
                    if (!ARCHITECTURE.equals("hexagonal") && !ARCHITECTURE.equals("clean")) return;
                    Path domain = MAIN.resolve("%s").resolve("domain");
                    if (Files.exists(domain)) {
                        try (var paths = Files.walk(domain)) {
                            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                                String source = Files.readString(path);
                                assertFalse(source.contains("jakarta.persistence"), path + " domain must not depend on JPA");
                                assertFalse(source.contains("org.springframework"), path + " domain must not depend on Spring");
                            }
                        }
                    }
                    Path application = MAIN.resolve("%s").resolve("application");
                    if (Files.exists(application)) {
                        try (var paths = Files.walk(application)) {
                            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                                String source = Files.readString(path);
                                assertFalse(source.contains(".infrastructure."), path + " application must not depend on infrastructure");
                            }
                        }
                    }
                }

                @Test
                void localSecretsMustBeGitIgnored() throws IOException {
                    String ignore = Files.readString(Path.of(".gitignore"));
                    assertTrue(ignore.lines().anyMatch(line -> line.trim().equals(".env")), ".env must remain git-ignored");
                }

                static String architectureFile(String architecture) {
                    return switch (architecture) {
                        case "hexagonal" -> "HealthService.java";
                        case "clean" -> "HealthUseCase.java";
                        case "modular" -> "AuthenticationFacade.java";
                        default -> "SystemService.java";
                    };
                }

                static String readSource(String fileName) throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        Path match = paths.filter(Files::isRegularFile)
                                .filter(path -> path.getFileName().toString().equals(fileName))
                                .findFirst().orElseThrow(() -> new AssertionError("Missing " + fileName));
                        return Files.readString(match);
                    }
                }
            }
            """.formatted(p, redis, architectureLiteral, filterClass, filterClass, p.replace('.', '/'), p.replace('.', '/')); }
}
