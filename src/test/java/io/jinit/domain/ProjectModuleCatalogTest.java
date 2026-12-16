package io.jinit.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProjectModuleCatalogTest {
    @Test
    void paymentsAddsWebhookAndIdempotencyPrerequisites() {
        Set<String> modules = ProjectModuleCatalog.expand(Set.of("payments"));
        assertTrue(modules.containsAll(Set.of("payments", "webhooks", "idempotency")));
        assertTrue(ProjectModuleCatalog.requiresDatabase(modules));
        assertTrue(ProjectModuleCatalog.dependencies(modules).contains("data-jpa"));
    }

    @Test
    void webhooksRequirePersistentStorageForReplayProtection() {
        assertTrue(ProjectModuleCatalog.requiresDatabase(Set.of("webhooks")));
        assertTrue(ProjectModuleCatalog.dependencies(Set.of("webhooks")).contains("data-jpa"));
    }

    @Test
    void selectionsAreParsedAndValidatedAgainstTheCatalog() {
        assertEquals(Set.of("payments", "audit"), ProjectModuleCatalog.parse("payments,audit"));
        assertEquals(Set.of("controller", "repository"), ProjectModuleCatalog.parseComponents("controller;repository"));
        assertThrows(IllegalArgumentException.class, () -> ProjectModuleCatalog.parse("payments,unknown"));
        assertThrows(IllegalArgumentException.class, () -> ProjectModuleCatalog.parseComponents("controller,unknown"));
    }

    @Test
    void selectingMapperAutomaticallyAddsEntityAndDto() {
        assertEquals(Set.of("mapper", "entity", "dto"),
                ProjectModuleCatalog.parseComponents("mapper"));
        assertThrows(IllegalArgumentException.class,
                () -> ProjectModuleCatalog.validate(Set.of(), Set.of("mapper")));
    }

    @Test
    void optionalModulesCanRemainEmpty() {
        assertTrue(ProjectModuleCatalog.expand(Set.of()).isEmpty());
        assertFalse(ProjectModuleCatalog.requiresDatabase(Set.of("audit")));
        assertTrue(ProjectModuleCatalog.dependencies(Set.of("audit")).isEmpty());
    }
    @Test
    void springJpaIsShownOnlyWhenTheSelectedConfigurationDoesNotAlreadyIncludeIt() {
        Set<String> available = Set.of("web", "data-jpa", "postgresql", "h2", "lombok", "mapstruct");
        Set<String> withoutDatabase = ProjectModuleCatalog.packageChoices(available, Set.of("web"))
                .stream().map(ProjectModuleCatalog.Choice::id).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("data-jpa", "lombok", "mapstruct"), withoutDatabase);

        Set<String> withPostgres = ProjectModuleCatalog.packageChoices(available, Set.of("web", "data-jpa", "postgresql"))
                .stream().map(ProjectModuleCatalog.Choice::id).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("lombok", "mapstruct"), withPostgres);
    }
}
