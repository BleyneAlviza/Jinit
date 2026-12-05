package io.jinit.domain;

import java.time.Duration;
import java.util.Arrays;

/** Definição centralizada dos perfis de segurança e das suas predefinições. */
public enum SecurityProfile {
    DEVELOPMENT("development", "menu.profile.dev.title", "menu.profile.dev.desc", 300,
            Duration.ofMinutes(1), Duration.ofMinutes(5), "memory", false, false),
    STANDARD("standard", "menu.profile.std.title", "menu.profile.std.desc", 120,
            Duration.ofMinutes(1), Duration.ofMinutes(15), "redis", false, true),
    STRICT("strict", "menu.profile.strict.title", "menu.profile.strict.desc", 60,
            Duration.ofMinutes(1), Duration.ofMinutes(30), "redis", true, true),
    CUSTOM("custom", "menu.profile.custom.title", "menu.profile.custom.desc", 120,
            Duration.ofMinutes(1), Duration.ofMinutes(15), "redis", false, true);

    private final String id;
    private final String titleKey;
    private final String descriptionKey;
    private final int maxRequests;
    private final Duration window;
    private final Duration banDuration;
    private final String rateLimitStorage;
    private final boolean failClosedRequired;
    private final boolean redisRequired;

    SecurityProfile(String id, String titleKey, String descriptionKey, int maxRequests,
                    Duration window, Duration banDuration, String rateLimitStorage,
                    boolean failClosedRequired, boolean redisRequired) {
        this.id = id;
        this.titleKey = titleKey;
        this.descriptionKey = descriptionKey;
        this.maxRequests = maxRequests;
        this.window = window;
        this.banDuration = banDuration;
        this.rateLimitStorage = rateLimitStorage;
        this.failClosedRequired = failClosedRequired;
        this.redisRequired = redisRequired;
    }

    public String id() { return id; }
    public String titleKey() { return titleKey; }
    public String descriptionKey() { return descriptionKey; }
    public int maxRequests() { return maxRequests; }
    public Duration window() { return window; }
    public Duration banDuration() { return banDuration; }
    public String rateLimitStorage() { return rateLimitStorage; }
    public boolean failClosedRequired() { return failClosedRequired; }
    public boolean redisRequired() { return redisRequired; }
    public boolean isCustom() { return this == CUSTOM; }

    public static SecurityProfile fromId(String id) {
        return Arrays.stream(values()).filter(profile -> profile.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Perfil de segurança desconhecido: " + id));
    }
}
