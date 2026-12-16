package io.jinit;

import io.jinit.domain.ProjectConfig;
import io.jinit.generator.ArchitectureGenerator;
import io.jinit.generator.AuthenticationGenerator;
import io.jinit.generator.GeneratedSourceLocalizer;
import io.jinit.generator.ProjectModuleGenerator;
import io.jinit.generator.ScaffoldComponentGenerator;
import io.jinit.i18n.Messages;
import io.jinit.infrastructure.initializr.InitializrClient;
import io.jinit.infrastructure.initializr.InitializrMetadataService;
import io.jinit.validation.JavaPackageValidator;
import io.jinit.validation.ProjectValidator;
import io.jinit.validation.SecurityConfigValidator;
import io.jinit.toolchain.MavenWrapperNormalizer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Project creation orchestration: validate options, download the Initializr
 * archive, apply the secure baseline, verify the result, then publish the
 * staging directory atomically. Extracted from JInit without behaviour change.
 */
final class CreateCommand {
    private CreateCommand() { }

    static void run(Map<String, String> options, Messages msg) throws Exception {
        // Reject invalid non-interactive options locally before depending on network access.
        if (options.containsKey("--non-interactive")) JInit.validateNonInteractiveOptions(options);
        System.out.println("[Initializr] " + msg.get("progress.metadata"));
        InitializrClient client = new InitializrClient();
        InitializrMetadataService.Catalog catalog = new InitializrMetadataService(client).load();
        InitializrClient.Metadata metadata = catalog.metadata();
        if (metadata.fromCache()) System.out.println(msg.get("warning.cachedMetadata"));
        ProjectConfig config = options.containsKey("--non-interactive")
                ? JInit.configFromOptions(options, metadata.defaultJavaVersion(), catalog.recommendedBoot())
                : new ProjectConfigBuilder(msg).interactiveConfig(options, metadata, catalog.recommendedBoot());
        JInit.validate(config);
        List<SecurityConfigValidator.Finding> findings = SecurityConfigValidator.validate(config);
        for (SecurityConfigValidator.Finding finding : findings) {
            System.out.println("[" + finding.status() + "] " + msg.get(finding.messageKey(), finding.arguments().toArray()));
        }
        if (SecurityConfigValidator.blocksGeneration(findings)) {
            throw new IllegalArgumentException(msg.get("error.invalidConfiguration"));
        }
        JavaPackageValidator.Result packageResult = JavaPackageValidator.validate(config.packageName());
        if (packageResult.styleWarning()) System.out.println(msg.get("warning.package.single", msg.packageStyleWarning(packageResult.detail())));
        if (!config.rateLimit()) System.out.println(msg.get("warning.rateLimit.disabled"));
        InitializrMetadataService.requireCompatible(config.springBootVersion(), config.javaVersion());
        Set<String> dependencyCatalog = client.dependencies(metadata, config.springBootVersion());
        InitializrClient.validate(metadata, config.javaVersion(), config.springBootVersion(), JInit.dependenciesFor(config), dependencyCatalog);

        Path output = config.output().toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path target = output.resolve(config.name()).normalize();
        if (!target.startsWith(output) || target.equals(output)) {
            throw new IllegalArgumentException(msg.get("error.targetInvalid"));
        }
        boolean targetExisted = Files.exists(target);
        if (targetExisted) {
            if (Files.isSymbolicLink(target) || !Files.isDirectory(target)) {
                throw new IllegalStateException("O destino existe e não é uma pasta normal: " + target);
            }
            try (var entries = Files.list(target)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalStateException(msg.get("error.targetExists", target));
                }
            }
        }

