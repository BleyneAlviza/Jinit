package io.jinit.domain;

import java.util.Arrays;

/** Codificadores de password suportados na aplicação gerada. */
public enum PasswordEncoderOption {
    BCRYPT("bcrypt", "menu.encoder.bcrypt.title", "menu.encoder.bcrypt.desc"),
    ARGON2ID("argon2id", "menu.encoder.argon2id.title", "menu.encoder.argon2id.desc");

    private final String id;
    private final String titleKey;
    private final String descriptionKey;

    PasswordEncoderOption(String id, String titleKey, String descriptionKey) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }

    public static PasswordEncoderOption fromId(String value) {
        return Arrays.stream(values()).filter(option -> option.id.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Codificador desconhecido: " + value));
    }
}
