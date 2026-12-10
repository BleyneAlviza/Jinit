package io.jinit.cli;

import io.jinit.diagnostics.Doctor;
import io.jinit.i18n.Messages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Doctor command: diagnostics with repairs strictly limited to known permissions. */
public final class DoctorCommand {
    private DoctorCommand() { }

    /** Diagnóstico com reparações estritamente limitadas a permissões conhecidas. */
    public static boolean run(String[] args, Messages msg) throws Exception {
        boolean fix = false;
        Path project = Path.of(".");
        boolean pathSeen = false;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--fix")) {
                fix = true;
            } else if (args[i].startsWith("--")) {
                throw new IllegalArgumentException("Uso: jinit doctor [--fix] [pasta]");
            } else if (!pathSeen) {
                project = Path.of(args[i]);
                pathSeen = true;
            } else {
                throw new IllegalArgumentException("Uso: jinit doctor [--fix] [pasta]");
            }
        }
        Path root = project.toAbsolutePath().normalize();
        boolean healthy = true;
        if (Files.isRegularFile(root.resolve("jinit-manifest.json"))) {
            try {
                legacyChecks(root, msg);
            } catch (Exception ex) {
                System.err.println("[ERROR] " + safeMessage(ex));
                healthy = false;
            }
        }
        List<Doctor.Result> results = Doctor.check(root);
        printDiagnostics(results, msg);
        healthy = healthy && hasNoBlockingErrors(results);
        if (fix) {
            List<Doctor.Fix> fixes = Doctor.safeFixes(root);
            System.out.println("[doctor] " + msg.get("doctor.fix.header"));
            if (fixes.isEmpty()) {
                System.out.println("[doctor] " + msg.get("doctor.fix.none"));
            } else {
                for (Doctor.Fix repair : fixes) {
                    System.out.println("  [FIX] " + msg.get("doctor.fix.executable", root.relativize(repair.path()).toString()));
                }
                Doctor.applyFixes(root, fixes);
                for (Doctor.Fix repair : fixes) {
                    System.out.println("[doctor] " + msg.get("doctor.fix.applied", root.relativize(repair.path()).toString()));
                }
                results = Doctor.check(root);
                printDiagnostics(results, msg);
                healthy = hasNoBlockingErrors(results);
            }
        }
        System.out.println("[doctor] " + msg.get(healthy ? "doctor.healthy" : "doctor.unhealthy"));
        return healthy;
    }

    public static void printDiagnostics(List<Doctor.Result> results, Messages msg) {
        for (Doctor.Result result : results) {
            System.out.println("[" + result.status() + "] " + msg.get(result.messageKey(), result.detail()));
        }
    }

    public static boolean hasNoBlockingErrors(List<Doctor.Result> results) {
        return results.stream().noneMatch(result ->
                result.status() == Doctor.Status.ERROR || result.status() == Doctor.Status.CRITICAL);
    }


    public static void legacyChecks(Path root, Messages msg) throws IOException {
        Path p = root.toAbsolutePath().normalize();
        List<String> required = List.of(
                "pom.xml", "AGENTS.md", "SECURITY.md",
                "jinit-manifest.json", "scripts/bootstrap-env.sh", "scripts/rotate-jwt-keys.sh",
                "src/main/java", "src/test/java");
        List<String> missing = new ArrayList<>();
        for (String item : required) if (!Files.exists(p.resolve(item))) missing.add(item);
        if (Files.exists(p.resolve("src/test/java"))) {
            try (var paths = Files.walk(p.resolve("src/test/java"))) {
                List<String> testFiles = paths.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).toList();
                for (String expected : List.of("JwtKeyRotationTest.java", "SecurityBaselineStructureTest.java")) {
                    if (!testFiles.contains(expected)) missing.add("src/test/java/**/" + expected);
                }
            }
        }
        if (Files.exists(p.resolve("src/main/java"))) {
            try (var paths = Files.walk(p.resolve("src/main/java"))) {
                List<String> javaFiles = paths.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).toList();
                for (String expected : List.of("SecurityConfig.java", "JwtKeyRing.java", "RotatingJwtDecoder.java", "GlobalExceptionHandler.java")) {
                    if (!javaFiles.contains(expected)) missing.add("src/main/java/**/" + expected);
                }
            }
        }
        Path manifest = p.resolve("jinit-manifest.json");
        if (Files.exists(manifest)) {
            boolean dockerEnabled = Files.readString(manifest).matches("(?s).*\"docker\"\\s*:\\s*true.*");
            if (dockerEnabled && !Files.exists(p.resolve("compose.yaml"))) missing.add("compose.yaml");
            if (!dockerEnabled && Files.exists(p.resolve("compose.yaml"))) missing.add("compose.yaml inesperado");
            String manifestText = Files.readString(manifest);
            Matcher architectureMatcher = Pattern.compile("\"architecture\"\\s*:\\s*\"([^\"]+)\"").matcher(manifestText);
            String architecture = architectureMatcher.find() ? architectureMatcher.group(1) : "layered";
            String architectureFile = switch (architecture) {
                case "hexagonal" -> "HealthService.java";
                case "clean" -> "HealthUseCase.java";
                case "modular" -> "SharedKernel.java";
                default -> "SystemService.java";
            };
            if (Files.exists(p.resolve("src/main/java"))) {
                try (var paths = Files.walk(p.resolve("src/main/java"))) {
                    boolean present = paths.anyMatch(path -> path.getFileName().toString().equals(architectureFile));
                    if (!present) missing.add("ficheiro de arquitectura ausente: " + architectureFile);
                }
            }
            boolean rateLimitEnabled = manifestText.matches("(?s).*\"rateLimit\"\\s*:\\s*true.*");
            boolean redisStorage = manifestText.matches("(?s).*\"rateLimitStorage\"\\s*:\\s*\"redis\".*");
            boolean redisDeclared = manifestText.matches("(?s).*\"redis\"\\s*:\\s*true.*");
            boolean redisDependency = manifestText.contains("\"data-redis\"");
            if (redisStorage != redisDeclared || redisStorage != redisDependency) {
                missing.add("manifesto inconsistente: rateLimit/redis/dependencies");
            }
            if (rateLimitEnabled && !redisStorage && !manifestText.matches("(?s).*\"rateLimitStorage\"\\s*:\\s*\"memory\".*")) {
                missing.add("manifesto inconsistente: storage do rate limit");
            }
            Path appConfig = p.resolve("src/main/resources").resolve(dockerEnabled ? "application.yml" : "application.properties");
            if (!Files.isRegularFile(appConfig)) {
                missing.add(appConfig.getFileName() + " ausente para o formato de configuração seleccionado");
            } else {
                String configText = Files.readString(appConfig);
                boolean redisConfigured = dockerEnabled ? configText.contains("    redis:") : configText.contains("spring.data.redis.host=");
                if (redisStorage != redisConfigured) missing.add(appConfig.getFileName() + " inconsistente com o storage do rateLimit");
            }
            Path compose = p.resolve("compose.yaml");
            if (Files.exists(compose)) {
                boolean redisService = Files.readString(compose).contains("  redis:");
                if (redisStorage != redisService) missing.add("compose.yaml inconsistente com o storage do rateLimit");
            }
        }
        if (missing.isEmpty()) {
            System.out.println("[doctor] " + msg.get("doctor.ok", p));
        } else {
            System.out.println("[doctor] " + msg.get("doctor.problems", String.join(", ", missing)));
        }
        if (!missing.isEmpty()) throw new IllegalStateException(msg.get("doctor.failed"));
    }


    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
