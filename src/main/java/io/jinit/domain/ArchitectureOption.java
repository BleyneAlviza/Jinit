package io.jinit.domain;

import java.util.Arrays;
import java.util.List;

/** Opções de arquitectura. Só são apresentadas as que têm template implementado e testado. */
public enum ArchitectureOption {
    LAYERED("layered", "menu.arch.layered.title", "menu.arch.layered.desc", true),
    HEXAGONAL("hexagonal", "menu.arch.hexagonal.title", "menu.arch.hexagonal.desc", true),
    CLEAN("clean", "menu.arch.clean.title", "menu.arch.clean.desc", true),
    MODULAR("modular", "menu.arch.modular.title", "menu.arch.modular.desc", true);

    private final String id;
    private final String titleKey;
    private final String descriptionKey;
    private final boolean implemented;

    ArchitectureOption(String id, String titleKey, String descriptionKey, boolean implemented) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
        this.implemented = implemented;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }
    public boolean implemented() { return implemented; }

    public static List<ArchitectureOption> available() {
        return Arrays.stream(values()).filter(ArchitectureOption::implemented).toList();
    }

    public static ArchitectureOption fromId(String id) {
        return Arrays.stream(values()).filter(option -> option.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Arquitectura desconhecida: " + id));
    }
}
