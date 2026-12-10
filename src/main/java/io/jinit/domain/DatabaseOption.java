package io.jinit.domain;

import java.util.Arrays;
import java.util.List;

/** Opções de base de dados suportadas pelo gerador. */
public enum DatabaseOption {
    POSTGRES("postgres", "menu.db.postgres.title", "menu.db.postgres.desc", true),
    MYSQL("mysql", "menu.db.mysql.title", "menu.db.mysql.desc", true),
    H2("h2", "menu.db.h2.title", "menu.db.h2.desc", true),
    NONE("none", "menu.db.none.title", "menu.db.none.desc", true);

    private final String id;
    private final String titleKey;
    private final String descriptionKey;
    private final boolean implemented;

    DatabaseOption(String id, String titleKey, String descriptionKey, boolean implemented) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
        this.implemented = implemented;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }
    public boolean implemented() { return implemented; }

    public static List<DatabaseOption> available() {
        return Arrays.stream(values()).filter(DatabaseOption::implemented).toList();
    }

    public static DatabaseOption fromId(String id) {
        return Arrays.stream(values()).filter(option -> option.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Base de dados desconhecida: " + id));
    }
}
