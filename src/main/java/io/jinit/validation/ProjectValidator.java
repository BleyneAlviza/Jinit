package io.jinit.validation;

import io.jinit.domain.ProjectConfig;
import io.jinit.generator.ScaffoldComponentGenerator;
import io.jinit.domain.ProjectModuleCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Structural validation of Initializr output and of the final generated project. */
public final class ProjectValidator {
    private ProjectValidator() {}

    public static void validateInitializrArchive(Path root) throws IOException {
        requireFile(root, "pom.xml");
        requireFile(root, "mvnw");
        requireFile(root, "mvnw.cmd");
        requireDirectory(root, "src/main/java");
        requireDirectory(root, "src/main/resources");
        parsePom(root.resolve("pom.xml"));
    }

    public static void validateGenerated(ProjectConfig config, Path root) throws IOException {
        requireFile(root, "pom.xml");
        requireFile(root, "jinit-manifest.json");
        requireFile(root, "README.md");
        requireFile(root, "HELP.md");
        requireFile(root, "SECURITY.md");
        requireFile(root, "AGENTS.md");
        requireFile(root, ".gitignore");
        requireFile(root, ".env.example");
        requireFile(root, "scripts/bootstrap-env.sh");
        requireFile(root, "scripts/bootstrap-env.ps1");
        requireFile(root, "scripts/rotate-jwt-keys.sh");
        requireFile(root, "scripts/rotate-jwt-keys.ps1");
        requireFile(root, "scripts/package-project.ps1");
        requireFile(root, "mvnw.cmd");
        requireDirectory(root, "src/main/java");
        requireDirectory(root, "src/test/java");
        Path mainConfig = root.resolve("src/main/resources").resolve(config.docker() ? "application.yml" : "application.properties");
        requireFile(mainConfig, "");
        requireFile(root, "src/test/resources/application.yml");
        if (Files.exists(root.resolve(".env"))) throw new IOException("O projecto gerado contém um .env inseguro.");
        Path alternateConfig = root.resolve("src/main/resources").resolve(config.docker() ? "application.properties" : "application.yml");
        if (Files.exists(alternateConfig) || Files.exists(root.resolve("src/main/resources/application.yaml"))) {
            throw new IOException("Existe um formato de configuração duplicado ou incompatível com a opção Docker.");
        }
        Document pom = parsePom(root.resolve("pom.xml"));
        assertPom(pom, config);
        Path javaRoot = root.resolve("src/main/java").resolve(config.packageName().replace('.', '/'));
        requireDirectory(javaRoot, "");
        requireFile(javaRoot.resolve("config/security/SecurityConfig.java"), "");
        if (config.authenticationEnabled()) requireFile(javaRoot.resolve(layoutPath(config)), "");
        validateSelectedScaffolds(config, root, javaRoot);
        if (config.docker()) {
            requireFile(root, "compose.yaml");
            requireFile(root, "Dockerfile");
            requireFile(root, ".dockerignore");
        } else {
            if (Files.exists(root.resolve("compose.yaml"))) throw new IOException("compose.yaml gerado com Docker desactivado.");
            if (Files.exists(root.resolve("Dockerfile"))) throw new IOException("Dockerfile gerado com Docker desactivado.");
        }
        assertExecutable(root.resolve("mvnw"));
        assertExecutable(root.resolve("scripts/bootstrap-env.sh"));
        assertExecutable(root.resolve("scripts/rotate-jwt-keys.sh"));
        rejectSymlinks(root);
    }

