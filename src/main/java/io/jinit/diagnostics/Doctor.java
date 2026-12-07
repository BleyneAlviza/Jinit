package io.jinit.diagnostics;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Environment and project diagnostics. Optional services never masquerade as a broken project. */
public final class Doctor {
    public enum Status { PASS, WARNING, ERROR, CRITICAL, INFO }

    public record Result(Status status, String code, String messageKey, String detail) {}
    public record Fix(Path path, String messageKey) {}

    private Doctor() {}

    public static List<Result> check(Path project) {
        List<Result> results = new ArrayList<>();
        String javaVersion = System.getProperty("java.version", "");
        int runningMajor = parseMajor(javaVersion);
        results.add(new Result(runningMajor >= 21 ? Status.PASS : Status.ERROR, "JAVA_RUNTIME",
                "diag.javaRuntime", javaVersion));

        String javaHome = System.getenv().getOrDefault("JAVA_HOME", "");
        String javaCommand = commandPath("java");
        if (!javaHome.isBlank() && !javaCommand.isBlank()
                && !javaCommand.startsWith(javaHome.replaceAll("/+$", "") + "/")) {
            results.add(new Result(Status.WARNING, "JAVA_HOME_MISMATCH", "diag.javaHomeMismatch",
                    javaHome + " != " + javaCommand));
        } else if (!javaHome.isBlank()) {
            results.add(new Result(Status.PASS, "JAVA_HOME", "diag.javaHome", javaHome));
        }

        String javacVersion = firstLine(stripAnsi(run(List.of("javac", "-version"))));
        int compilerMajor = parseToolMajor(javacVersion);
        results.add(new Result(compilerMajor < 21 ? Status.ERROR : Status.PASS, "JAVAC",
                "diag.javac", javacVersion.isBlank() ? "não encontrado" : javacVersion));

        Path root = project.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            results.add(new Result(Status.CRITICAL, "PROJECT_DIR", "diag.projectMissing", root.toString()));
            return results;
        }

