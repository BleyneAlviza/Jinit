package io.jinit.i18n;

import io.jinit.validation.JavaPackageValidator;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/** Camada de localização: nenhuma string visível ao utilizador deve ficar na lógica de negócio. */
public final class Messages {
    private static final String BASE = "io.jinit.i18n.messages";
    private final Language language;
    private final ResourceBundle bundle;
    private final ResourceBundle fallback;

    public Messages(Language language) {
        Language effective = language == null ? Language.PT : language;
        this.language = effective;
        ResourceBundle.Control control = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);
        this.bundle = ResourceBundle.getBundle(BASE, effective.locale(), control);
        this.fallback = ResourceBundle.getBundle(BASE, Locale.ENGLISH, control);
    }

    public Language language() { return language; }

    /** Devolve a tradução ou, em falta, a tradução inglesa; nunca devolve uma chave crua isolada. */
    public String get(String key, Object... arguments) {
        String value;
        if (bundle.containsKey(key)) value = bundle.getString(key);
        else if (fallback.containsKey(key)) value = fallback.getString(key);
        else return "[?:" + key + "]";
        return arguments.length == 0 ? value : MessageFormat.format(value, arguments);
    }

    public String packageProblem(JavaPackageValidator.Result result) {
        if (result.valid()) return get("package.valid");
        String key = switch (result.issue()) {
            case EMPTY -> "package.empty";
            case EMPTY_SEGMENT -> "package.emptySegment";
            case RESERVED_KEYWORD -> "package.keyword";
            case INVALID_IDENTIFIER -> "package.invalidIdentifier";
            case SINGLE_SEGMENT_STYLE -> "package.style";
        };
        return get(key, result.detail());
    }

    public String packageStyleWarning(String detail) {
        return get("package.styleWarning", JavaPackageValidator.suggestion(detail));
    }

    /** Chaves obrigatórias partilhadas por todos os idiomas (usadas nos testes de localização). */
    public static List<String> requiredKeys() {
        return List.of("app.title", "prompt.language", "prompt.name", "prompt.package", "prompt.java",
                "prompt.architecture", "prompt.database", "prompt.profile", "prompt.docker", "prompt.output", "prompt.packages",
                "menu.choose", "menu.invalid", "menu.multiselect.packageDescription", "menu.profile.dev.desc", "menu.profile.std.desc",
                "menu.profile.strict.desc", "menu.profile.custom.desc", "menu.arch.layered.desc",
                "menu.db.postgres.desc", "menu.db.mysql.title", "menu.db.mysql.desc", "menu.db.h2.desc", "menu.db.none.desc", "menu.docker.desc",
                "prompt.mysql.external", "error.mysqlNeedsDockerOrExternal", "next.mysqlExternal",
                "error.unknownCommand", "error.invalidPackage", "doctor.ok", "doctor.problems",
                "progress.metadata", "step.1", "created", "help.text");
    }
}