    private static void validateSelectedScaffolds(ProjectConfig config, Path root, Path javaRoot) throws IOException {
        java.util.Map<String, String> modules = java.util.Map.ofEntries(
                java.util.Map.entry("payments", "modules/payments/api/PaymentController.java"),
                java.util.Map.entry("webhooks", "modules/webhooks/WebhookController.java"),
                java.util.Map.entry("idempotency", "modules/idempotency/IdempotencyService.java"),
                java.util.Map.entry("account-recovery", "modules/accountrecovery/AccountRecoveryService.java"),
                java.util.Map.entry("resource-ownership", "modules/authorization/ResourceOwnershipPolicy.java"),
                java.util.Map.entry("supply-chain-security", "../.github/workflows/security.yml"),
                java.util.Map.entry("notifications", "modules/notifications/NotificationService.java"),
                java.util.Map.entry("audit", "modules/audit/AuditTrail.java"),
                java.util.Map.entry("secure-uploads", "modules/uploads/UploadPolicy.java"),
                java.util.Map.entry("mfa-totp", "modules/mfa/TotpProvider.java"),
                java.util.Map.entry("webauthn", "modules/webauthn/WebAuthnChallengeStore.java"),
                java.util.Map.entry("ssrf-protection", "modules/outbound/OutboundHostPolicy.java"),
                java.util.Map.entry("password-breach-check", "modules/password/PasswordBreachChecker.java"),
                java.util.Map.entry("field-encryption", "modules/encryption/FieldEncryptionProvider.java"),
                java.util.Map.entry("observability", "../../docs/modules/OBSERVABILITY.md"));
        for (String selected : config.selectedModules()) {
            String relative = modules.get(selected);
            if (relative == null) throw new IOException("Módulo seleccionado desconhecido: " + selected);
            Path expected = switch (selected) {
                case "observability" -> root.resolve("docs/modules/OBSERVABILITY.md");
                case "supply-chain-security" -> root.resolve(".github/workflows/security.yml");
                default -> javaRoot.resolve(relative);
            };
            requireFile(expected, "");
        }
        Path generatedSecurityConfig = javaRoot.resolve("config/security/SecurityConfig.java");
        String securityConfiguration = Files.readString(generatedSecurityConfig);
        if (config.selectedModules().contains("webhooks")) {
            requireFile(javaRoot.resolve("modules/webhooks/WebhookEvent.java"), "");
            requireFile(javaRoot.resolve("modules/webhooks/WebhookEventRepository.java"), "");
            requireFile(javaRoot.resolve("modules/webhooks/WebhookEventStore.java"), "");
            if (!securityConfiguration.contains("/api/webhooks/**")) {
                throw new IOException("O módulo Webhooks foi seleccionado, mas a rota de callback não está permitida para validação HMAC.");
            }
            String verifier = Files.readString(javaRoot.resolve("modules/webhooks/WebhookSignatureVerifier.java"));
            if (!verifier.contains("MessageDigest.isEqual") || !verifier.contains("HmacSHA256")) {
                throw new IOException("O verificador Webhook não contém comparação HMAC constante.");
            }
        } else if (securityConfiguration.contains("/api/webhooks/**")) {
            throw new IOException("A rota pública de Webhooks foi gerada sem o módulo correspondente.");
        }
        if (config.selectedModules().contains("payments")) {
            requireFile(javaRoot.resolve("modules/payments/application/PaymentService.java"), "");
            requireFile(javaRoot.resolve("modules/payments/infrastructure/UnconfiguredPaymentGateway.java"), "");
            String paymentService = Files.readString(javaRoot.resolve("modules/payments/application/PaymentService.java"));
            String paymentController = Files.readString(javaRoot.resolve("modules/payments/api/PaymentController.java"));
            if (!paymentService.contains("idempotency.") || !paymentController.contains("Idempotency-Key")
                    || !paymentController.contains("Principal principal")) {
                throw new IOException("O módulo Payments não contém autenticação e reserva de idempotência obrigatórias.");
            }
        }
        for (String selected : config.selectedComponents()) {
            try {
                requireFile(javaRoot.resolve(ScaffoldComponentGenerator.relativePath(config, selected)), "");
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Componente seleccionado desconhecido: " + selected, invalid);
            }
        }
    }

    private static String layoutPath(ProjectConfig config) {
        return switch (config.architecture()) {
            case "hexagonal", "clean" -> "application/service/AuthService.java";
            case "modular" -> "modules/authentication/service/AuthService.java";
            default -> "modules/auth/service/AuthService.java";
        };
    }