        Path staging = Files.createTempDirectory(output, ".jinit-" + config.name() + "-");
        try {
            List<String> dependencies = JInit.dependenciesFor(config);
            System.out.println("\n[1/4] " + msg.get("step.1"));
            byte[] archive = client.download(JInit.initializrParameters(config, dependencies, metadata));
            System.out.println("[2/4] " + msg.get("step.2"));
            InitializrClient.extractSafely(archive, staging);
            ProjectValidator.validateInitializrArchive(staging);
            MavenWrapperNormalizer.normalize(staging);
            makeExecutable(staging.resolve("mvnw"));
            System.out.println("[3/4] " + msg.get("step.3"));
            applySecureBaseline(config, staging, dependencies);
            System.out.println("[4/4] " + msg.get("step.4"));
            JInit.doctor(staging);
            ProjectValidator.validateGenerated(config, staging);

            // The destination only becomes visible after generation and structural verification succeed.
            if (targetExisted) Files.delete(target); // only an empty directory was accepted above
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(staging, target);
            }
        } catch (Exception ex) {
            try { deleteTree(staging); } catch (IOException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }

        System.out.println("\n" + msg.get("created", target));
        System.out.println("\n" + msg.get("next.steps"));
        System.out.println("  cd " + config.name());
        boolean windowsHost = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        System.out.println(windowsHost ? "  .\\scripts\\bootstrap-env.ps1" : "  ./scripts/bootstrap-env.sh");
        if (config.docker() && (config.usesRedis() || List.of("postgres", "mysql").contains(config.database()))) System.out.println("  docker compose up -d");
        if (!config.docker() && config.usesRedis()) System.out.println(msg.get("next.redisExternal"));
        if (!config.docker() && List.of("postgres", "mysql").contains(config.database())) {
            String key = config.database().equals("mysql") ? "next.mysqlExternal" : "next.postgresExternal";
            System.out.println(msg.get(key));
        }
        if (windowsHost) {
            System.out.println("  jinit start .");
        } else {
            System.out.println("  set -a && . ./.env && set +a");
            System.out.println("  ./mvnw verify");
            System.out.println("  ./mvnw spring-boot:run");
        }
        System.out.println("\n" + msg.get("note.network"));
    }


    static void applySecureBaseline(ProjectConfig c, Path root, List<String> dependencies) throws IOException {
        String pkgPath = c.packageName().replace('.', '/');
        Path javaRoot = root.resolve("src/main/java").resolve(pkgPath);
        Path testRoot = root.resolve("src/test/java").resolve(pkgPath);
        Files.createDirectories(javaRoot.resolve("config/security"));
        Files.createDirectories(javaRoot.resolve("common/exception"));
        Files.createDirectories(javaRoot.resolve("modules/system/dto"));
        Files.createDirectories(testRoot.resolve("config/security"));
        Files.createDirectories(testRoot.resolve("architecture"));

        String securityConfiguration = SecurityTemplates.securityConfig(c.packageName(), SecurityTemplates.rateLimitClassName(c));
        if (c.selectedModules().contains("webhooks")) {
            String publicMatchers = ".requestMatchers(\"/actuator/health\", \"/api/public/**\", \"/api/auth/**\").permitAll()";
            String webhookMatchers = ".requestMatchers(\"/actuator/health\", \"/api/public/**\", \"/api/auth/**\", \"/api/webhooks/**\").permitAll()";
            if (!securityConfiguration.contains(publicMatchers)) {
                throw new IOException("Não foi possível permitir webhooks sem alterar a cadeia de segurança esperada.");
            }
            securityConfiguration = securityConfiguration.replace(publicMatchers, webhookMatchers);
        }
        write(javaRoot.resolve("config/security/SecurityConfig.java"), securityConfiguration);
        write(javaRoot.resolve("config/security/JwtProperties.java"), SecurityTemplates.jwtProperties(c.packageName()));
        write(javaRoot.resolve("config/security/JwtKeyRing.java"), SecurityTemplates.jwtKeyRing(c.packageName()));
        write(javaRoot.resolve("config/security/RotatingJwtDecoder.java"), SecurityTemplates.jwtDecoder(c.packageName()));
        write(javaRoot.resolve("config/security/JwtTokenService.java"), SecurityTemplates.jwtTokenService(c.packageName()));
        write(javaRoot.resolve("config/security/RateLimitProperties.java"), SecurityTemplates.rateLimitProperties(c.packageName()));
        if (c.usesRedis()) {
            write(javaRoot.resolve("config/security/RedisRateLimitFilter.java"), SecurityTemplates.rateLimitFilter(c.packageName()));
        } else if (c.usesInMemoryRateLimit()) {
            write(javaRoot.resolve("config/security/InMemoryRateLimitFilter.java"), SecurityTemplates.inMemoryRateLimitFilter(c.packageName()));
        } else {
            write(javaRoot.resolve("config/security/DisabledRateLimitFilter.java"), SecurityTemplates.disabledRateLimitFilter(c.packageName()));
        }
        write(javaRoot.resolve("common/exception/GlobalExceptionHandler.java"), SecurityTemplates.exceptionHandler(c));
        if (c.architecture().equals("layered")) {
            write(javaRoot.resolve("modules/system/PublicController.java"), SecurityTemplates.publicController(c.packageName()));
            write(javaRoot.resolve("modules/system/PrivateController.java"), SecurityTemplates.privateController(c.packageName()));
            write(javaRoot.resolve("modules/system/dto/ExampleRequest.java"), SecurityTemplates.exampleRequest(c.packageName()));
        }
        ArchitectureGenerator.apply(c, root);
        ScaffoldComponentGenerator.apply(c, root);
        ProjectModuleGenerator.apply(c, root);
        AuthenticationGenerator.apply(c, root);
        GeneratedSourceLocalizer.apply(c, root);
        write(testRoot.resolve("config/security/JwtKeyRotationTest.java"), SecurityTemplates.jwtRotationTest(c.packageName()));
        write(testRoot.resolve("architecture/SecurityBaselineStructureTest.java"), SecurityTemplates.securityStructureTest(c.packageName(), SecurityTemplates.rateLimitClassName(c), c.usesRedis(), "\"" + c.architecture() + "\""));

        Path mainResources = root.resolve("src/main/resources");
        if (c.docker()) {
            write(mainResources.resolve("application.yml"), ProjectTemplates.applicationYml(c, dependencies));
            Files.deleteIfExists(mainResources.resolve("application.properties"));
        } else {
            write(mainResources.resolve("application.properties"), ProjectTemplates.applicationProperties(c));
            Files.deleteIfExists(mainResources.resolve("application.yml"));
        }
        Files.deleteIfExists(mainResources.resolve("application.yaml"));
        Files.deleteIfExists(mainResources.resolve("application-dev.yml"));
        Files.deleteIfExists(mainResources.resolve("application-dev.properties"));
        write(root.resolve("HELP.md"), ProjectTemplates.generatedHelp(c));
        if (c.database().equals("h2")) {
            if (c.docker()) write(mainResources.resolve("application-dev.yml"), ProjectTemplates.applicationDevYml(c));
            else write(mainResources.resolve("application-dev.properties"), ProjectTemplates.applicationDevProperties(c));
        }
        write(root.resolve("src/test/resources/application.yml"), ProjectTemplates.applicationTestYml(c));
        if (c.passwordEncoder().equals("argon2id")) ProjectTemplates.addMavenDependency(root,
                "org.bouncycastle", "bcprov-jdk18on", "1.87");
        if (c.docker()) {
            write(root.resolve("src/main/resources/application-docker.yml"), ProjectTemplates.applicationDockerYml(c));
            write(root.resolve("Dockerfile"), ProjectTemplates.dockerfile(c));
            write(root.resolve(".dockerignore"), ProjectTemplates.dockerignore());
            write(root.resolve("docs/DOCKER-GUIDE.md"), ProjectTemplates.dockerGuide(c));
        }
        write(root.resolve(".env.example"), ProjectTemplates.envExample(c));
        write(root.resolve(".gitignore"), ProjectTemplates.gitignore());
        if (c.docker()) write(root.resolve("compose.yaml"), ProjectTemplates.compose(c));
        write(root.resolve("scripts/bootstrap-env.sh"), ProjectTemplates.bootstrapEnv(c));
        write(root.resolve("scripts/bootstrap-env.ps1"), ProjectTemplates.bootstrapEnvPs1(c));
        write(root.resolve("scripts/rotate-jwt-keys.sh"), ProjectTemplates.rotateKeysScript(c));
        write(root.resolve("scripts/rotate-jwt-keys.ps1"), ProjectTemplates.rotateKeysPs1(c));
        write(root.resolve("scripts/package-project.sh"), ProjectTemplates.packageProjectScript(c));
        write(root.resolve("scripts/package-project.ps1"), ProjectTemplates.packageProjectPs1(c));
        write(root.resolve("AGENTS.md"), ProjectTemplates.agentsInstructions(c));
        write(root.resolve("SECURITY.md"), ProjectTemplates.securityPolicy(c));
        write(root.resolve("docs/SECURITY-BASELINE.md"), ProjectTemplates.securityDocs(c));
        write(root.resolve("jinit-manifest.json"), ProjectTemplates.manifest(c, dependencies));
        write(root.resolve("README.md"), ProjectTemplates.generatedReadme(c));
        write(root.resolve("README-JINIT.md"), ProjectTemplates.generatedReadme(c));
        makeExecutable(root.resolve("mvnw"));
        makeExecutable(root.resolve("scripts/bootstrap-env.sh"));
        makeExecutable(root.resolve("scripts/rotate-jwt-keys.sh"));
        makeExecutable(root.resolve("scripts/package-project.sh"));
    }

    /** Retained for SelfTestRunner; the implementation lives in DoctorCommand. */

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading(), StandardCharsets.UTF_8);
    }
    private static void makeExecutable(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return;
        try {
            var permissions = Files.getPosixFilePermissions(file);
            permissions.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(file, permissions);
        } catch (UnsupportedOperationException ex) {
            if (!file.toFile().setExecutable(true, true) && !Files.isExecutable(file)) {
                throw new IOException("Não foi possível tornar executável: " + file, ex);
            }
        }
        if (!Files.isExecutable(file) && !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            throw new IOException("O ficheiro continua sem permissão de execução: " + file);
        }
    }
}
