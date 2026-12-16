package io.jinit.domain;

import io.jinit.i18n.Messages;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Registry for optional generated features and architecture building blocks. */
public final class ProjectModuleCatalog {
    public record Choice(String id, String titleKey, String descriptionKey) { }
    private record Definition(Choice choice, Set<String> prerequisites, Set<String> dependencies,
                              boolean requiresDatabase) { }

    private static final List<Definition> MODULES = List.of(
            new Definition(new Choice("payments", "module.payments.title", "module.payments.desc"), Set.of("webhooks", "idempotency"), Set.of("data-jpa"), true),
            new Definition(new Choice("webhooks", "module.webhooks.title", "module.webhooks.desc"), Set.of(), Set.of("data-jpa"), true),
            new Definition(new Choice("idempotency", "module.idempotency.title", "module.idempotency.desc"), Set.of(), Set.of("data-jpa"), true),
            new Definition(new Choice("account-recovery", "module.account-recovery.title", "module.account-recovery.desc"), Set.of(), Set.of("data-jpa"), true),
            new Definition(new Choice("resource-ownership", "module.resource-ownership.title", "module.resource-ownership.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("supply-chain-security", "module.supply-chain-security.title", "module.supply-chain-security.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("notifications", "module.notifications.title", "module.notifications.desc"), Set.of(), Set.of("mail"), false),
            new Definition(new Choice("audit", "module.audit.title", "module.audit.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("secure-uploads", "module.secure-uploads.title", "module.secure-uploads.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("mfa-totp", "module.mfa-totp.title", "module.mfa-totp.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("webauthn", "module.webauthn.title", "module.webauthn.desc"), Set.of(), Set.of("data-jpa"), true),
            new Definition(new Choice("ssrf-protection", "module.ssrf-protection.title", "module.ssrf-protection.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("password-breach-check", "module.password-breach-check.title", "module.password-breach-check.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("field-encryption", "module.field-encryption.title", "module.field-encryption.desc"), Set.of(), Set.of(), false),
            new Definition(new Choice("observability", "module.observability.title", "module.observability.desc"), Set.of(), Set.of("actuator"), false)
    );

    private static final List<Choice> COMPONENTS = List.of(
            new Choice("controller", "component.controller.title", "component.controller.desc"),
            new Choice("service", "component.service.title", "component.service.desc"),
            new Choice("repository", "component.repository.title", "component.repository.desc"),
            new Choice("entity", "component.entity.title", "component.entity.desc"),
            new Choice("dto", "component.dto.title", "component.dto.desc"),
            new Choice("mapper", "component.mapper.title", "component.mapper.desc"),
            new Choice("exception", "component.exception.title", "component.exception.desc"),
            new Choice("configuration", "component.configuration.title", "component.configuration.desc")
    );

    private static final Map<String, Definition> BY_ID = MODULES.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(d -> d.choice().id(), d -> d));

    private ProjectModuleCatalog() { }

    public static List<Choice> moduleChoices(Messages messages) { return MODULES.stream().map(Definition::choice).toList(); }
    public static List<Choice> componentChoices(Messages messages) { return COMPONENTS; }

    /** Returns optional Spring Initializr packages advertised by the current metadata catalogue. */
    public static List<Choice> packageChoices(Set<String> available) {
        return packageChoices(available, Set.of(
                "web", "validation", "security", "actuator", "oauth2-resource-server",
                "data-jpa", "postgresql", "mysql", "h2"));
    }

    public static List<Choice> packageChoices(Set<String> available, Set<String> alreadyIncluded) {
        Set<String> managed = new LinkedHashSet<>();
        if (alreadyIncluded != null) managed.addAll(alreadyIncluded);
        managed.addAll(Set.of("postgresql", "mysql", "h2"));
        if (available == null) return List.of();
        return available.stream()
                .filter(id -> id != null && id.matches("[a-z][a-z0-9-]{0,63}"))
                .filter(id -> !managed.contains(id))
                .sorted()
                .map(id -> new Choice(id, "literal:" + id, "menu.multiselect.packageDescription"))
                .toList();
    }

    /** Parses explicit package IDs; the selected Spring Boot catalog validates availability later. */
    public static Set<String> parsePackages(String value) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (value == null || value.isBlank() || value.strip().equalsIgnoreCase("none")) return Set.of();
        for (String raw : value.split("[,;]")) {
            String id = raw.strip().toLowerCase(Locale.ROOT);
            if (id.isBlank() || id.equals("none")) continue;
            if (!id.matches("[a-z][a-z0-9-]{0,63}")) {
                throw new IllegalArgumentException("Invalid Spring Initializr package ID: " + id);
            }
            selected.add(id);
        }
        return Set.copyOf(selected);
    }

    public static Set<String> parse(String value) {
        return parseValues(value, MODULES.stream().map(d -> d.choice().id()).collect(java.util.stream.Collectors.toSet()));
    }
    public static Set<String> parseComponents(String value) {
        return expandComponents(parseValues(value,
                COMPONENTS.stream().map(Choice::id).collect(java.util.stream.Collectors.toSet())));
    }

    /** Mapper scaffolds require both the model and the DTO they convert. */
    public static Set<String> expandComponents(Set<String> selected) {
        LinkedHashSet<String> expanded = new LinkedHashSet<>();
        if (selected != null) expanded.addAll(selected);
        if (expanded.contains("mapper")) {
            expanded.add("entity");
            expanded.add("dto");
        }
        return Set.copyOf(expanded);
    }
    private static Set<String> parseValues(String value, Set<String> allowed) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (value == null || value.isBlank() || value.strip().equalsIgnoreCase("none")) return Set.of();
        for (String raw : value.split("[,;]")) {
            String id = raw.strip().toLowerCase(Locale.ROOT);
            if (id.isBlank() || id.equals("none")) continue;
            if (!allowed.contains(id)) throw new IllegalArgumentException("Unknown selection: " + id);
            selected.add(id);
        }
        return Set.copyOf(selected);
    }

    /** Adds required modules recursively (for example Payments -> Webhooks + Idempotency). */
    public static Set<String> expand(Set<String> selected) {
        LinkedHashSet<String> expanded = new LinkedHashSet<>();
        if (selected != null) expanded.addAll(selected);
        boolean changed;
        do {
            changed = false;
            for (String id : List.copyOf(expanded)) {
                Definition definition = BY_ID.get(id);
                if (definition == null) throw new IllegalArgumentException("Unknown module: " + id);
                for (String prerequisite : definition.prerequisites()) if (expanded.add(prerequisite)) changed = true;
            }
        } while (changed);
        return Set.copyOf(expanded);
    }

    public static void validate(Set<String> modules, Set<String> components) {
        for (String id : modules) if (!BY_ID.containsKey(id)) throw new IllegalArgumentException("Unknown module: " + id);
        Set<String> allowed = COMPONENTS.stream().map(Choice::id).collect(java.util.stream.Collectors.toSet());
        for (String id : components) if (!allowed.contains(id)) throw new IllegalArgumentException("Unknown component: " + id);
        if (components.contains("mapper") && !components.containsAll(Set.of("entity", "dto"))) {
            throw new IllegalArgumentException("The mapper component requires entity and dto.");
        }
    }

    public static void validatePackages(Set<String> packages) {
        if (packages == null) return;
        for (String id : packages) {
            if (id == null || !id.matches("[a-z][a-z0-9-]{0,63}")) {
                throw new IllegalArgumentException("Invalid Spring Initializr package ID: " + id);
            }
        }
    }

    public static boolean requiresDatabase(Set<String> modules) {
        return modules.stream().map(BY_ID::get).anyMatch(d -> d != null && d.requiresDatabase());
    }
    public static List<String> dependencies(Set<String> modules) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String id : modules) {
            Definition definition = BY_ID.get(id);
            if (definition == null) throw new IllegalArgumentException("Unknown module: " + id);
            result.addAll(definition.dependencies());
        }
        return new ArrayList<>(result);
    }
}