        Path manifest = root.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) {
            results.add(new Result(Status.INFO, "PROJECT", "diag.noProject", root.toString()));
            results.add(initializr());
            return results;
        }

        String content = read(manifest);
        int targetJava = toInt(manifestValue(content, "javaVersion"), 0);
        if (compilerMajor > 0 && targetJava > 0 && compilerMajor < targetJava) {
            results.add(new Result(Status.ERROR, "JAVA_TARGET", "diag.javaTargetTooNew",
                    "project=" + targetJava + ", compiler=" + compilerMajor));
        } else if (compilerMajor > 0 && targetJava > 0) {
            results.add(new Result(Status.PASS, "JAVA_TARGET", "diag.javaTargetOk",
                    "project=" + targetJava + ", compiler=" + compilerMajor));
        }

        results.add(tool("MAVEN", "diag.maven", "mvn", "--version", "mvn"));
        results.add(wrapper(root));
        results.add(scriptPermissions(root));
        results.add(envFile(root, content));
        results.add(manifestConsistency(root, content));
        results.add(profile(root, content));
        results.add(docker(root, content));
        results.add(redis(root, content));
        results.add(database(root, content));
        results.add(portAvailability(root));
        results.add(initializr());
        return results;
    }

    public static List<Fix> safeFixes(Path project) {
        Path root = project.toAbsolutePath().normalize();
        List<Fix> fixes = new ArrayList<>();
        if (!Files.isRegularFile(root.resolve("jinit-manifest.json"))) return fixes;
        for (String relative : List.of("mvnw", "scripts/bootstrap-env.sh", "scripts/rotate-jwt-keys.sh",
                "scripts/package-project.sh")) {
            Path file = root.resolve(relative).normalize();
            if (!file.startsWith(root) || Files.isSymbolicLink(file) || !Files.isRegularFile(file)) continue;
            if (isPosix() && !Files.isExecutable(file)) fixes.add(new Fix(file, "doctor.fix.executable"));
        }
        Path env = root.resolve(".env").normalize();
        if (isPosix() && Files.isRegularFile(env, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(env)) {
            try {
                Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(env);
                if (permissions.contains(PosixFilePermission.GROUP_READ)
                        || permissions.contains(PosixFilePermission.OTHERS_READ)
                        || permissions.contains(PosixFilePermission.GROUP_WRITE)
                        || permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
                    fixes.add(new Fix(env, "doctor.fix.env"));
                }
            } catch (IOException ignored) {
                // A permission check failure is reported by the regular diagnostics, not as a safe fix.
            }
        }
        return fixes;
    }

    public static void applyFixes(Path project, List<Fix> fixes) throws IOException {
        Path root = project.toAbsolutePath().normalize();
        for (Fix fix : fixes) {
            Path file = fix.path().normalize();
            if (!file.startsWith(root) || Files.isSymbolicLink(file) || !Files.isRegularFile(file)) {
                throw new IOException("Reparação recusada fora do projecto: " + file);
            }
            if ("doctor.fix.env".equals(fix.messageKey())) {
                Files.setPosixFilePermissions(file, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
                continue;
            }
            Set<PosixFilePermission> permissions = new LinkedHashSet<>(Files.getPosixFilePermissions(file));
            permissions.add(PosixFilePermission.OWNER_EXECUTE);
            permissions.add(PosixFilePermission.GROUP_EXECUTE);
            permissions.add(PosixFilePermission.OTHERS_EXECUTE);
            Files.setPosixFilePermissions(file, permissions);
            if (!Files.isExecutable(file)) throw new IOException("Permissão de execução não aplicada: " + file);
        }
        Path env = root.resolve(".env");
        if (Files.isRegularFile(env, LinkOption.NOFOLLOW_LINKS) && isPosix()) {
            Files.setPosixFilePermissions(env, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        }
    }

    private static Result wrapper(Path root) {
        Path wrapper = root.resolve("mvnw");
        Path properties = root.resolve(".mvn/wrapper/maven-wrapper.properties");
        if (!Files.isRegularFile(wrapper, LinkOption.NOFOLLOW_LINKS)) {
            return new Result(Status.ERROR, "MAVEN_WRAPPER", "diag.wrapperMissing", "mvnw");
        }
        if (isPosix() && !Files.isExecutable(wrapper)) {
            return new Result(Status.ERROR, "MAVEN_WRAPPER", "diag.wrapperNotExecutable", "mvnw");
        }
        if (!Files.isRegularFile(properties, LinkOption.NOFOLLOW_LINKS)) {
            return new Result(Status.WARNING, "MAVEN_WRAPPER", "diag.wrapperPropertiesMissing", properties.toString());
        }
        return new Result(Status.PASS, "MAVEN_WRAPPER", "diag.wrapperOk", "mvnw");
    }

    private static Result scriptPermissions(Path root) {
        List<String> broken = new ArrayList<>();
        for (String relative : List.of("scripts/bootstrap-env.sh", "scripts/rotate-jwt-keys.sh", "scripts/package-project.sh")) {
            Path script = root.resolve(relative);
            if (Files.isRegularFile(script) && isPosix() && !Files.isExecutable(script)) broken.add(relative);
        }
        if (broken.isEmpty()) return new Result(Status.PASS, "SCRIPTS", "diag.scriptsOk", "");
        return new Result(Status.ERROR, "SCRIPTS", "diag.scriptsNotExecutable", String.join(", ", broken));
    }

    private static Result envFile(Path root, String manifest) {
        Path env = root.resolve(".env");
        Path example = root.resolve(".env.example");
        if (!Files.isRegularFile(env, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(example, LinkOption.NOFOLLOW_LINKS)) {
                return new Result(Status.WARNING, "ENV", "diag.envExampleMissing", ".env.example");
            }
            return new Result(Status.WARNING, "ENV", "diag.envMissing", "./scripts/bootstrap-env.sh");
        }
        if (isPosix()) {
            try {
                Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(env);
                if (permissions.contains(PosixFilePermission.GROUP_READ)
                        || permissions.contains(PosixFilePermission.OTHERS_READ)
                        || permissions.contains(PosixFilePermission.GROUP_WRITE)
                        || permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
                    return new Result(Status.WARNING, "ENV", "diag.envPermissions", "chmod 600 .env");
                }
            } catch (IOException ex) {
                return new Result(Status.WARNING, "ENV", "diag.envPermissionsUnknown", ex.getMessage());
            }
        }
        String current = envValue(env, "JWT_CURRENT_SECRET");
        if (current.isBlank() || current.equals("GERADO_PELO_SCRIPT")) {
            return new Result(Status.ERROR, "ENV", "diag.jwtSecretMissing", "JWT_CURRENT_SECRET");
        }
        try {
            if (java.util.Base64.getDecoder().decode(current).length < 64) {
                return new Result(Status.ERROR, "ENV", "diag.jwtSecretShort", "JWT_CURRENT_SECRET");
            }
        } catch (IllegalArgumentException ex) {
            return new Result(Status.ERROR, "ENV", "diag.jwtSecretInvalid", "JWT_CURRENT_SECRET");
        }
        return new Result(Status.PASS, "ENV", "diag.envOk", ".env");
    }

    private static Result manifestConsistency(Path root, String manifest) {
        String database = manifestValue(manifest, "database");
        String docker = manifestValue(manifest, "docker");
        String redis = manifestValue(manifest, "redis");
        List<String> problems = new ArrayList<>();
        if ("postgres".equals(database) && !Files.isRegularFile(root.resolve("src/main/resources/application.yml"))) {
            problems.add("application.yml");
        }
        if ("true".equals(docker) && !Files.isRegularFile(root.resolve("compose.yaml"))) problems.add("compose.yaml");
        if (!"true".equals(docker) && Files.exists(root.resolve("compose.yaml"))) problems.add("compose.yaml inesperado");
        if ("true".equals(redis)) {
            try {
                if (!Files.readString(root.resolve("src/main/resources/application.yml")).contains("    redis:")) {
                    problems.add("Redis no application.yml");
                }
            } catch (IOException ex) {
                problems.add("application.yml ilegível");
            }
        }
        if (problems.isEmpty()) return new Result(Status.PASS, "MANIFEST", "diag.manifestOk", "");
        return new Result(Status.ERROR, "MANIFEST", "diag.manifestInconsistent", String.join(", ", problems));
    }

    private static Result profile(Path root, String manifest) {
        String profile = manifestValue(manifest, "securityProfile");
        if ("development".equals(profile)) {
            return new Result(Status.WARNING, "SECURITY_PROFILE", "diag.profileDevelopment", profile);
        }
        if ("strict".equals(profile) && "h2".equals(manifestValue(manifest, "database"))) {
            return new Result(Status.WARNING, "SECURITY_PROFILE", "diag.profileStrictH2", profile);
        }
        return new Result(Status.PASS, "SECURITY_PROFILE", "diag.profileOk", profile);
    }

    private static Result docker(Path root, String manifest) {
        boolean required = "true".equals(manifestValue(manifest, "docker"));
        boolean dockerCli = commandPath("docker") != null && !commandPath("docker").isBlank();
        if (!dockerCli) {
            return new Result(required ? Status.ERROR : Status.INFO, "DOCKER", "diag.dockerMissing", "docker");
        }
        String version = firstLine(stripAnsi(run(List.of("docker", "--version"))));
        if (!required) return new Result(Status.PASS, "DOCKER", "diag.dockerCli", version);
        ProcessResult info = runResult(List.of("docker", "info"));
        if (info.exitCode() != 0 || info.timedOut() || info.output().isBlank()) {
            return new Result(Status.ERROR, "DOCKER", "diag.dockerDaemonDown",
                    version + (info.output().isBlank() ? "" : "; " + firstLine(info.output())));
        }
        return new Result(Status.PASS, "DOCKER", "diag.dockerOk", version);
    }

    private static Result redis(Path root, String manifest) {
        boolean required = "true".equals(manifestValue(manifest, "redis"));
        if (!required) return new Result(Status.INFO, "REDIS", "diag.redisNotRequired", "");
        String host = envValue(root.resolve(".env"), "REDIS_HOST");
        if (host.isBlank()) host = System.getenv().getOrDefault("REDIS_HOST", "127.0.0.1");
        int port = toInt(envValue(root.resolve(".env"), "REDIS_PORT"), 6379);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 700);
            return new Result(Status.PASS, "REDIS", "diag.redisOk", host + ":" + port);
        } catch (IOException ex) {
            boolean docker = "true".equals(manifestValue(manifest, "docker"));
            return new Result(Status.ERROR, "REDIS",
                    docker ? "diag.redisUnavailable" : "diag.redisUnavailableExternal", host + ":" + port);
        }
    }

    private static Result database(Path root, String manifest) {
        if (!"postgres".equals(manifestValue(manifest, "database"))) {
            return new Result(Status.INFO, "DATABASE", "diag.databaseNotRequired", manifestValue(manifest, "database"));
        }
        String host = envValue(root.resolve(".env"), "DATABASE_HOST");
        if (host.isBlank()) host = System.getenv().getOrDefault("DATABASE_HOST", "127.0.0.1");
        int port = toInt(envValue(root.resolve(".env"), "DATABASE_PORT"), 5432);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 700);
            return new Result(Status.PASS, "DATABASE", "diag.databaseOk", host + ":" + port);
        } catch (IOException ex) {
            return new Result(Status.ERROR, "DATABASE", "diag.databaseUnavailable", host + ":" + port);
        }
    }

    private static Result portAvailability(Path root) {
        int port = toInt(envValue(root.resolve(".env"), "PORT"), 8080);
        try (ServerSocket ignored = new ServerSocket(port, 1, java.net.InetAddress.getLoopbackAddress())) {
            return new Result(Status.PASS, "PORT", "diag.portFree", Integer.toString(port));
        } catch (IOException ex) {
            return new Result(Status.WARNING, "PORT", "diag.portBusy", Integer.toString(port));
        }
    }

    private static Result tool(String code, String key, String command, String argument, String label) {
        if (commandPath(command).isBlank()) return new Result(Status.WARNING, code, key, "indisponível");
        String output = stripAnsi(run(List.of(command, argument)));
        String detail = output.lines().findFirst().orElse(label);
        return new Result(output.isBlank() ? Status.WARNING : Status.PASS, code, key, detail);
    }

    private static Result initializr() {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://start.spring.io/metadata/client"))
                    .timeout(Duration.ofSeconds(6)).header("Accept", "application/vnd.initializr.v2.3+json")
                    .HEAD().build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return new Result(status / 100 == 2 ? Status.PASS : Status.WARNING, "INITIALIZR",
                    "diag.initializr", "HTTP " + status);
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            return new Result(Status.WARNING, "INITIALIZR", "diag.initializr", "offline");
        }
    }

    private static String manifestValue(String text, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                "\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"|"
                        + "\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*(true|false)").matcher(text);
        if (!matcher.find()) return "";
        return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
    }

    private static String envValue(Path envFile, String key) {
        if (!Files.isRegularFile(envFile)) return "";
        try {
            for (String line : Files.readAllLines(envFile, StandardCharsets.UTF_8)) {
                if (line.startsWith(key + "=")) return line.substring(key.length() + 1).strip();
            }
        } catch (IOException ignored) { }
        return "";
    }

    private static String read(Path file) {
        try { return Files.readString(file, StandardCharsets.UTF_8); }
        catch (IOException ex) { return ""; }
    }

    private record ProcessResult(String output, int exitCode, boolean timedOut) {}

    private static ProcessResult runResult(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            java.util.concurrent.CompletableFuture<String> output = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try (var stream = process.getInputStream()) {
                    return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException ex) {
                    return "";
                }
            });
            if (!process.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
                return new ProcessResult(output.get(1, java.util.concurrent.TimeUnit.SECONDS).strip(), -1, true);
            }
            return new ProcessResult(output.get(1, java.util.concurrent.TimeUnit.SECONDS).strip(),
                    process.exitValue(), false);
        } catch (Exception ex) {
            return new ProcessResult("", -1, false);
        }
    }

    private static String run(List<String> command) {
        return runResult(command).output();
    }

    private static String commandPath(String command) {
        String lookup = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "where" : "which";
        return firstLine(run(List.of(lookup, command)));
    }

    private static String stripAnsi(String value) {
        return value == null ? "" : value.replaceAll("\u001B\\[[;\\d]*m", "");
    }

    private static String firstLine(String text) { return text == null ? "" : text.lines().findFirst().orElse(""); }

    private static int parseMajor(String version) {
        String major = version.split("\\.")[0];
        return toInt(major, 0);
    }

    private static int parseToolMajor(String version) {
        if (version == null || version.isBlank()) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?:javac\\s+)?(\\d+)(?:\\.\\d+)*").matcher(version.strip());
        return matcher.matches() ? toInt(matcher.group(1), 0) : 0;
    }

    private static int toInt(String value, int fallback) {
        try { return Integer.parseInt(value.strip()); } catch (Exception ignored) { return fallback; }
    }

    private static boolean isPosix() {
        return !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
