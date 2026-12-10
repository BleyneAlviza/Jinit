package io.jinit;

import io.jinit.domain.ProjectConfig;
import io.jinit.i18n.Messages;
import io.jinit.infrastructure.initializr.InitializrClient;
import io.jinit.toolchain.JavaReleaseCatalog;
import io.jinit.toolchain.JavaToolchainManager;
import io.jinit.validation.InputNormalizer;
import io.jinit.validation.JavaPackageValidator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.jinit.JInit.*;

/** Autotestes offline da CLI e dos ficheiros gerados. */
final class SelfTestRunner {
    private SelfTestRunner() {}

    static void run(Messages msg) throws Exception {
        ProjectConfigBuilder configBuilder = new ProjectConfigBuilder(msg);
        int checks = 0;
        require(slug("Gas Express API").equals("gas-express-api"), "slug normalizer"); checks++;
        require(InputNormalizer.normalize(" lumi  ").equals("lumi"), "input whitespace normalization"); checks++;
        require(JavaPackageValidator.validate("lumi").valid(), "single-segment Java package accepted"); checks++;
        require(JavaPackageValidator.validate(" lumi  ").styleWarning(), "style warning for single segment"); checks++;
        require(!JavaPackageValidator.validate(".lumi").valid() && !JavaPackageValidator.validate("ao..lumi").valid()
                && !JavaPackageValidator.validate("ao.class").valid(), "malformed packages rejected"); checks++;
        require(enc("a b").equals("a+b"), "URL encoding"); checks++;
        require(JavaReleaseCatalog.recommend(Set.of("17", "21", "25", "27"), "21", Set.of("17", "21", "25")).equals("25"),
                "highest supported Java LTS recommendation"); checks++;
        expectFailure(() -> JavaToolchainManager.install("25-tem;touch /tmp/jinit-injected", msg),
                "SDKMAN candidate rejects shell injection"); checks++;
        require(!msg.get("summary.versions", "21", "4.2.0").contains("%s"),
                "version summary uses localized MessageFormat placeholders"); checks++;
        ProjectConfig selectedVersions = configFromOptions(Map.of("--java", "21", "--spring-boot", "4.1.3", "--project-language", "en"), "25", "4.2.0");
        require(selectedVersions.javaVersion().equals("21") && selectedVersions.springBootVersion().equals("4.1.3")
                && selectedVersions.projectLanguage().equals("en"), "custom Java, Spring Boot and documentation language selection"); checks++;
        ProjectConfig standard = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
        validate(standard); checks++;
        require(!dependenciesFor(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).contains("data-redis"),
                "Redis dependency omitted when rate limiting disabled"); checks++;
        String noRedisYaml = applicationYml(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of(".")), List.of());
        require(!noRedisYaml.contains("    redis:"), "Redis application config omitted when disabled"); checks++;
        require(compose(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).isEmpty(),
                "no compose file when Docker is disabled"); checks++;

