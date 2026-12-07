package io.jinit.domain;

import java.util.Arrays;

/** Estratégias de autenticação local implementadas pelo gerador. */
public enum AuthenticationOption {
    NONE("none", "menu.auth.none.title", "menu.auth.none.desc"),
    JWT("jwt", "menu.auth.jwt.title", "menu.auth.jwt.desc");

    private final String id;
    private final String titleKey;
    private final String descriptionKey;

    AuthenticationOption(String id, String titleKey, String descriptionKey) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }

    public static AuthenticationOption fromId(String value) {
        return Arrays.stream(values()).filter(option -> option.id.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Autenticação desconhecida: " + value));
    }
}
