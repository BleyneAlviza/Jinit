package io.jinit.domain;

import java.nio.file.Path;
import java.time.Duration;

/** Configuração imutável de um projecto a gerar. Não contém segredos. */
public record ProjectConfig(
        String name,
        String packageName,
        String javaVersion,
        String architecture,
        String database,
        String securityProfile,
        boolean rateLimit,
        int rateLimitMaxRequests,
        Duration rateLimitWindow,
        Duration rateLimitBanDuration,
        boolean rateLimitFailOpen,
        int bcryptStrength,
        Path output,
        boolean docker) {

    /** Construtor de compatibilidade para chamadas sem a opção Docker. */
    public ProjectConfig(String name, String packageName, String javaVersion, String architecture,
                         String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                         Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                         int bcryptStrength, Path output) {
        this(name, packageName, javaVersion, architecture, database, securityProfile, rateLimit,
                rateLimitMaxRequests, rateLimitWindow, rateLimitBanDuration, rateLimitFailOpen,
                bcryptStrength, output, false);
    }

    public SecurityProfile profile() { return SecurityProfile.fromId(securityProfile); }

    /** O perfil development usa um limitador em memória; os restantes usam Redis quando activo. */
    public boolean usesRedis() { return rateLimit && profile().rateLimitStorage().equals("redis"); }

    /** O perfil development usa um limitador em memória, sem dependência de Redis. */
    public boolean usesInMemoryRateLimit() { return rateLimit && profile().rateLimitStorage().equals("memory"); }
}
