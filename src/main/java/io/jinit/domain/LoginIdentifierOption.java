package io.jinit.domain;

import java.util.Arrays;

/** Identificador usado no login. */
public enum LoginIdentifierOption {
    EMAIL("email", "menu.identifier.email.title", "menu.identifier.email.desc"),
    USERNAME("username", "menu.identifier.username.title", "menu.identifier.username.desc"),
    EMAIL_OR_USERNAME("email-or-username", "menu.identifier.both.title", "menu.identifier.both.desc");

    private final String id;
    private final String titleKey;
    private final String descriptionKey;

    LoginIdentifierOption(String id, String titleKey, String descriptionKey) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }

    public static LoginIdentifierOption fromId(String value) {
        return Arrays.stream(values()).filter(option -> option.id.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Identificador de login desconhecido: " + value));
    }
}