        ProjectConfig mysqlNoDocker = new ProjectConfig("mysql-api", "ao.demo.api", "21", "layered", "mysql", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), false);
        List<String> mysqlDependencies = dependenciesFor(mysqlNoDocker);
        require(mysqlDependencies.contains("data-jpa") && mysqlDependencies.contains("mysql"),
                "MySQL adds JPA and the Spring Initializr MySQL connector dependency"); checks++;
        String mysqlProperties = ProjectTemplates.applicationProperties(mysqlNoDocker);
        require(mysqlProperties.contains("spring.datasource.url=${DATABASE_URL:jdbc:mysql://localhost:3306/app_db}")
                        && mysqlProperties.contains("spring.jpa.open-in-view=false"),
                "MySQL without Docker uses application.properties with secure datasource defaults"); checks++;

        ProjectConfig mysqlDocker = new ProjectConfig("mysql-api", "ao.demo.api", "21", "layered", "mysql", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true);
        String mysqlDockerProfile = applicationDockerYml(mysqlDocker);
        require(mysqlDockerProfile.indexOf("spring:") == mysqlDockerProfile.lastIndexOf("spring:")
                        && mysqlDockerProfile.contains("jdbc:mysql://mysql:3306/app_db")
                        && mysqlDockerProfile.contains("  data:\n    redis:"),
                "MySQL with Docker and Redis emits a single valid Spring YAML root"); checks++;
        require(configBuilder.profileDefaults("strict").maxRequests() == 60, "strict profile defaults"); checks++;
        require(configBuilder.parseDuration("30s", "test").equals(Duration.ofSeconds(30)), "duration parser"); checks++;
        require(configBuilder.parseBoolean("yes", "test") && !configBuilder.parseBoolean("false", "test"), "strict boolean parser"); checks++;
        expectFailure(() -> configBuilder.parseBoolean("maybe", "--rate-limit"), "invalid boolean rejected"); checks++;
        require(configBuilder.parseFailOpen("fail-closed") == false && configBuilder.parseFailOpen("fail-open"), "fail mode parser"); checks++;
        String legacyManifest = "{\n  \"generator\": \"jinit\",\n  \"database\": \"h2\"\n}";
        String migratedManifest = setJsonField(legacyManifest, "authentication", "\"jwt\"");
        migratedManifest = setJsonField(migratedManifest, "publicRegistration", "false");
        require(manifest(migratedManifest, "authentication").equals("jwt")
                && manifest(migratedManifest, "publicRegistration").equals("false"), "legacy manifest fields are added structurally"); checks++;
        String oldMatcher = "auth.requestMatchers(\"/actuator/health\", \"/api/public/**\").permitAll()";
        require(addPublicAuthMatcher(oldMatcher).contains("/api/auth/**"), "legacy SecurityConfig gains public auth matcher"); checks++;
        expectFailure(() -> configBuilder.parseFailOpen("sometimes"), "invalid fail mode rejected"); checks++;
        expectFailure(() -> configFromOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit-fail-mode", "sometimes"}), "21"), "invalid non-interactive fail mode rejected"); checks++;
        expectFailure(() -> validateNonInteractiveOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit", "maybe"})), "non-interactive preflight rejects invalid boolean before network"); checks++;
        InitializrClient.Metadata sampleMetadata = InitializrClient.parseMetadata("{\"_links\":{\"dependencies\":{\"href\":\"/dependencies{?bootVersion}\"}},\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"17\"},{\"id\":\"21\"},{\"id\":\"25\"}]},\"bootVersion\":{\"default\":\"4.2.0\",\"values\":[{\"id\":\"4.1.3\"},{\"id\":\"4.2.0\"}]},\"dependencies\":{\"values\":[{\"id\":\"web\"},{\"id\":\"validation\"},{\"id\":\"security\"},{\"id\":\"actuator\"},{\"id\":\"oauth2-resource-server\"},{\"id\":\"data-redis\"}]}}");
        require(sampleMetadata.javaVersions().contains("25") && sampleMetadata.dependencyIds().contains("data-redis") && sampleMetadata.defaultJavaVersion().equals("21"), "Initializr metadata parser/default"); checks++;
        InitializrClient.validate(sampleMetadata, standard.javaVersion(), dependenciesFor(standard), sampleMetadata.dependencyIds());
        // A compact mock verifies unsupported options fail before a project download.
        expectFailure(() -> InitializrClient.validate(sampleMetadata, standard.javaVersion(), List.of("data-jpa"), sampleMetadata.dependencyIds()), "unsupported Initializr dependency rejected"); checks++;
        expectFailure(() -> parseOptions(new String[]{"create", "--unknown", "x"}), "unknown CLI option rejected"); checks++;
        expectFailure(() -> validate(new ProjectConfig("demo-api", "ao.demo.class", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))), "Java keyword rejected in package"); checks++;
        expectFailure(() -> validate(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "strict",
                true, 60, Duration.ofMinutes(1), Duration.ofMinutes(30), true, 12, Path.of("."))), "strict profile rejects fail-open"); checks++;

        Path safeRoot = Files.createTempDirectory("jinit-self-test-safe-");
        InitializrClient.extractSafely(singleEntryZip("safe.txt", "works"), safeRoot);
        require(Files.readString(safeRoot.resolve("safe.txt")).equals("works"), "ZIP extraction"); checks++;
        deleteTree(safeRoot);

        Path attackRoot = Files.createTempDirectory("jinit-self-test-zip-slip-");
        boolean zipSlipBlocked = false;
        try { InitializrClient.extractSafely(singleEntryZip("../escape.txt", "blocked"), attackRoot); }
        catch (IOException expected) { zipSlipBlocked = true; }
        require(zipSlipBlocked, "ZIP path traversal protection"); checks++;
        deleteTree(attackRoot);

        boolean responseLimitWorks = false;
        try { InitializrClient.readLimited(new java.io.ByteArrayInputStream(new byte[10]), 9); }
        catch (IOException expected) { responseLimitWorks = true; }
        require(responseLimitWorks, "bounded HTTP response reader"); checks++;

        ProjectConfig standardExternalRedis = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), false,
                "jwt", "bcrypt", "email", true, Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "en");
        require(envExample(standardExternalRedis).contains("REDIS_PASSWORD=\n"), "external Redis password is not generated as a random local secret"); checks++;
        require(!bootstrapEnv(standardExternalRedis).contains("redis_password=\"$(openssl rand"), "external Redis password is not overwritten by bootstrap"); checks++;
        require(!generatedReadme(standardExternalRedis).contains("docker compose up -d")
                && generatedReadme(standardExternalRedis).contains("external Redis server"), "README explains external Redis when Docker is disabled"); checks++;
        require(generatedReadme(standardExternalRedis).startsWith("# demo-api — Spring Boot project"), "English project documentation option"); checks++;
        require(manifest(standardExternalRedis, dependenciesFor(standardExternalRedis)).contains("\"springBootVersion\": \"4.2.0\""), "manifest records Spring Boot version"); checks++;

        Path generatedRoot = Files.createTempDirectory("jinit-generated-self-test-");
        try {
            Files.writeString(generatedRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            Files.writeString(generatedRoot.resolve("mvnw"), "#!/usr/bin/env sh\necho wrapper\n", StandardCharsets.UTF_8);
            ProjectConfig disabled = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "custom",
                    false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
            applySecureBaseline(disabled, generatedRoot, dependenciesFor(disabled));
            doctor(generatedRoot);
            require(Files.isExecutable(generatedRoot.resolve("mvnw")), "Maven wrapper marked executable"); checks++;
            String generatedProperties = Files.readString(generatedRoot.resolve("src/main/resources/application.properties"));
            String generatedEnv = Files.readString(generatedRoot.resolve(".env.example"));
            require(Files.readString(generatedRoot.resolve("README.md")).contains("Spring Boot 4.2.0"), "generated README records Spring Boot version"); checks++;
            require(Files.readString(generatedRoot.resolve("README.md")).contains("projecto Spring Boot"), "Portuguese documentation generated by default"); checks++;
            require(!Files.exists(generatedRoot.resolve("src/main/resources/application.yaml"))
                    && Files.readString(generatedRoot.resolve("HELP.md")).contains("Ajuda rápida"),
                    "localized HELP.md generated and duplicate application.yaml removed"); checks++;
            require(!generatedProperties.contains("spring.data.redis.host=") && !generatedEnv.contains("REDIS_PASSWORD"), "disabled Redis omitted from generated files"); checks++;
            require(!Files.exists(generatedRoot.resolve("src/main/resources/application.yml")), "application.yml is omitted when Docker is disabled"); checks++;
            require(!Files.exists(generatedRoot.resolve("compose.yaml")), "no compose file when Docker is disabled"); checks++;
            boolean windowsHost = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
            if (windowsHost) {
                require(runPowerShellSyntax(generatedRoot.resolve("scripts/bootstrap-env.ps1")), "generated PowerShell bootstrap syntax"); checks++;
                require(runPowerShellSyntax(generatedRoot.resolve("scripts/rotate-jwt-keys.ps1")), "generated PowerShell key rotation syntax"); checks++;
                require(runPowerShellSyntax(generatedRoot.resolve("scripts/package-project.ps1")), "generated PowerShell packaging syntax"); checks++;
                String powershellArchiveScript = Files.readString(generatedRoot.resolve("scripts/package-project.ps1"));
                require(powershellArchiveScript.contains("$name.StartsWith(\".env.\")")
                                && powershellArchiveScript.contains("$name -ne \".env.example\""),
                        "PowerShell source archive excludes .env secrets while retaining the example"); checks++;
            } else {
                require(runBashSyntax(generatedRoot.resolve("scripts/bootstrap-env.sh")), "generated bootstrap shell syntax"); checks++;
                require(runBashSyntax(generatedRoot.resolve("scripts/rotate-jwt-keys.sh")), "generated key rotation shell syntax"); checks++;
            }
        } finally { deleteTree(generatedRoot); }

        Path authRoot = Files.createTempDirectory("jinit-generated-auth-self-test-");
        try {
            Files.writeString(authRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            ProjectConfig authConfig = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "h2", "standard",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), false,
                    "jwt", "bcrypt", "email", true, Duration.ofMinutes(11), Duration.ofDays(7), true);
            applySecureBaseline(authConfig, authRoot, dependenciesFor(authConfig));
            Path javaRoot = authRoot.resolve("src/main/java/ao/demo/api");
            String authService = Files.readString(javaRoot.resolve("modules/auth/service/AuthService.java"));
            String securityConfig = Files.readString(javaRoot.resolve("config/security/SecurityConfig.java"));
            String bootstrap = Files.readString(javaRoot.resolve("modules/auth/service/AdminBootstrapRunner.java"));
            String authRepository = Files.readString(javaRoot.resolve("modules/auth/repository/RefreshTokenRepository.java"));
            String exceptionHandler = Files.readString(javaRoot.resolve("config/security/AuthExceptionHandler.java"));
            String appProperties = Files.readString(authRoot.resolve("src/main/resources/application.properties"));
            String env = Files.readString(authRoot.resolve(".env.example"));
            require(authService.contains("findByTokenHashForUpdate") && (authService.contains("revokeAllForUser") || authService.contains("revogarTodosDoUtilizador")),
                    "refresh rotation is locked and disabled accounts revoke all refresh tokens"); checks++;
            require(authService.contains("token.getUserId().equals(authenticatedUserId)")
                    && authService.contains("findByTokenHashForUpdate(hash)"), "logout can only revoke the authenticated user's refresh token"); checks++;
            require(authRepository.contains("PESSIMISTIC_WRITE") && authRepository.contains("findByFamilyIdForUpdate")
                    && authRepository.contains("findByUserIdForUpdate"), "family and user token revocation uses database locks"); checks++;
            require(exceptionHandler.contains("import org.springframework.dao.DataIntegrityViolationException;")
                    && exceptionHandler.contains("@ExceptionHandler(DataIntegrityViolationException.class)"), "generated conflict handler compiles with required import"); checks++;
            require(exceptionHandler.contains("@Order(Ordered.HIGHEST_PRECEDENCE)"),
                    "authentication errors outrank the generic 500 handler"); checks++;
            String jwtDecoder = Files.readString(javaRoot.resolve("config/security/RotatingJwtDecoder.java"));
            require(jwtDecoder.contains("new BadJwtException") && !jwtDecoder.contains("new JwtException"),
                    "invalid JWTs map to 401 authentication failures"); checks++;
            require(Files.exists(authRoot.resolve("src/test/java/ao/demo/api/config/security/JwtNegativeCasesTest.java")),
                    "JWT negative-case tests are generated"); checks++;
            require(!authService.contains("@local.invalid"), "username-only registration does not fabricate an email address"); checks++;
            require(securityConfig.contains("setAuthoritiesClaimName(\"roles\")")
                    && securityConfig.contains("setAuthorityPrefix(\"\")")
                    && securityConfig.contains("jwtAuthenticationConverter"), "JWT roles mapped to ROLE authorities"); checks++;
            require(bootstrap.contains("ConditionalOnProperty"), "one-time admin bootstrap component generated"); checks++;
            require(appProperties.contains("jinit.security.tokens.access-expiration=${JWT_ACCESS_TTL:PT11M}")
                    && appProperties.contains("security.jwt.access-token-ttl=${JWT_ACCESS_TTL:PT11M}")
                    && env.contains("JWT_ACCESS_TTL=PT11M")
                    && env.contains("BOOTSTRAP_ADMIN_ENABLED=false")
                    && !Files.exists(authRoot.resolve("src/main/resources/application.yml")),
                    "JWT TTL and admin bootstrap properties are consistent when Docker is disabled"); checks++;
            String testYaml = applicationTestYml(authConfig);
            require(testYaml.contains("access-token-ttl: PT11M") && testYaml.contains("refresh-expiration: PT168H")
                    && testYaml.contains("identifier: email") && testYaml.contains("fail-on-unknown-properties: true"),
                    "generated test profile inherits the selected authentication and token configuration"); checks++;
            require(Files.readString(authRoot.resolve("docs/AUTHENTICATION.md")).contains("/api/auth/login"),
                    "generated authentication documentation matches generated endpoints"); checks++;
        } finally { deleteTree(authRoot); }

        Path redisRoot = Files.createTempDirectory("jinit-generated-redis-self-test-");
        try {
            Files.writeString(redisRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            ProjectConfig enabled = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true);
            applySecureBaseline(enabled, redisRoot, dependenciesFor(enabled));
            doctor(redisRoot);
            require(Files.readString(redisRoot.resolve("compose.yaml")).contains("  redis:"), "Redis service generated when rate limiting enabled"); checks++;
            require(Files.readString(redisRoot.resolve(".env.example")).contains("REDIS_PASSWORD"), "Redis secret placeholder generated when enabled"); checks++;
            require(Files.exists(redisRoot.resolve("Dockerfile")) && Files.exists(redisRoot.resolve(".dockerignore"))
                    && Files.exists(redisRoot.resolve("docs/DOCKER-GUIDE.md")), "Docker files generated when Docker is enabled"); checks++;
            ProjectConfig englishDocker = new ProjectConfig("demo-api", "ao.demo.api", "21", "modular", "h2", "development",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true,
                    "jwt", "bcrypt", "email", true, Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "en");
            Path englishRoot = Files.createTempDirectory("jinit-generated-en-self-test-");
            try {
                Files.writeString(englishRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
                applySecureBaseline(englishDocker, englishRoot, dependenciesFor(englishDocker));
                require(Files.readString(englishRoot.resolve("docs/DOCKER-GUIDE.md")).contains("Generated files:")
                        && Files.readString(englishRoot.resolve("HELP.md")).contains("Project quick help"),
                        "generated English Docker and quick help documentation"); checks++;
            } finally { deleteTree(englishRoot); }
        String generatedSecurityConfig = Files.readString(redisRoot.resolve("src/main/java/ao/demo/api/config/security/SecurityConfig.java"));
        require(generatedSecurityConfig.contains("corsConfigurationSource(allowedOrigins)"), "generated CORS wiring passes allowed origins"); checks++;
        } finally { deleteTree(redisRoot); }
        System.out.println("[self-test] " + msg.get("selftest.pass", checks));
    }

    private static boolean runPowerShellSyntax(Path script) throws IOException, InterruptedException {
        // Use -EncodedCommand so paths with spaces, accents or quotes are passed safely.
        String scriptPath = script.toAbsolutePath().normalize().toString().replace("'", "''");
        String parser = "$ErrorActionPreference = 'Stop'; "
                + "$tokens = $null; $errors = $null; "
                + "[System.Management.Automation.Language.Parser]::ParseFile('"
                + scriptPath + "', [ref]$tokens, [ref]$errors) > $null; "
                + "if ($errors.Count -gt 0) { "
                + "$errors | ForEach-Object { [Console]::Error.WriteLine($_.ToString()) }; exit 1 }";
        String encoded = java.util.Base64.getEncoder()
                .encodeToString(parser.getBytes(StandardCharsets.UTF_16LE));
        Process process = new ProcessBuilder("pwsh", "-NoLogo", "-NoProfile", "-NonInteractive",
                "-EncodedCommand", encoded).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (InputStream stream = process.getInputStream()) {
            stream.transferTo(output);
        }
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            System.err.println("[self-test] PowerShell parser failed for " + script.getFileName() + ":");
            System.err.println(output.toString(StandardCharsets.UTF_8));
        }
        return exitCode == 0;
    }

    private static boolean runBashSyntax(Path script) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("bash", "-n", script.toString()).redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) { output.transferTo(java.io.OutputStream.nullOutputStream()); }
        return process.waitFor() == 0;
    }

    private static void expectFailure(ThrowingRunnable action, String label) throws Exception {
        boolean failed = false;
        try { action.run(); } catch (Exception expected) { failed = true; }
        require(failed, label);
    }

    @FunctionalInterface
    private interface ThrowingRunnable { void run() throws Exception; }

    private static byte[] singleEntryZip(String name, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new IllegalStateException("Falhou: " + label);
    }
}
