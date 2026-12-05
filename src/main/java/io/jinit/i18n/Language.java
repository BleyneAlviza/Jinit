package io.jinit.i18n;

import java.util.Locale;

/** Idiomas suportados pela interface do jinit. */
public enum Language {
    PT("pt", Locale.forLanguageTag("pt")),
    EN("en", Locale.ENGLISH);

    private final String code;
    private final Locale locale;

    Language(String code, Locale locale) { this.code = code; this.locale = locale; }

    public String code() { return code; }
    public Locale locale() { return locale; }

    public static Language fromCode(String value) {
        if (value == null) return null;
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        for (Language language : values()) if (language.code.equals(normalized)) return language;
        return null;
    }
}
