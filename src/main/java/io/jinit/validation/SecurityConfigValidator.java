package io.jinit.validation;

import io.jinit.domain.ProjectConfig;
import io.jinit.domain.SecurityProfile;
import java.util.ArrayList;
import java.util.List;

/** Valida combinações de configuração de segurança com estados accionáveis. */
public final class SecurityConfigValidator {
    public enum Status { PASS, INFO, WARNING, ERROR, CRITICAL }

    public record Finding(Status status, String code, String messageKey, List<Object> arguments) {
        static Finding of(Status status, String code, String key, Object... args) {
            return new Finding(status, code, key, List.of(args));
        }
    }

    private SecurityConfigValidator() {}

    public static List<Finding> validate(ProjectConfig config) {
        List<Finding> findings = new ArrayList<>();
        SecurityProfile profile;
        try {
            profile = config.profile();
        } catch (IllegalArgumentException ex) {
            findings.add(Finding.of(Status.ERROR, "PROFILE_INVALID", "finding.profileInvalid", config.securityProfile()));
            return findings;
        }
        findings.add(Finding.of(Status.PASS, "PROFILE_OK", "finding.profileOk", profile.id()));

        if (!config.rateLimit()) {
            findings.add(Finding.of(Status.WARNING, "RATE_LIMIT_DISABLED", "finding.rateLimitDisabled"));
        } else if (profile.failClosedRequired() && config.rateLimitFailOpen()) {
            findings.add(Finding.of(Status.ERROR, "STRICT_FAIL_OPEN", "finding.strictFailOpen"));
        } else if (config.usesRedis()) {
            findings.add(Finding.of(Status.WARNING, "REDIS_RUNTIME", "finding.redisRuntime"));
        } else if (config.usesInMemoryRateLimit()) {
            findings.add(Finding.of(Status.WARNING, "RATE_LIMIT_LOCAL", "finding.rateLimitLocal"));
        }

        if (config.authenticationEnabled() && config.database().equals("none")) {
            findings.add(Finding.of(Status.ERROR, "AUTH_DB", "finding.authRequiresDatabase"));
        }
        if (config.publicRegistration()) {
            findings.add(Finding.of(Status.WARNING, "PUBLIC_REGISTRATION", "finding.publicRegistration"));
        }
        if (config.passwordEncoder().equals("argon2id")) {
            findings.add(Finding.of(Status.INFO, "ARGON2", "finding.argon2Dependency"));
        }
        if (config.bcryptStrength() < 10 || config.bcryptStrength() > 14) {
            findings.add(Finding.of(Status.ERROR, "BCRYPT_RANGE", "finding.bcryptRange"));
        }
        if (config.database().equals("h2") && profile == SecurityProfile.STRICT) {
            findings.add(Finding.of(Status.WARNING, "H2_STRICT", "finding.h2Strict"));
        }
        if (config.database().equals("postgres") && !config.docker()) {
            findings.add(Finding.of(Status.WARNING, "POSTGRES_EXTERNAL", "finding.postgresExternal"));
        }
        if (config.docker() && !config.usesRedis() && !config.database().equals("postgres") && !config.database().equals("h2")) {
            findings.add(Finding.of(Status.WARNING, "DOCKER_NO_SERVICES", "finding.dockerNoServices"));
        }
        if (profile == SecurityProfile.DEVELOPMENT) {
            findings.add(Finding.of(Status.WARNING, "DEV_SHORTCUTS", "finding.devShortcuts"));
        }
        return findings;
    }

    public static boolean blocksGeneration(List<Finding> findings) {
        return findings.stream().anyMatch(finding -> finding.status() == Status.ERROR || finding.status() == Status.CRITICAL);
    }
}
