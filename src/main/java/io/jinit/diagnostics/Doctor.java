package io.jinit.diagnostics;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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

        ProcessResult javac = runResult(List.of("javac", "-version"));
        String javacVersion = firstLine(stripAnsi(javac.output()));
        int compilerMajor = javac.exitCode() == 0 && !javac.timedOut() ? parseToolMajor(javacVersion) : 0;

        Path root = project.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            results.addAll(javaCompilerChecks(compilerMajor, javacVersion, 0));
            results.add(new Result(Status.CRITICAL, "PROJECT_DIR", "diag.projectMissing", root.toString()));
            return results;
        }

        Path manifest = root.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) {
            results.addAll(javaCompilerChecks(compilerMajor, javacVersion, 0));
            results.add(new Result(Status.INFO, "PROJECT", "diag.noProject", root.toString()));
            results.add(initializr());
            return results;
        }

        String content = read(manifest);
        int targetJava = toInt(manifestValue(content, "javaVersion"), 0);
        results.addAll(javaCompilerChecks(compilerMajor, javacVersion, targetJava));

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

    static List<Result> javaCompilerChecks(int compilerMajor, String compilerVersion, int targetJava) {
        List<Result> checks = new ArrayList<>();
        boolean compilerAvailable = compilerMajor > 0;
        String displayedVersion = compilerVersion == null || compilerVersion.isBlank()
                ? "não encontrado" : compilerVersion;
        checks.add(new Result(compilerAvailable ? Status.PASS : Status.WARNING, "JAVAC",
                compilerAvailable ? "diag.javac" : "diag.javacMissing", displayedVersion));

        if (targetJava > 0) {
            if (!compilerAvailable) {
                checks.add(new Result(Status.ERROR, "JAVA_TARGET", "diag.javaTargetCompilerMissing",
                        Integer.toString(targetJava)));
            } else if (compilerMajor < targetJava) {
                checks.add(new Result(Status.ERROR, "JAVA_TARGET", "diag.javaTargetTooNew",
                        "project=" + targetJava + ", compiler=" + compilerMajor));
            } else {
                checks.add(new Result(Status.PASS, "JAVA_TARGET", "diag.javaTargetCompatible",
                        "project=" + targetJava + ", compiler=" + compilerMajor));
            }
        }
        return checks;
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
        String configFile = "true".equals(docker) ? "application.yml" : "application.properties";
        Path managedConfig = root.resolve("src/main/resources").resolve(configFile);
        if (!Files.isRegularFile(managedConfig)) problems.add(configFile);
        if ("true".equals(docker) && !Files.isRegularFile(root.resolve("compose.yaml"))) problems.add("compose.yaml");
        if (!"true".equals(docker) && Files.exists(root.resolve("compose.yaml"))) problems.add("compose.yaml inesperado");
        if ("true".equals(redis)) {
            try {
                String configText = Files.readString(managedConfig);
                boolean redisPresent = "true".equals(docker)
                        ? configText.contains("    redis:")
                        : configText.contains("spring.data.redis.host=");
                if (!redisPresent) problems.add("Redis ausente em " + configFile);
            } catch (IOException ex) {
                problems.add(configFile + " ilegível");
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
        ProcessResult versionResult = runResult(List.of("docker", "--version"));
        String version = firstLine(stripAnsi(versionResult.output()));
        if (versionResult.exitCode() != 0 || versionResult.timedOut() || version.isBlank()) {
            return new Result(required ? Status.ERROR : Status.WARNING, "DOCKER", "diag.dockerMissing", "docker");
        }
        if (!required) return new Result(Status.PASS, "DOCKER", "diag.dockerCli", version);
        ProcessResult info = runResult(List.of("docker", "info"));
        if (info.exitCode() != 0 || info.timedOut() || info.output().isBlank()) {
            return new Result(Status.ERROR, "DOCKER", "diag.dockerDaemonDown",
                    version + (info.output().isBlank() ? "" : "; " + firstLine(info.output())));
        }
        ProcessResult compose = runResult(List.of("docker", "compose", "version"));
        if (compose.exitCode() != 0 || compose.timedOut() || compose.output().isBlank()) {
            return new Result(Status.ERROR, "DOCKER", "diag.dockerComposeDown",
                    firstLine(stripAnsi(compose.output())));
        }
        return new Result(Status.PASS, "DOCKER", "diag.dockerOk",
                version + "; " + firstLine(stripAnsi(compose.output())));
    }

    private static Result redis(Path root, String manifest) {
        return redis(root, manifest, key -> System.getenv(key));
    }

    /**
     * Redis readiness check. The project is untrusted input: host/port may be
     * read from its .env, but credentials are taken only from the process
     * environment and are never sent merely because a project .env defines
     * them. Passwords are never placed in argv, logs, results, or messages.
     */
    static Result redis(Path root, String manifest, java.util.function.Function<String, String> envLookup) {
        boolean required = "true".equals(manifestValue(manifest, "redis"));
        if (!required) return new Result(Status.INFO, "REDIS", "diag.redisNotRequired", "");
        Path env = root.resolve(".env");
        String host = setting(env, "REDIS_HOST", "127.0.0.1");
        int port = toInt(setting(env, "REDIS_PORT", "6379"), 6379);
        String username = envLookup.apply("REDIS_USERNAME");
        String password = envLookup.apply("REDIS_PASSWORD");
        username = username == null ? "" : username;
        password = password == null ? "" : password;
        boolean authenticated = !password.isBlank();
        boolean projectDefinesPassword = !envValue(env, "REDIS_PASSWORD").isBlank();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1_500);
            socket.setSoTimeout(1_500);
            if (authenticated) {
                String[] auth = username.isBlank()
                        ? new String[] {"AUTH", password}
                        : new String[] {"AUTH", username, password};
                sendRedisCommand(socket, auth);
                String authResponse = readRedisLine(socket.getInputStream());
                if (!authResponse.startsWith("+OK")) throw new RedisAuthException();
            }
            sendRedisCommand(socket, "PING");
            String response = readRedisLine(socket.getInputStream());
            if (!"+PONG".equals(response)) throw new IOException("Redis não respondeu PONG.");
            if (!authenticated && projectDefinesPassword) {
                return new Result(Status.WARNING, "REDIS", "diag.redisAuthSkipped", host + ":" + port);
            }
            return new Result(Status.PASS, "REDIS", "diag.redisPong", host + ":" + port);
        } catch (RedisAuthException ex) {
            return new Result(Status.ERROR, "REDIS", "diag.redisAuthFailed", host + ":" + port);
        } catch (IOException ex) {
            boolean docker = "true".equals(manifestValue(manifest, "docker"));
            return new Result(Status.ERROR, "REDIS",
                    docker ? "diag.redisUnavailable" : "diag.redisUnavailableExternal", host + ":" + port);
        }
    }

    private static final class RedisAuthException extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;
    }

    private static void sendRedisCommand(Socket socket, String... arguments) throws IOException {
        StringBuilder command = new StringBuilder("*").append(arguments.length).append("\r\n");
        for (String argument : arguments) {
            byte[] value = argument.getBytes(StandardCharsets.UTF_8);
            command.append("$").append(value.length).append("\r\n")
                    .append(argument).append("\r\n");
        }
        OutputStream output = socket.getOutputStream();
        output.write(command.toString().getBytes(StandardCharsets.UTF_8));
        output.flush();
    }

    private static String readRedisLine(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();
        int previous = -1;
        while (line.size() < 4_096) {
            int current = input.read();
            if (current < 0) throw new IOException("Ligação Redis encerrada.");
            if (previous == '\r' && current == '\n') {
                byte[] bytes = line.toByteArray();
                return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.UTF_8);
            }
            line.write(current);
            previous = current;
        }
        throw new IOException("Resposta Redis excedeu o limite.");
    }

    private static String setting(Path envFile, String key, String fallback) {
        String value = envValue(envFile, key);
        if (!value.isBlank()) return value;
        if (envDefines(envFile, key)) return "";
        value = System.getenv().getOrDefault(key, "");
        return value.isBlank() ? fallback : value;
    }

    private static boolean envDefines(Path envFile, String key) {
        if (!Files.isRegularFile(envFile)) return false;
        try {
            for (String line : Files.readAllLines(envFile, StandardCharsets.UTF_8)) {
                if (line.startsWith(key + "=")) return true;
            }
        } catch (IOException ignored) { }
        return false;
    }

    /** TCP handshake only: this does not validate PostgreSQL credentials or database permissions. */
    public static List<Result> checkServiceReadiness(Path project) {
        Path root = project.toAbsolutePath().normalize();
        Path manifestFile = root.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
            return List.of(new Result(Status.ERROR, "PROJECT", "diag.noProject", root.toString()));
        }
        String content = read(manifestFile);
        return List.of(redis(root, content), database(root, content));
    }

    private static Result database(Path root, String manifest) {
        String database = manifestValue(manifest, "database");
        if (!List.of("postgres", "mysql").contains(database)) {
            return new Result(Status.INFO, "DATABASE", "diag.databaseNotRequired", database);
        }
        int defaultPort = database.equals("mysql") ? 3306 : 5432;
        String jdbcUrl = setting(root.resolve(".env"), "DATABASE_URL",
                System.getenv().getOrDefault("DATABASE_URL", ""));
        String urlHost = "";
        int urlPort = defaultPort;
        if (!jdbcUrl.isBlank()) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("^jdbc:(?:postgresql|mysql)://([^/:?]+)(?::(\\d+))?.*$")
                    .matcher(jdbcUrl.strip());
            if (matcher.matches()) {
                urlHost = matcher.group(1);
                if (matcher.group(2) != null) urlPort = toInt(matcher.group(2), defaultPort);
            }
        }
        String host = setting(root.resolve(".env"), "DATABASE_HOST",
                System.getenv().getOrDefault("DATABASE_HOST", urlHost.isBlank() ? "127.0.0.1" : urlHost));
        int port = toInt(setting(root.resolve(".env"), "DATABASE_PORT",
                System.getenv().getOrDefault("DATABASE_PORT", Integer.toString(urlPort))), urlPort);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 700);
            return new Result(Status.PASS, "DATABASE", "diag.databasePortReachable", host + ":" + port);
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
        ProcessResult result = runResult(List.of(command, argument));
        String output = stripAnsi(result.output());
        String detail = output.lines().findFirst().orElse(label);
        boolean successful = result.exitCode() == 0 && !result.timedOut() && !output.isBlank();
        return new Result(successful ? Status.PASS : Status.WARNING, code, key, detail);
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
                if (line.startsWith(key + "=")) {
                    String value = line.substring(key.length() + 1).strip();
                    if (value.length() >= 2
                            && ((value.startsWith("\"") && value.endsWith("\""))
                            || (value.startsWith("'") && value.endsWith("'")))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    return value;
                }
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
        io.jinit.toolchain.ProcessRunner.Result result = io.jinit.toolchain.ProcessRunner.run(
                command, java.time.Duration.ofSeconds(8), 256 * 1024);
        String output = (result.stdout() + result.stderr()).strip();
        boolean timedOut = result.status() == io.jinit.toolchain.ProcessRunner.Status.TIMEOUT;
        int exitCode = result.status() == io.jinit.toolchain.ProcessRunner.Status.SUCCESS
                || result.status() == io.jinit.toolchain.ProcessRunner.Status.NON_ZERO_EXIT
                ? result.exitCode() : -1;
        return new ProcessResult(output, exitCode, timedOut);
    }

    private static String run(List<String> command) {
        return runResult(command).output();
    }

    private static String commandPath(String command) {
        String lookup = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "where" : "which";
        ProcessResult result = runResult(List.of(lookup, command));
        return result.exitCode() == 0 && !result.timedOut() ? firstLine(result.output()) : "";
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
