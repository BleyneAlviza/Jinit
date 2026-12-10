package io.jinit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import io.jinit.domain.ProjectModuleCatalog;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectModuleDependencyTest {
    @TempDir Path temp;

    @Test
    void webhookModuleAddsPublicCallbackRouteToSecurityConfiguration() throws Exception {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--modules", "webhooks",
                "--package", "ao.demo.webhooks",
                "--db", "h2"), "21", "4.2.0");
        JInit.applySecureBaseline(config, temp, JInit.dependenciesFor(config));

        String security = Files.readString(temp.resolve(
                "src/main/java/ao/demo/webhooks/config/security/SecurityConfig.java"));
        assertTrue(security.contains("/api/webhooks/**"));
        assertTrue(security.contains(".requestMatchers(\"/api/webhooks/**\").permitAll()") ||
                security.contains("\"/api/webhooks/**\""));
    }

    @Test
    void selectingPaymentsExpandsRequiredModulesAndDependencies() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--modules", "payments",
                "--components", "controller,service",
                "--project-language", "pt"), "21", "4.2.0");

        assertTrue(config.selectedModules().containsAll(Set.of("payments", "webhooks", "idempotency")));
        assertTrue(config.selectedComponents().containsAll(Set.of("controller", "service")));
        assertTrue(JInit.dependenciesFor(config).containsAll(Set.of("data-jpa", "postgresql")));
        String manifest = JInit.manifest(config, JInit.dependenciesFor(config));
        assertTrue(manifest.contains("\"payments\""));
        assertTrue(manifest.contains("\"webhooks\""));
        assertTrue(manifest.contains("\"controller\""));
    }

    @Test
    void optionalPackagesAreAddedToInitializrDependenciesAndRecordedInManifest() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--packages", "lombok,mapstruct",
                "--modules", "audit"), "21", "4.2.0");

        assertTrue(config.selectedPackages().containsAll(Set.of("lombok", "mapstruct")));
        assertTrue(JInit.dependenciesFor(config).containsAll(Set.of("lombok", "mapstruct")));
        String manifest = JInit.manifest(config, JInit.dependenciesFor(config));
        assertTrue(manifest.contains("\"selectedPackages\": ["));
        assertTrue(manifest.contains("\"lombok\""));
        assertTrue(manifest.contains("\"mapstruct\""));
    }

    @Test
    void packageSelectionExcludesCoreDependenciesAndRejectsMalformedIds() {
        Set<String> available = Set.of("web", "data-jpa", "lombok", "mapstruct");
        Set<String> visible = ProjectModuleCatalog.packageChoices(available).stream()
                .map(ProjectModuleCatalog.Choice::id).collect(java.util.stream.Collectors.toSet());

        assertTrue(visible.containsAll(Set.of("lombok", "mapstruct")));
        assertFalse(visible.contains("web"));
        assertFalse(visible.contains("data-jpa"));
        assertThrows(IllegalArgumentException.class,
                () -> ProjectModuleCatalog.parsePackages("lombok,../unsafe"));
    }

    @Test
    void paymentModuleCannotBeGeneratedWithoutAuthentication() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--modules", "payments",
                "--authentication", "none",
                "--db", "h2"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(config));
    }

    @Test
    void standaloneWebhookModuleCannotBeGeneratedWithoutPersistentDatabase() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--modules", "webhooks",
                "--db", "none",
                "--authentication", "none"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(config));
    }

    @Test
    void paymentModuleCannotBeGeneratedWithoutPersistentDatabase() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig config = builder.configFromOptions(Map.of(
                "--modules", "payments",
                "--db", "none",
                "--authentication", "none"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(config));
    }

    @Test
    void accountRecoveryRequiresAuthenticationAndPersistentDatabase() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        ProjectConfig withoutAuth = builder.configFromOptions(Map.of(
                "--modules", "account-recovery",
                "--db", "h2",
                "--authentication", "none"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(withoutAuth));

        ProjectConfig withoutDatabase = builder.configFromOptions(Map.of(
                "--modules", "account-recovery",
                "--db", "none"), "21", "4.2.0");
        assertThrows(IllegalArgumentException.class, () -> builder.validate(withoutDatabase));
    }

    @Test
    void unknownModuleCannotSilentlyEnterTheGeneratedProject() {
        ProjectConfigBuilder builder = new ProjectConfigBuilder(new Messages(Language.EN));
        assertThrows(IllegalArgumentException.class, () -> builder.configFromOptions(
                Map.of("--modules", "payments,unknown"), "21", "4.2.0"));
        assertFalse(ProjectModuleCatalog.expand(Set.of("audit")).contains("payments"));
    }
}