    private static void assertPom(Document pom, ProjectConfig config) throws IOException {
        Element project = pom.getDocumentElement();
        if (project == null || !"project".equals(project.getTagName())) throw new IOException("POM inválido.");
        Element parent = child(project, "parent");
        if (parent == null || !"spring-boot-starter-parent".equals(text(parent, "artifactId"))) {
            throw new IOException("O POM não usa o Spring Boot starter parent.");
        }
        String boot = text(parent, "version");
        if (!config.springBootVersion().equals(boot)) {
            throw new IOException("Spring Boot no POM (" + boot + ") difere da selecção (" + config.springBootVersion() + ").");
        }
        String artifact = text(project, "artifactId");
        String expected = config.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (!expected.equals(artifact)) throw new IOException("artifactId inesperado: " + artifact);
        String group = text(project, "groupId");
        if (group == null || group.isBlank()) throw new IOException("O POM não declara groupId.");
        Element properties = child(project, "properties");
        if (properties == null || !config.javaVersion().equals(text(properties, "java.version"))) {
            throw new IOException("java.version no POM difere da selecção.");
        }
        List<String> dependencies = new ArrayList<>();
        Element deps = child(project, "dependencies");
        if (deps != null) {
            for (Node node = deps.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && "dependency".equals(element.getTagName())) {
                    dependencies.add(text(element, "artifactId"));
                }
            }
        }
        if (config.database().equals("postgres") && !dependencies.contains("postgresql")) {
            throw new IOException("O POM não contém o driver PostgreSQL.");
        }
        if (config.database().equals("mysql") && !dependencies.contains("mysql-connector-j") && !dependencies.contains("mysql")) {
            throw new IOException("O POM não contém o driver MySQL.");
        }
        if (config.database().equals("h2") && !dependencies.contains("h2")) {
            throw new IOException("O POM não contém o driver H2.");
        }
        if (config.authenticationEnabled() && !dependencies.contains("spring-boot-starter-data-jpa")) {
            throw new IOException("O POM não contém JPA exigido pela autenticação.");
        }
        for (String moduleDependency : ProjectModuleCatalog.dependencies(config.selectedModules())) {
            String requiredArtifact = switch (moduleDependency) {
                case "data-jpa" -> "spring-boot-starter-data-jpa";
                case "mail" -> "spring-boot-starter-mail";
                case "actuator" -> "spring-boot-starter-actuator";
                default -> moduleDependency;
            };
            if (!dependencies.contains(requiredArtifact)) {
                throw new IOException("O POM não contém a dependência exigida pelo módulo seleccionado: " + moduleDependency);
            }
        }
    }

    private static Document parsePom(Path pom) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(pom.toFile());
        } catch (Exception ex) {
            throw new IOException("pom.xml não é XML válido.", ex);
        }
    }

    private static Element child(Element parent, String name) {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && name.equals(element.getTagName())) return element;
        }
        return null;
    }

    private static String text(Element parent, String name) {
        Element child = child(parent, name);
        return child == null ? "" : child.getTextContent().strip();
    }

    private static void requireFile(Path root, String relative) throws IOException {
        Path file = relative.isBlank() ? root : root.resolve(relative);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Ficheiro obrigatório ausente: " + relative);
        if (Files.size(file) == 0) throw new IOException("Ficheiro obrigatório vazio: " + relative);
    }

    private static void requireDirectory(Path root, String relative) throws IOException {
        Path directory = relative.isBlank() ? root : root.resolve(relative);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Directório obrigatório ausente: " + relative);
    }

    private static void assertExecutable(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return;
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return;
        if (!Files.isExecutable(file)) {
            throw new IOException("Permissão de execução ausente: " + file.getFileName() + " (execute 'jinit doctor --fix .').");
        }
    }

    private static void rejectSymlinks(Path root) throws IOException {
        try (var paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                if (Files.isSymbolicLink(path)) throw new IOException("Link simbólico inesperado no projecto: " + root.relativize(path));
            }
        }
    }
}
