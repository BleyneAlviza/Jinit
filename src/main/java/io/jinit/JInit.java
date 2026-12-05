package io.jinit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * jinit - secure-by-default Spring Boot project initializer.
 * The generator itself uses only the Java 21 standard library.
 */
public final class JInit {
    private static final String VERSION = "0.2.0-rc1";
    private static final String INITIALIZR = "https://start.spring.io/starter.zip";
    private static final int MAX_DOWNLOAD_BYTES = 50 * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 5 * 1024 * 1024;
    private static final long MAX_EXTRACTED_BYTES = 250L * 1024 * 1024;
    private static final long MAX_ENTRY_BYTES = 50L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 10_000;
    private static final Set<String> VALUE_OPTIONS = Set.of(
            "--name", "--package", "--java", "--architecture", "--db", "--rate-limit",
            "--output", "--security-profile", "--rate-limit-max", "--rate-limit-window",
            "--rate-limit-ban-duration", "--rate-limit-fail-mode", "--bcrypt-strength");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private JInit() {}

    public static void main(String[] args) {
        try {
            if (args.length == 0 || isHelp(args[0])) {
                printHelp();
                return;
            }
            switch (args[0]) {
                case "--version", "-v", "version" -> System.out.println("jinit " + VERSION);
                case "create", "init" -> create(parseOptions(args));
                case "doctor", "verify" -> {
                    if (args.length > 2) throw new IllegalArgumentException("Uso: jinit " + args[0] + " [pasta]");
                    doctor(args.length > 1 ? Path.of(args[1]) : Path.of("."));
                }
                case "self-test" -> selfTest();
                default -> {
                    System.err.println("Comando desconhecido: " + args[0]);
                    printHelp();
                    System.exit(2);
                }
            }
        } catch (Exception e) {
            System.err.println("\n[jinit] ERRO: " + safeMessage(e));
            System.err.println("Consulte README.md e docs/AUDIT_REPORT.md.");
            System.exit(1);
        }
    }

    private static void create(Map<String, String> options) throws Exception {
        // Reject invalid non-interactive options locally before depending on network access.
        if (options.containsKey("--non-interactive")) validateNonInteractiveOptions(options);
        System.out.println("[Initializr] A consultar as opções de geração disponíveis...");
        InitializrMetadata metadata = fetchInitializrMetadata();
        Config config = options.containsKey("--non-interactive")
                ? configFromOptions(options, metadata.defaultJavaVersion())
                : interactiveConfig(options, metadata);
        validate(config);
        validateInitializrMetadata(config, dependenciesFor(config), metadata);

        Path output = config.output().toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path target = output.resolve(config.name()).normalize();
        if (!target.startsWith(output) || target.equals(output)) {
            throw new IllegalArgumentException("O caminho de saída é inválido.");
        }
        boolean targetExisted = Files.exists(target);
        if (targetExisted) {
            if (Files.isSymbolicLink(target) || !Files.isDirectory(target)) {
                throw new IllegalStateException("O destino existe e não é uma pasta normal: " + target);
            }
            try (var entries = Files.list(target)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalStateException("A pasta já existe e não está vazia: " + target);
                }
            }
        }

        Path staging = Files.createTempDirectory(output, ".jinit-" + config.name() + "-");
        try {
            List<String> dependencies = dependenciesFor(config);
            System.out.println("\n[1/4] A pedir o projecto ao Spring Initializr...");
            byte[] archive = downloadInitializr(config, dependencies, metadata);
            System.out.println("[2/4] A extrair o projecto Maven...");
            extractZipSafely(archive, staging);
            System.out.println("[3/4] A aplicar a base de arquitectura e segurança...");
            applySecureBaseline(config, staging, dependencies);
            System.out.println("[4/4] A validar os ficheiros gerados...");
            doctor(staging);

            // The destination only becomes visible after generation and structural verification succeed.
            if (targetExisted) Files.delete(target); // only an empty directory was accepted above
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(staging, target);
            }
        } catch (Exception ex) {
            try { deleteTree(staging); } catch (IOException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }

        System.out.println("\nProjecto criado: " + target);
        System.out.println("\nPróximos passos:");
        System.out.println("  cd " + config.name());
        System.out.println("  ./scripts/bootstrap-env.sh");
        if (config.rateLimit() || config.database().equals("postgres")) System.out.println("  docker compose up -d");
        System.out.println("  set -a && . ./.env && set +a");
        System.out.println("  ./mvnw verify");
        System.out.println("  ./mvnw spring-boot:run");
        System.out.println("\nNota: a geração requer internet para contactar start.spring.io e, depois, o Maven Central.");
    }

    private static Config interactiveConfig(Map<String, String> options, InitializrMetadata metadata) {
        Scanner scanner = new Scanner(System.in);
        System.out.println("\n jinit — Secure Spring Boot Project Initializer");
        System.out.println(" Responde às perguntas para preparar o teu projecto.\n");

        String name = ask(scanner, options, "--name", "Nome do projecto", "secure-api");
        String packageName = ask(scanner, options, "--package", "Package Java", "ao.tech360." + slug(name).replace('-', '_'));
        System.out.println("Versões Java disponíveis: " + String.join(", ", metadata.javaVersions().stream().sorted(java.util.Comparator.comparingInt(Integer::parseInt)).toList()));
        String javaVersion = ask(scanner, options, "--java", "Versão Java", metadata.defaultJavaVersion());
        String architecture = askChoice(scanner, options, "--architecture", "Arquitectura", "layered", List.of("layered"));
        String database = askChoice(scanner, options, "--db", "Base de dados", "postgres", List.of("postgres", "none"));
        String profile = askChoice(scanner, options, "--security-profile", "Perfil de segurança", "standard",
                List.of("development", "standard", "strict", "custom"));
        ProfileDefaults defaults = profileDefaults(profile);
        String rateLimit = ask(scanner, options, "--rate-limit", "Rate limiting + bloqueio temporário de IP (yes/no)", "yes").toLowerCase(Locale.ROOT);
        boolean rateLimitEnabled = parseBoolean(rateLimit, "--rate-limit");
        int maxRequests = parsePositiveInt(ask(scanner, options, "--rate-limit-max", "Pedidos por janela", Long.toString(defaults.maxRequests())), "--rate-limit-max");
        Duration window = parseDuration(ask(scanner, options, "--rate-limit-window", "Janela (ex.: 1m, 30s)", defaults.window().toString()), "--rate-limit-window");
        Duration banDuration = parseDuration(ask(scanner, options, "--rate-limit-ban-duration", "Bloqueio (ex.: 15m)", defaults.banDuration().toString()), "--rate-limit-ban-duration");
        String failMode = askChoice(scanner, options, "--rate-limit-fail-mode", "Falha do Redis", "fail-closed", List.of("fail-closed", "fail-open"));
        int bcryptStrength = parsePositiveInt(ask(scanner, options, "--bcrypt-strength", "BCrypt strength (10-14)", "12"), "--bcrypt-strength");
        String output = ask(scanner, options, "--output", "Pasta de destino", ".");
        return new Config(name, packageName, javaVersion, architecture, database, profile,
                rateLimitEnabled, maxRequests, window, banDuration, failMode.equals("fail-open"), bcryptStrength, Path.of(output));
    }

    private static void validateNonInteractiveOptions(Map<String, String> options) {
        Config preflight = configFromOptions(options, options.getOrDefault("--java", "21"));
        validate(preflight);
    }

    private static Config configFromOptions(Map<String, String> options, String defaultJavaVersion) {
        String profile = options.getOrDefault("--security-profile", "standard").toLowerCase(Locale.ROOT);
        ProfileDefaults defaults = profileDefaults(profile);
        return new Config(
                options.getOrDefault("--name", "secure-api"),
                options.getOrDefault("--package", "ao.tech360.secureapi"),
                options.getOrDefault("--java", defaultJavaVersion),
                options.getOrDefault("--architecture", "layered").toLowerCase(Locale.ROOT),
                options.getOrDefault("--db", "postgres").toLowerCase(Locale.ROOT),
                profile,
                parseBoolean(options.getOrDefault("--rate-limit", "true"), "--rate-limit"),
                parsePositiveInt(options.getOrDefault("--rate-limit-max", Long.toString(defaults.maxRequests())), "--rate-limit-max"),
                parseDuration(options.getOrDefault("--rate-limit-window", defaults.window().toString()), "--rate-limit-window"),
                parseDuration(options.getOrDefault("--rate-limit-ban-duration", defaults.banDuration().toString()), "--rate-limit-ban-duration"),
                parseFailOpen(options.getOrDefault("--rate-limit-fail-mode", "fail-closed")),
                parsePositiveInt(options.getOrDefault("--bcrypt-strength", "12"), "--bcrypt-strength"),
                Path.of(options.getOrDefault("--output", ".")));
    }

    private static ProfileDefaults profileDefaults(String profile) {
        return switch (profile.toLowerCase(Locale.ROOT)) {
            case "development" -> new ProfileDefaults(300, Duration.ofMinutes(1), Duration.ofMinutes(5));
            case "standard", "custom" -> new ProfileDefaults(120, Duration.ofMinutes(1), Duration.ofMinutes(15));
            case "strict" -> new ProfileDefaults(60, Duration.ofMinutes(1), Duration.ofMinutes(30));
            default -> throw new IllegalArgumentException("Perfil de segurança inválido: " + profile);
        };
    }

    private static String ask(Scanner scanner, Map<String, String> options, String flag, String label, String fallback) {
        if (options.containsKey(flag)) return options.get(flag);
        System.out.print(label + " [" + fallback + "]: ");
        String value = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
        return value.isEmpty() ? fallback : value;
    }

    private static String askChoice(Scanner scanner, Map<String, String> options, String flag,
                                    String label, String fallback, List<String> choices) {
        String value = ask(scanner, options, flag, label + " " + choices, fallback).toLowerCase(Locale.ROOT);
        if (!choices.contains(value)) throw new IllegalArgumentException("Opção inválida para " + label + ": " + value);
        return value;
    }

    private static boolean parseBoolean(String value, String option) {
        if (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("yes") || value.equalsIgnoreCase("on") || value.equals("1")) return true;
        if (value.equalsIgnoreCase("false") || value.equalsIgnoreCase("no") || value.equalsIgnoreCase("off") || value.equals("0")) return false;
        throw new IllegalArgumentException(option + " aceita true/false, yes/no, on/off ou 1/0.");
    }

    private static boolean parseFailOpen(String value) {
        if (value.equalsIgnoreCase("fail-open")) return true;
        if (value.equalsIgnoreCase("fail-closed")) return false;
        throw new IllegalArgumentException("--rate-limit-fail-mode aceita apenas fail-open ou fail-closed.");
    }

    private static int parsePositiveInt(String value, String option) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(option + " deve ser um número inteiro positivo.");
        }
    }

    private static Duration parseDuration(String value, String option) {
        try {
            Duration duration;
            if (value.matches("[1-9][0-9]*ms")) duration = Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2)));
            else if (value.matches("[1-9][0-9]*[smhd]")) {
                long amount = Long.parseLong(value.substring(0, value.length() - 1));
                duration = switch (value.charAt(value.length() - 1)) {
                    case 's' -> Duration.ofSeconds(amount);
                    case 'm' -> Duration.ofMinutes(amount);
                    case 'h' -> Duration.ofHours(amount);
                    case 'd' -> Duration.ofDays(amount);
                    default -> throw new IllegalArgumentException("Unidade inválida");
                };
            } else duration = Duration.parse(value);
            if (duration.isNegative() || duration.isZero() || duration.toMillis() < 1) throw new IllegalArgumentException();
            return duration;
        } catch (Exception ex) {
            throw new IllegalArgumentException(option + " deve ser uma duração positiva (ex.: 500ms, 30s, 5m ou PT5M).");
        }
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            String key = args[i];
            if (!key.startsWith("--")) throw new IllegalArgumentException("Argumento inesperado: " + key);
            if (!key.equals("--non-interactive") && !VALUE_OPTIONS.contains(key)) {
                throw new IllegalArgumentException("Opção desconhecida: " + key);
            }
            if (result.containsKey(key)) throw new IllegalArgumentException("Opção repetida: " + key);
            if (key.equals("--non-interactive")) {
                result.put(key, "true");
            } else {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException("Falta o valor de " + key);
                }
                result.put(key, args[++i]);
            }
        }
        return result;
    }

    private static void validate(Config c) {
        if (!c.name().matches("[a-zA-Z0-9][a-zA-Z0-9._-]{1,49}")) {
            throw new IllegalArgumentException("Nome inválido. Usa 2-50 letras, números, ponto, hífen ou underscore.");
        }
        if (!c.packageName().matches("[a-zA-Z_$][a-zA-Z0-9_$]*(\\.[a-zA-Z_$][a-zA-Z0-9_$]*)+")) {
            throw new IllegalArgumentException("Package Java inválido. Exemplo: ao.empresa.api");
        }
        for (String part : c.packageName().split("\\.")) {
            if (!SourceVersion.isIdentifier(part) || SourceVersion.isKeyword(part)) {
                throw new IllegalArgumentException("Package Java contém palavra reservada ou identificador inválido: " + part);
            }
        }
        try {
            int requestedJava = Integer.parseInt(c.javaVersion());
            if (requestedJava < 17 || requestedJava > 99) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("--java deve ser uma versão numérica igual ou superior a 17; a disponibilidade será validada no Spring Initializr.");
        }
        if (!c.architecture().equals("layered")) {
            throw new IllegalArgumentException("Este MVP implementa arquitectura layered. Hexagonal e Clean ficam para versões futuras.");
        }
        if (!List.of("postgres", "none").contains(c.database())) {
            throw new IllegalArgumentException("Base de dados suportada neste MVP: postgres ou none.");
        }
        profileDefaults(c.securityProfile());
        if (c.rateLimitMaxRequests() < 1 || c.rateLimitMaxRequests() > 1_000_000) {
            throw new IllegalArgumentException("--rate-limit-max deve estar entre 1 e 1000000.");
        }
        if (c.rateLimitWindow() == null || c.rateLimitWindow().toMillis() < 1 || c.rateLimitWindow().compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("A janela do rate limit deve estar entre 1 ms e 1 dia.");
        }
        if (c.rateLimitBanDuration() == null || c.rateLimitBanDuration().toMillis() < 1 || c.rateLimitBanDuration().compareTo(Duration.ofDays(30)) > 0) {
            throw new IllegalArgumentException("O bloqueio deve estar entre 1 ms e 30 dias.");
        }
        if (c.rateLimit() && c.securityProfile().equals("strict") && c.rateLimitFailOpen()) {
            throw new IllegalArgumentException("O perfil strict não permite fail-open para o Redis.");
        }
        if (c.bcryptStrength() < 10 || c.bcryptStrength() > 14) {
            throw new IllegalArgumentException("BCrypt strength deve estar entre 10 e 14 para este starter.");
        }
        if (c.output().toString().isBlank()) throw new IllegalArgumentException("Pasta de destino inválida.");
    }

    private static List<String> dependenciesFor(Config c) {
        List<String> dependencies = new ArrayList<>(List.of("web", "validation", "security", "actuator", "oauth2-resource-server"));
        if (c.rateLimit()) dependencies.add("data-redis");
        if (c.database().equals("postgres")) {
            dependencies.add("data-jpa");
            dependencies.add("postgresql");
        }
        return dependencies;
    }

    private record InitializrMetadata(Set<String> javaVersions, Set<String> dependencyIds, String defaultJavaVersion) {}

    private static InitializrMetadata fetchInitializrMetadata() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://start.spring.io/"))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "jinit/" + VERSION)
                .header("Accept", "application/vnd.initializr.v2.3+json")
                .GET().build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            long size = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (size > MAX_METADATA_BYTES) throw new IOException("Os metadados do Spring Initializr excedem 5 MiB.");
            byte[] bytes = readLimited(body, MAX_METADATA_BYTES);
            if (response.statusCode() / 100 != 2) {
                throw new IOException("Não foi possível consultar os metadados do Spring Initializr (HTTP " + response.statusCode() + ").");
            }
            return parseInitializrMetadata(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    private static InitializrMetadata parseInitializrMetadata(String json) throws IOException {
        String javaSection = jsonSection(json, "javaVersion");
        String dependenciesSection = jsonSection(json, "dependencies");
        Set<String> javaVersions = jsonIds(javaSection);
        Set<String> dependencyIds = jsonIds(dependenciesSection);
        if (javaVersions.isEmpty() || dependencyIds.isEmpty()) {
            throw new IOException("Os metadados do Spring Initializr não contêm versões Java ou dependências reconhecíveis.");
        }
        String defaultJava = jsonString(javaSection, "default");
        if (defaultJava == null || !javaVersions.contains(defaultJava)) {
            defaultJava = javaVersions.stream().max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
        }
        return new InitializrMetadata(Set.copyOf(javaVersions), Set.copyOf(dependencyIds), defaultJava);
    }

    private static String jsonSection(String json, String key) throws IOException {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:").matcher(json);
        while (matcher.find()) {
            int start = matcher.end();
            while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
            if (start >= json.length() || (json.charAt(start) != '{' && json.charAt(start) != '[')) continue;
            int objectDepth = 0;
            int arrayDepth = 0;
            boolean inString = false;
            boolean escaped = false;
            for (int i = start; i < json.length(); i++) {
                char ch = json.charAt(i);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (ch == '\\') escaped = true;
                    else if (ch == '"') inString = false;
                    continue;
                }
                if (ch == '"') { inString = true; continue; }
                if (ch == '{') objectDepth++;
                else if (ch == '}') objectDepth--;
                else if (ch == '[') arrayDepth++;
                else if (ch == ']') arrayDepth--;
                if (objectDepth == 0 && arrayDepth == 0) {
                    String section = json.substring(start, i + 1);
                    // The HAL links section also has a "dependencies" key, but it contains
                    // a URL rather than the metadata list. Continue to the actual capability.
                    if (!jsonIds(section).isEmpty()) return section;
                    break;
                }
            }
        }
        throw new IOException("Metadados do Spring Initializr sem o campo " + key + " com IDs reconhecíveis.");
    }

    private static String jsonString(String section, String key) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(section);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static Set<String> jsonIds(String section) {
        Set<String> ids = new LinkedHashSet<>();
        Matcher matcher = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(section);
        while (matcher.find()) ids.add(matcher.group(1));
        return ids;
    }

    private static void validateInitializrMetadata(Config config, List<String> dependencies,
                                                    InitializrMetadata metadata) throws IOException {
        if (!metadata.javaVersions().contains(config.javaVersion())) {
            throw new IOException("Java " + config.javaVersion() + " não está disponível no Spring Initializr. Versões disponíveis: "
                    + String.join(", ", metadata.javaVersions().stream().sorted(java.util.Comparator.comparingInt(Integer::parseInt)).toList()));
        }
        List<String> missingDependencies = dependencies.stream()
                .filter(dependency -> !metadata.dependencyIds().contains(dependency)).toList();
        if (!missingDependencies.isEmpty()) {
            throw new IOException("O Spring Initializr já não disponibiliza estas dependências: " + String.join(", ", missingDependencies));
        }
    }

    private static byte[] downloadInitializr(Config c, List<String> dependencies, InitializrMetadata metadata) throws IOException, InterruptedException {
        String groupId = c.packageName().substring(0, c.packageName().lastIndexOf('.'));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "maven-project");
        params.put("language", "java");
        params.put("packaging", "jar");
        params.put("javaVersion", c.javaVersion());
        params.put("groupId", groupId);
        params.put("artifactId", c.name());
        params.put("name", c.name());
        params.put("packageName", c.packageName());
        params.put("dependencies", String.join(",", dependencies));
        String query = params.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                .reduce((a, b) -> a + "&" + b).orElse("");
        HttpRequest request = HttpRequest.newBuilder(URI.create(INITIALIZR + "?" + query))
                .timeout(Duration.ofSeconds(90))
                .header("User-Agent", "jinit/" + VERSION)
                .header("Accept", "application/zip")
                .GET().build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream bodyStream = response.body()) {
            long contentLength = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (contentLength > MAX_DOWNLOAD_BYTES) throw new IOException("O ZIP do Spring Initializr excede o limite de 50 MiB.");
            byte[] body = readLimited(bodyStream, MAX_DOWNLOAD_BYTES);
            if (response.statusCode() / 100 != 2) {
                String detail = new String(body, StandardCharsets.UTF_8);
                throw new IOException("Spring Initializr respondeu HTTP " + response.statusCode() + ": " + trim(detail, 500));
            }
            if (body.length < 4 || body[0] != 'P' || body[1] != 'K') {
                String detail = new String(body, StandardCharsets.UTF_8);
                throw new IOException("A resposta do Spring Initializr não parece ser um ZIP: " + trim(detail, 500));
            }
            return body;
        }
    }

    private static byte[] readLimited(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        byte[] buffer = new byte[8192];
        int read;
        int total = 0;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) throw new IOException("A resposta excede o limite de " + maxBytes + " bytes.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static void extractZipSafely(byte[] archive, Path target) throws IOException {
        Path normalizedRoot = target.toAbsolutePath().normalize();
        long totalExtracted = 0;
        int entryCount = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) throw new IOException("O ZIP excede o limite de " + MAX_ZIP_ENTRIES + " entradas.");
                String entryName = entry.getName();
                if (entryName == null || entryName.isBlank() || entryName.startsWith("/") || entryName.startsWith("\\")) {
                    throw new IOException("Entrada ZIP inválida: caminho vazio ou absoluto.");
                }
                Path output = normalizedRoot.resolve(entryName).normalize();
                if (!output.startsWith(normalizedRoot) || output.equals(normalizedRoot) && !entry.isDirectory()) {
                    throw new IOException("Entrada ZIP inválida (path traversal): " + entryName);
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                } else {
                    if (entry.getSize() > MAX_ENTRY_BYTES) throw new IOException("Entrada ZIP demasiado grande: " + entryName);
                    Files.createDirectories(output.getParent());
                    long entryBytes = 0;
                    try (var out = Files.newOutputStream(output, java.nio.file.StandardOpenOption.CREATE_NEW,
                            java.nio.file.StandardOpenOption.WRITE)) {
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            entryBytes += read;
                            totalExtracted += read;
                            if (entryBytes > MAX_ENTRY_BYTES) throw new IOException("Entrada ZIP excede 50 MiB: " + entryName);
                            if (totalExtracted > MAX_EXTRACTED_BYTES) throw new IOException("O conteúdo extraído excede 250 MiB.");
                            out.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
    }

    private static void applySecureBaseline(Config c, Path root, List<String> dependencies) throws IOException {
        String pkgPath = c.packageName().replace('.', '/');
        Path javaRoot = root.resolve("src/main/java").resolve(pkgPath);
        Path testRoot = root.resolve("src/test/java").resolve(pkgPath);
        Files.createDirectories(javaRoot.resolve("config/security"));
        Files.createDirectories(javaRoot.resolve("common/exception"));
        Files.createDirectories(javaRoot.resolve("modules/system/dto"));
        Files.createDirectories(testRoot.resolve("config/security"));
        Files.createDirectories(testRoot.resolve("architecture"));

        write(javaRoot.resolve("config/security/SecurityConfig.java"), securityConfig(c.packageName()));
        write(javaRoot.resolve("config/security/JwtProperties.java"), jwtProperties(c.packageName()));
        write(javaRoot.resolve("config/security/JwtKeyRing.java"), jwtKeyRing(c.packageName()));
        write(javaRoot.resolve("config/security/RotatingJwtDecoder.java"), jwtDecoder(c.packageName()));
        write(javaRoot.resolve("config/security/JwtTokenService.java"), jwtTokenService(c.packageName()));
        write(javaRoot.resolve("config/security/RateLimitProperties.java"), rateLimitProperties(c.packageName()));
        if (c.rateLimit()) {
            write(javaRoot.resolve("config/security/RedisRateLimitFilter.java"), rateLimitFilter(c.packageName()));
        } else {
            write(javaRoot.resolve("config/security/RedisRateLimitFilter.java"), disabledRateLimitFilter(c.packageName()));
        }
        write(javaRoot.resolve("common/exception/GlobalExceptionHandler.java"), exceptionHandler(c.packageName()));
        write(javaRoot.resolve("modules/system/PublicController.java"), publicController(c.packageName()));
        write(javaRoot.resolve("modules/system/PrivateController.java"), privateController(c.packageName()));
        write(javaRoot.resolve("modules/system/dto/ExampleRequest.java"), exampleRequest(c.packageName()));
        write(testRoot.resolve("config/security/JwtKeyRotationTest.java"), jwtRotationTest(c.packageName()));
        write(testRoot.resolve("architecture/SecurityBaselineStructureTest.java"), securityStructureTest(c.packageName()));

        write(root.resolve("src/main/resources/application.yml"), applicationYml(c, dependencies));
        write(root.resolve(".env.example"), envExample(c));
        write(root.resolve(".gitignore"), gitignore());
        write(root.resolve("compose.yaml"), compose(c));
        write(root.resolve("scripts/bootstrap-env.sh"), bootstrapEnv(c));
        write(root.resolve("scripts/rotate-jwt-keys.sh"), rotateKeysScript());
        write(root.resolve("AGENTS.md"), agentsInstructions(c));
        write(root.resolve("SECURITY.md"), securityPolicy());
        write(root.resolve("docs/SECURITY-BASELINE.md"), securityDocs(c));
        write(root.resolve("jinit-manifest.json"), manifest(c, dependencies));
        write(root.resolve("README-JINIT.md"), generatedReadme(c));
        makeExecutable(root.resolve("scripts/bootstrap-env.sh"));
        makeExecutable(root.resolve("scripts/rotate-jwt-keys.sh"));
    }

    private static void doctor(Path root) throws IOException {
        Path p = root.toAbsolutePath().normalize();
        List<String> required = List.of(
                "pom.xml", "src/main/resources/application.yml", "AGENTS.md", "SECURITY.md",
                "jinit-manifest.json", "scripts/bootstrap-env.sh", "scripts/rotate-jwt-keys.sh",
                "compose.yaml", "src/main/java", "src/test/java");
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
                for (String expected : List.of("SecurityConfig.java", "JwtKeyRing.java", "RotatingJwtDecoder.java", "GlobalExceptionHandler.java", "RedisRateLimitFilter.java")) {
                    if (!javaFiles.contains(expected)) missing.add("src/main/java/**/" + expected);
                }
            }
        }
        Path manifest = p.resolve("jinit-manifest.json");
        if (Files.exists(manifest)) {
            String manifestText = Files.readString(manifest);
            boolean rateLimitEnabled = manifestText.matches("(?s).*\"rateLimit\"\\s*:\\s*true.*");
            boolean redisDeclared = manifestText.matches("(?s).*\"redis\"\\s*:\\s*true.*");
            boolean redisDependency = manifestText.contains("\"data-redis\"");
            if (rateLimitEnabled != redisDeclared || rateLimitEnabled != redisDependency) {
                missing.add("manifesto inconsistente: rateLimit/redis/dependencies");
            }
            Path appConfig = p.resolve("src/main/resources/application.yml");
            if (Files.exists(appConfig)) {
                boolean redisConfigured = Files.readString(appConfig).contains("    redis:");
                if (rateLimitEnabled != redisConfigured) missing.add("application.yml inconsistente com rateLimit");
            }
            Path compose = p.resolve("compose.yaml");
            if (Files.exists(compose)) {
                boolean redisService = Files.readString(compose).contains("  redis:");
                if (rateLimitEnabled != redisService) missing.add("compose.yaml inconsistente com rateLimit");
            }
        }
        if (missing.isEmpty()) {
            System.out.println("[doctor] Estrutura e coerência básica encontradas em " + p);
        } else {
            System.out.println("[doctor] Problemas encontrados: " + String.join(", ", missing));
        }
        if (!missing.isEmpty()) throw new IllegalStateException("A validação da estrutura falhou.");
    }

    private static void selfTest() throws Exception {
        int checks = 0;
        require(slug("Gas Express API").equals("gas-express-api"), "slug normalizer"); checks++;
        require(enc("a b").equals("a+b"), "URL encoding"); checks++;
        Config standard = new Config("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
        validate(standard); checks++;
        require(!dependenciesFor(new Config("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).contains("data-redis"),
                "Redis dependency omitted when rate limiting disabled"); checks++;
        String noRedisYaml = applicationYml(new Config("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of(".")), List.of());
        require(!noRedisYaml.contains("    redis:"), "Redis application config omitted when disabled"); checks++;
        require(compose(new Config("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).equals("services: {}\n"),
                "empty compose services when Redis and database are disabled"); checks++;
        require(profileDefaults("strict").maxRequests() == 60, "strict profile defaults"); checks++;
        require(parseDuration("30s", "test").equals(Duration.ofSeconds(30)), "duration parser"); checks++;
        require(parseBoolean("yes", "test") && !parseBoolean("false", "test"), "strict boolean parser"); checks++;
        expectFailure(() -> parseBoolean("maybe", "--rate-limit"), "invalid boolean rejected"); checks++;
        require(parseFailOpen("fail-closed") == false && parseFailOpen("fail-open"), "fail mode parser"); checks++;
        expectFailure(() -> parseFailOpen("sometimes"), "invalid fail mode rejected"); checks++;
        expectFailure(() -> configFromOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit-fail-mode", "sometimes"}), "21"), "invalid non-interactive fail mode rejected"); checks++;
        expectFailure(() -> validateNonInteractiveOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit", "maybe"})), "non-interactive preflight rejects invalid boolean before network"); checks++;
        InitializrMetadata sampleMetadata = parseInitializrMetadata("{\"_links\":{\"dependencies\":{\"href\":\"/dependencies{?bootVersion}\"}},\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"17\"},{\"id\":\"21\"},{\"id\":\"25\"}]},\"dependencies\":{\"values\":[{\"id\":\"web\"},{\"id\":\"validation\"},{\"id\":\"security\"},{\"id\":\"actuator\"},{\"id\":\"oauth2-resource-server\"},{\"id\":\"data-redis\"}]}}");
        require(sampleMetadata.javaVersions().contains("25") && sampleMetadata.dependencyIds().contains("data-redis") && sampleMetadata.defaultJavaVersion().equals("21"), "Initializr metadata parser/default"); checks++;
        validateInitializrMetadata(standard, dependenciesFor(standard), sampleMetadata);
        // A compact mock verifies unsupported options fail before a project download.
        expectFailure(() -> validateInitializrMetadata(standard, List.of("data-jpa"), sampleMetadata), "unsupported Initializr dependency rejected"); checks++;
        expectFailure(() -> parseOptions(new String[]{"create", "--unknown", "x"}), "unknown CLI option rejected"); checks++;
        expectFailure(() -> validate(new Config("demo-api", "ao.demo.class", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))), "Java keyword rejected in package"); checks++;
        expectFailure(() -> validate(new Config("demo-api", "ao.demo.api", "21", "layered", "none", "strict",
                true, 60, Duration.ofMinutes(1), Duration.ofMinutes(30), true, 12, Path.of("."))), "strict profile rejects fail-open"); checks++;

        Path safeRoot = Files.createTempDirectory("jinit-self-test-safe-");
        extractZipSafely(singleEntryZip("safe.txt", "works"), safeRoot);
        require(Files.readString(safeRoot.resolve("safe.txt")).equals("works"), "ZIP extraction"); checks++;
        deleteTree(safeRoot);

        Path attackRoot = Files.createTempDirectory("jinit-self-test-zip-slip-");
        boolean zipSlipBlocked = false;
        try { extractZipSafely(singleEntryZip("../escape.txt", "blocked"), attackRoot); }
        catch (IOException expected) { zipSlipBlocked = true; }
        require(zipSlipBlocked, "ZIP path traversal protection"); checks++;
        deleteTree(attackRoot);

        boolean responseLimitWorks = false;
        try { readLimited(new java.io.ByteArrayInputStream(new byte[10]), 9); }
        catch (IOException expected) { responseLimitWorks = true; }
        require(responseLimitWorks, "bounded HTTP response reader"); checks++;

        Path generatedRoot = Files.createTempDirectory("jinit-generated-self-test-");
        try {
            Files.writeString(generatedRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            Config disabled = new Config("demo-api", "ao.demo.api", "21", "layered", "none", "custom",
                    false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
            applySecureBaseline(disabled, generatedRoot, dependenciesFor(disabled));
            doctor(generatedRoot);
            String generatedYaml = Files.readString(generatedRoot.resolve("src/main/resources/application.yml"));
            String generatedEnv = Files.readString(generatedRoot.resolve(".env.example"));
            require(!generatedYaml.contains("    redis:") && !generatedEnv.contains("REDIS_PASSWORD"), "disabled Redis omitted from generated files"); checks++;
            require(Files.readString(generatedRoot.resolve("compose.yaml")).equals("services: {}\n"), "disabled compose has no unnecessary services"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/bootstrap-env.sh")), "generated bootstrap shell syntax"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/rotate-jwt-keys.sh")), "generated key rotation shell syntax"); checks++;
        } finally { deleteTree(generatedRoot); }

        Path redisRoot = Files.createTempDirectory("jinit-generated-redis-self-test-");
        try {
            Files.writeString(redisRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            Config enabled = new Config("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
            applySecureBaseline(enabled, redisRoot, dependenciesFor(enabled));
            doctor(redisRoot);
            require(Files.readString(redisRoot.resolve("compose.yaml")).contains("  redis:"), "Redis service generated when rate limiting enabled"); checks++;
            require(Files.readString(redisRoot.resolve(".env.example")).contains("REDIS_PASSWORD"), "Redis secret placeholder generated when enabled"); checks++;
        } finally { deleteTree(redisRoot); }
        System.out.println("[self-test] " + checks + " verificações passaram.");
    }

    private static boolean runBashSyntax(Path script) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("bash", "-n", script.toString()).redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) { output.transferTo(java.io.OutputStream.nullOutputStream()); }
        return process.waitFor() == 0;
    }

    private static void expectFailure(ThrowingRunnable action, String label) throws Exception {
        boolean failed = false;
        try { action.run(); } catch (Exception expected) { failed = true; }
        require(failed, label);
    }

    @FunctionalInterface
    private interface ThrowingRunnable { void run() throws Exception; }

    private static byte[] singleEntryZip(String name, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new IllegalStateException("Falhou: " + label);
    }

    private static boolean isHelp(String value) { return value.equals("--help") || value.equals("-h") || value.equals("help"); }

    private static void printHelp() {
        System.out.println("""
                jinit — Secure Spring Boot Project Initializer
                Uso:
                  jinit create                         Assistente interactivo
                  jinit create --non-interactive --name catalog-api --package ao.demo.catalog --java 21 --db postgres
                  jinit doctor [pasta]                 Verifica a estrutura de um projecto gerado
                  jinit verify [pasta]                 Alias de doctor
                  jinit self-test                      Executa testes locais do CLI (sem internet)
                  jinit --version                      Mostra a versão

                Opções de create:
                  --name NOME                   Nome do projecto
                  --package PACOTE              Ex.: ao.empresa.catalog
                  --java VERSION                Validada dinamicamente pelos metadados do Initializr
                  --architecture layered       Arquitectura actualmente implementada
                  --db postgres|none            Base de dados (default: postgres)
                  --security-profile PROFILE   development|standard|strict|custom
                  --rate-limit true|false       Rate limit e bloqueio temporário por IP
                  --rate-limit-max N            Pedidos por janela (default depende do perfil)
                  --rate-limit-window DURATION  Ex.: 30s, 1m, PT1M
                  --rate-limit-ban-duration DURATION Ex.: 5m, 15m
                  --rate-limit-fail-mode MODE   fail-closed|fail-open
                  --bcrypt-strength N            10-14 (bean disponível para futura identidade)
                  --output PASTA                 Pasta onde o projecto será criado
                  --non-interactive             Não abrir perguntas interactivas

                Requisitos: JDK 21+ para executar o jinit. A geração online requer acesso a start.spring.io.
                Versões Java e IDs de dependências são confirmados nos metadados remotos antes do download.
                O MVP ainda gera apenas autenticação bearer JWT, BCrypt configurável e arquitectura layered.
                """);
    }

    private static String enc(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String slug(String value) {
        String out = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return out.isBlank() ? "project" : out;
    }
    private static String trim(String value, int max) { return value.length() <= max ? value : value.substring(0, max) + "..."; }
    private static String safeMessage(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content.stripLeading(), StandardCharsets.UTF_8);
    }
    private static void makeExecutable(Path file) {
        try { file.toFile().setExecutable(true, true); } catch (Exception ignored) { }
    }

    private record Config(String name, String packageName, String javaVersion, String architecture,
                          String database, String securityProfile, boolean rateLimit, int rateLimitMaxRequests,
                          Duration rateLimitWindow, Duration rateLimitBanDuration, boolean rateLimitFailOpen,
                          int bcryptStrength, Path output) {}
    private record ProfileDefaults(long maxRequests, Duration window, Duration banDuration) {}

    // ------------------------ Generated application templates ------------------------

    private static String securityConfig(String p) { return """
            package %s.config.security;

            import java.util.List;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.context.annotation.Bean;
            import org.springframework.context.annotation.Configuration;
            import jakarta.servlet.http.HttpServletResponse;
            import org.springframework.boot.context.properties.EnableConfigurationProperties;
            import org.springframework.boot.web.servlet.FilterRegistrationBean;
            import org.springframework.security.config.Customizer;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;
            import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
            import org.springframework.security.config.http.SessionCreationPolicy;
            import org.springframework.security.crypto.password.PasswordEncoder;
            import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
            import org.springframework.security.oauth2.jwt.JwtDecoder;
            import org.springframework.security.web.SecurityFilterChain;
            import org.springframework.security.web.header.writers.StaticHeadersWriter;
            import org.springframework.web.cors.CorsConfiguration;
            import org.springframework.web.cors.CorsConfigurationSource;
            import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

            @Configuration
            @EnableMethodSecurity
            @EnableConfigurationProperties({JwtProperties.class, RateLimitProperties.class})
            public class SecurityConfig {
                @Bean
                JwtKeyRing jwtKeyRing(JwtProperties properties) { return new JwtKeyRing(properties); }

                @Bean
                PasswordEncoder passwordEncoder(@Value("${security.passwords.bcrypt-strength:12}") int strength) {
                    if (strength < 10 || strength > 14) {
                        throw new IllegalStateException("BCRYPT_STRENGTH deve estar entre 10 e 14.");
                    }
                    return new BCryptPasswordEncoder(strength);
                }

                // The filter is inserted into Spring Security's chain below; prevent duplicate servlet registration.
                @Bean
                FilterRegistrationBean<RedisRateLimitFilter> rateLimitFilterRegistration(RedisRateLimitFilter filter) {
                    FilterRegistrationBean<RedisRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
                    registration.setEnabled(false);
                    return registration;
                }

                @Bean
                SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                        RedisRateLimitFilter rateLimitFilter) throws Exception {
                    http
                        // CSRF is disabled only because this starter is stateless and uses bearer tokens,
                        // never browser cookies for authentication. Re-enable CSRF for cookie-based auth.
                        .csrf(csrf -> csrf.disable())
                        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                        .headers(headers -> headers
                            .frameOptions(frame -> frame.deny())
                            .contentTypeOptions(Customizer.withDefaults())
                            .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; object-src 'none'; base-uri 'self'; " +
                                "frame-ancestors 'none'; form-action 'self'; upgrade-insecure-requests"))
                            .addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "strict-origin-when-cross-origin"))
                            .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", "camera=(), microphone=(), geolocation=()"))
                            .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                        )
                        .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/actuator/health", "/api/public/**").permitAll()
                            .anyRequest().authenticated())
                        .exceptionHandling(exceptions -> exceptions
                            .authenticationEntryPoint((request, response, exception) -> {
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                                response.setContentType("application/problem+json");
                                response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Unauthorized\\\",\\\"status\\\":401}");
                            })
                            .accessDeniedHandler((request, response, exception) -> {
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                                response.setContentType("application/problem+json");
                                response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Forbidden\\\",\\\"status\\\":403}");
                            }))
                        .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(jwtDecoder)))
                        .addFilterBefore(rateLimitFilter,
                            org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
                    return http.build();
                }

                @Bean
                CorsConfigurationSource corsConfigurationSource(
                        @Value("${security.cors.allowed-origins}") List<String> allowedOrigins) {
                    CorsConfiguration cors = new CorsConfiguration();
                    cors.setAllowedOrigins(allowedOrigins);
                    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                    cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Request-Id"));
                    cors.setExposedHeaders(List.of("Retry-After", "X-RateLimit-Limit", "X-RateLimit-Remaining"));
                    cors.setAllowCredentials(false);
                    cors.setMaxAge(3600L);
                    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                    source.registerCorsConfiguration("/**", cors);
                    return source;
                }
            }
            """.formatted(p); }

    private static String jwtProperties(String p) { return """
            package %s.config.security;

            import java.time.Duration;
            import org.springframework.boot.context.properties.ConfigurationProperties;

            @ConfigurationProperties(prefix = "security.jwt")
            public record JwtProperties(
                    String issuer,
                    String audience,
                    String currentKid,
                    String currentSecret,
                    String previousKid,
                    String previousSecret,
                    Duration accessTokenTtl) { }
            """.formatted(p); }

    private static String jwtKeyRing(String p) { return """
            package %s.config.security;

            import java.util.Base64;
            import javax.crypto.SecretKey;
            import javax.crypto.spec.SecretKeySpec;

            /** Holds the active signing key and one previous key during a safe rotation window. */
            public final class JwtKeyRing {
                private final JwtProperties properties;
                private final SecretKey currentKey;
                private final SecretKey previousKey;

                public JwtKeyRing(JwtProperties properties) {
                    this.properties = properties;
                    this.currentKey = decodeRequired(properties.currentSecret(), "JWT_CURRENT_SECRET");
                    this.previousKey = isBlank(properties.previousSecret())
                            ? null : decodeRequired(properties.previousSecret(), "JWT_PREVIOUS_SECRET");
                    if (isBlank(properties.currentKid())) throw new IllegalStateException("JWT_CURRENT_KID é obrigatório.");
                    if (properties.accessTokenTtl() == null || properties.accessTokenTtl().isZero()
                            || properties.accessTokenTtl().isNegative()
                            || properties.accessTokenTtl().compareTo(java.time.Duration.ofHours(1)) > 0) {
                        throw new IllegalStateException("JWT_ACCESS_TTL deve estar entre 1 segundo e 1 hora.");
                    }
                    if (isBlank(properties.issuer()) || isBlank(properties.audience())) {
                        throw new IllegalStateException("JWT_ISSUER e JWT_AUDIENCE são obrigatórios.");
                    }
                    if (previousKey != null && (isBlank(properties.previousKid()) ||
                            properties.currentKid().equals(properties.previousKid()))) {
                        throw new IllegalStateException("A chave anterior precisa de um KID diferente da chave actual.");
                    }
                }

                public SecretKey currentKey() { return currentKey; }
                public String currentKid() { return properties.currentKid(); }
                public String issuer() { return properties.issuer(); }
                public String audience() { return properties.audience(); }
                public java.time.Duration accessTokenTtl() { return properties.accessTokenTtl(); }

                public SecretKey findKey(String kid) {
                    if (properties.currentKid().equals(kid)) return currentKey;
                    if (previousKey != null && properties.previousKid().equals(kid)) return previousKey;
                    return null;
                }

                private static SecretKey decodeRequired(String encoded, String envName) {
                    if (isBlank(encoded)) throw new IllegalStateException(envName + " não está definida. Executa scripts/bootstrap-env.sh.");
                    try {
                        byte[] bytes = Base64.getDecoder().decode(encoded);
                        if (bytes.length < 64) throw new IllegalStateException(envName + " deve conter pelo menos 64 bytes aleatórios para HS512.");
                        return new SecretKeySpec(bytes, "HmacSHA512");
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalStateException(envName + " não contém Base64 válido.", ex);
                    }
                }

                private static boolean isBlank(String value) { return value == null || value.isBlank(); }
            }
            """.formatted(p); }

    private static String jwtDecoder(String p) { return """
            package %s.config.security;

            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.crypto.MACVerifier;
            import com.nimbusds.jwt.SignedJWT;
            import java.time.Instant;
            import java.util.Date;
            import java.util.List;
            import javax.crypto.SecretKey;
            import org.springframework.security.oauth2.jwt.Jwt;
            import org.springframework.security.oauth2.jwt.JwtDecoder;
            import org.springframework.security.oauth2.jwt.JwtException;
            import org.springframework.stereotype.Component;

            /** Verifies HS512 JWTs by KID and accepts the active + previous key during rotation. */
            @Component
            public final class RotatingJwtDecoder implements JwtDecoder {
                private final JwtKeyRing keyRing;

                public RotatingJwtDecoder(JwtKeyRing keyRing) { this.keyRing = keyRing; }

                @Override
                public Jwt decode(String token) throws JwtException {
                    try {
                        SignedJWT signed = SignedJWT.parse(token);
                        if (!JWSAlgorithm.HS512.equals(signed.getHeader().getAlgorithm())) {
                            throw new JwtException("Algoritmo JWT não permitido.");
                        }
                        String kid = signed.getHeader().getKeyID();
                        SecretKey key = keyRing.findKey(kid);
                        if (key == null) throw new JwtException("KID JWT desconhecido.");
                        if (!signed.verify(new MACVerifier(key.getEncoded()))) throw new JwtException("Assinatura JWT inválida.");

                        var claims = signed.getJWTClaimsSet();
                        Instant now = Instant.now();
                        Date expires = claims.getExpirationTime();
                        Date issued = claims.getIssueTime();
                        Date notBefore = claims.getNotBeforeTime();
                        if (expires == null || !expires.toInstant().isAfter(now)) throw new JwtException("Token expirado ou sem expiração.");
                        if (issued == null || issued.toInstant().isAfter(now.plusSeconds(60))) throw new JwtException("Data de emissão JWT inválida.");
                        if (expires.toInstant().isAfter(issued.toInstant().plus(keyRing.accessTokenTtl()).plusSeconds(60))) {
                            throw new JwtException("Tempo de vida JWT superior ao limite configurado.");
                        }
                        if (notBefore != null && notBefore.toInstant().isAfter(now)) throw new JwtException("Token ainda não é válido.");
                        if (!keyRing.issuer().equals(claims.getIssuer())) throw new JwtException("Issuer JWT inválido.");
                        List<String> audience = claims.getAudience();
                        if (audience == null || !audience.contains(keyRing.audience())) throw new JwtException("Audience JWT inválida.");
                        if (claims.getSubject() == null || claims.getSubject().isBlank()) throw new JwtException("Subject JWT inválido.");

                        return Jwt.withTokenValue(token)
                                .headers(headers -> {
                                    headers.put("alg", "HS512");
                                    headers.put("kid", kid);
                                    headers.put("typ", "JWT");
                                })
                                .claims(mapped -> mapped.putAll(claims.getClaims()))
                                .issuedAt(issued.toInstant())
                                .expiresAt(expires.toInstant())
                                .build();
                    } catch (JwtException ex) {
                        throw ex;
                    } catch (Exception ex) {
                        throw new JwtException("Bearer token inválido.", ex);
                    }
                }
            }
            """.formatted(p); }

    private static String jwtTokenService(String p) { return """
            package %s.config.security;

            import com.nimbusds.jose.JOSEException;
            import com.nimbusds.jose.JOSEObjectType;
            import com.nimbusds.jose.JWSAlgorithm;
            import com.nimbusds.jose.JWSHeader;
            import com.nimbusds.jose.crypto.MACSigner;
            import com.nimbusds.jwt.JWTClaimsSet;
            import com.nimbusds.jwt.SignedJWT;
            import java.time.Instant;
            import java.util.Collection;
            import java.util.Date;
            import java.util.UUID;
            import java.util.stream.Collectors;
            import org.springframework.stereotype.Service;

            /** Call only after the user's credentials and account status have been verified. */
            @Service
            public class JwtTokenService {
                private final JwtKeyRing keyRing;
                public JwtTokenService(JwtKeyRing keyRing) { this.keyRing = keyRing; }

                public String issueForAuthenticatedUser(String subject, Collection<String> scopes) {
                    if (subject == null || subject.isBlank()) throw new IllegalArgumentException("Subject obrigatório.");
                    Instant now = Instant.now();
                    Instant expires = now.plus(keyRing.accessTokenTtl());
                    String scope = scopes == null ? "" : scopes.stream()
                            .filter(value -> value != null && value.matches("[A-Za-z0-9:_-]{1,80}"))
                            .distinct().collect(Collectors.joining(" "));
                    JWTClaimsSet claims = new JWTClaimsSet.Builder()
                            .issuer(keyRing.issuer())
                            .audience(keyRing.audience())
                            .subject(subject)
                            .jwtID(UUID.randomUUID().toString())
                            .issueTime(Date.from(now))
                            .notBeforeTime(Date.from(now))
                            .expirationTime(Date.from(expires))
                            .claim("scope", scope)
                            .build();
                    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS512)
                            .keyID(keyRing.currentKid()).type(JOSEObjectType.JWT).build(), claims);
                    try {
                        jwt.sign(new MACSigner(keyRing.currentKey().getEncoded()));
                        return jwt.serialize();
                    } catch (JOSEException ex) {
                        throw new IllegalStateException("Não foi possível assinar o JWT.", ex);
                    }
                }
            }
            """.formatted(p); }

    private static String rateLimitProperties(String p) { return """
            package %s.config.security;

            import java.time.Duration;
            import org.springframework.boot.context.properties.ConfigurationProperties;

            @ConfigurationProperties(prefix = "security.rate-limit")
            public record RateLimitProperties(boolean enabled, long maxRequests, Duration window,
                                              Duration banDuration, boolean failOpen) { }
            """.formatted(p); }

    private static String rateLimitFilter(String p) { return """
            package %s.config.security;

            import java.nio.charset.StandardCharsets;
            import java.security.MessageDigest;
            import java.util.HexFormat;
            import java.util.List;
            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.data.redis.core.StringRedisTemplate;
            import org.springframework.data.redis.core.script.DefaultRedisScript;
            import org.springframework.http.MediaType;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;
            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;

            /** Fixed-window limiter. Redis Lua makes counter + expiry + temporary ban atomic. */
            @Component
            public class RedisRateLimitFilter extends OncePerRequestFilter {
                private static final Logger log = LoggerFactory.getLogger(RedisRateLimitFilter.class);
                private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(
                    "if redis.call('EXISTS', KEYS[2]) == 1 then return -1 end\\n" +
                    "local n = redis.call('INCR', KEYS[1])\\n" +
                    "if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[2]) end\\n" +
                    "if n > tonumber(ARGV[1]) then\\n" +
                    "  redis.call('SET', KEYS[2], '1', 'PX', ARGV[3])\\n" +
                    "  return -1\\n" +
                    "end\\n" +
                    "return tonumber(ARGV[1]) - n\\n", Long.class);

                private final StringRedisTemplate redis;
                private final RateLimitProperties properties;
                public RedisRateLimitFilter(StringRedisTemplate redis, RateLimitProperties properties) {
                    this.redis = redis;
                    this.properties = properties;
                    if (properties.enabled()) {
                        try {
                            if (properties.maxRequests() < 1 || properties.maxRequests() > 1_000_000
                                    || properties.window() == null || properties.window().toMillis() < 1
                                    || properties.window().compareTo(java.time.Duration.ofDays(1)) > 0
                                    || properties.banDuration() == null || properties.banDuration().toMillis() < 1
                                    || properties.banDuration().compareTo(java.time.Duration.ofDays(30)) > 0) {
                                throw new IllegalStateException("Rate limit inválido: máximo 1.000.000 pedidos, janela até 1 dia e bloqueio até 30 dias.");
                            }
                        } catch (ArithmeticException ex) {
                            throw new IllegalStateException("A duração do rate limit excede os limites suportados.", ex);
                        }
                    }
                }

                @Override
                protected boolean shouldNotFilter(HttpServletRequest request) {
                    return !properties.enabled() || "OPTIONS".equalsIgnoreCase(request.getMethod())
                            || request.getRequestURI().equals("/actuator/health")
                            || request.getRequestURI().startsWith("/actuator/health/");
                }

                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                FilterChain chain) throws ServletException, IOException {
                    // Deliberately use the TCP peer address. Do not trust X-Forwarded-For unless a
                    // trusted reverse-proxy configuration is explicitly installed.
                    String ip = request.getRemoteAddr();
                    String fingerprint = sha256(ip == null ? "unknown" : ip);
                    String rateKey = "jinit:rate:{" + fingerprint + "}";
                    String banKey = "jinit:block:{" + fingerprint + "}";
                    try {
                        Long remaining = redis.execute(SCRIPT, List.of(rateKey, banKey),
                                Long.toString(properties.maxRequests()),
                                Long.toString(properties.window().toMillis()),
                                Long.toString(properties.banDuration().toMillis()));
                        if (remaining == null) throw new IllegalStateException("Redis não devolveu resultado do rate limit.");
                        response.setHeader("X-RateLimit-Limit", Long.toString(properties.maxRequests()));
                        if (remaining < 0) {
                            response.setStatus(429);
                            response.setHeader("Retry-After", Long.toString(Math.max(1, properties.banDuration().toSeconds())));
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Too Many Requests\\\",\\\"status\\\":429,\\\"detail\\\":\\\"IP temporariamente bloqueado por excesso de pedidos.\\\"}");
                            return;
                        }
                        response.setHeader("X-RateLimit-Remaining", Long.toString(remaining));
                    } catch (Exception ex) {
                        log.error("Falha no serviço Redis de rate limiting.", ex);
                        if (properties.failOpen()) {
                            chain.doFilter(request, response);
                        } else {
                            response.setStatus(503);
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Service Unavailable\\\",\\\"status\\\":503,\\\"detail\\\":\\\"Serviço de protecção temporariamente indisponível.\\\"}");
                        }
                        return;
                    }
                    chain.doFilter(request, response);
                }

                private static String sha256(String value) {
                    try {
                        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
                    } catch (Exception ex) { throw new IllegalStateException("SHA-256 indisponível.", ex); }
                }
            }
            """.formatted(p); }

    private static String disabledRateLimitFilter(String p) { return """
            package %s.config.security;

            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;

            /** No-op implementation used only when the user explicitly disables rate limiting. */
            @Component
            public class RedisRateLimitFilter extends OncePerRequestFilter {
                @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                         FilterChain chain) throws ServletException, IOException {
                    chain.doFilter(request, response);
                }
            }
            """.formatted(p); }

    private static String exceptionHandler(String p) { return """
            package %s.common.exception;

            import java.util.LinkedHashMap;
            import java.util.Map;
            import org.slf4j.Logger;
            import org.slf4j.LoggerFactory;
            import org.springframework.http.HttpStatus;
            import org.springframework.http.ProblemDetail;
            import org.springframework.http.ResponseEntity;
            import org.springframework.web.bind.MethodArgumentNotValidException;
            import org.springframework.web.bind.annotation.ExceptionHandler;
            import org.springframework.web.bind.annotation.RestControllerAdvice;

            @RestControllerAdvice
            public class GlobalExceptionHandler {
                private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

                @ExceptionHandler(MethodArgumentNotValidException.class)
                public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
                    problem.setTitle("Validation failed");
                    Map<String, String> errors = new LinkedHashMap<>();
                    ex.getBindingResult().getFieldErrors().forEach(error ->
                            errors.putIfAbsent(error.getField(), error.getDefaultMessage() == null ? "Invalid value" : error.getDefaultMessage()));
                    problem.setProperty("errors", errors);
                    return ResponseEntity.badRequest().body(problem);
                }

                @ExceptionHandler(Exception.class)
                public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
                    // Log only the exception type here; never expose stack traces or SQL details to clients.
                    log.error("Unhandled application exception type={}", ex.getClass().getName());
                    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
                    problem.setTitle("Internal server error");
                    problem.setDetail("Ocorreu um erro inesperado. Usa o identificador do pedido nos logs para investigação.");
                    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
                }
            }
            """.formatted(p); }

    private static String publicController(String p) { return """
            package %s.modules.system;

            import java.util.Map;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RestController;
            import org.springframework.web.bind.annotation.RequestMapping;

            @RestController
            @RequestMapping("/api/public")
            public class PublicController {
                @GetMapping("/ping")
                public Map<String, String> ping() { return Map.of("status", "ok", "scope", "public"); }
            }
            """.formatted(p); }

    private static String privateController(String p) { return """
            package %s.modules.system;

            import %s.modules.system.dto.ExampleRequest;
            import jakarta.validation.Valid;
            import java.util.Map;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.PostMapping;
            import org.springframework.web.bind.annotation.RequestBody;
            import org.springframework.web.bind.annotation.RestController;
            import org.springframework.web.bind.annotation.RequestMapping;

            @RestController
            @RequestMapping("/api/private")
            public class PrivateController {
                @GetMapping("/ping")
                public Map<String, String> ping() { return Map.of("status", "ok", "scope", "authenticated"); }

                @PostMapping("/validate")
                public Map<String, Object> validate(@Valid @RequestBody ExampleRequest request) {
                    // Do not echo untrusted input as HTML. This endpoint only acknowledges valid input.
                    return Map.of("valid", true);
                }
            }
            """.formatted(p, p); }

    private static String exampleRequest(String p) { return """
            package %s.modules.system.dto;

            import jakarta.validation.constraints.NotBlank;
            import jakarta.validation.constraints.Pattern;
            import jakarta.validation.constraints.Size;

            public record ExampleRequest(
                    @NotBlank(message = "name is required")
                    @Size(max = 80, message = "name must not exceed 80 characters")
                    @Pattern(regexp = "^[\\\\p{L}\\\\p{N} ._' -]+$", message = "name contains unsupported characters")
                    String name) { }
            """.formatted(p); }

    private static String jwtRotationTest(String p) { return """
            package %s.config.security;

            import static org.junit.jupiter.api.Assertions.assertEquals;
            import static org.junit.jupiter.api.Assertions.assertNotNull;
            import java.time.Duration;
            import java.util.Base64;
            import java.util.List;
            import org.junit.jupiter.api.Test;

            class JwtKeyRotationTest {
                @Test
                void previousKeyRemainsValidDuringRotationAndNewTokensUseCurrentKey() {
                    byte[] oldBytes = new byte[64];
                    byte[] nextBytes = new byte[64];
                    new java.security.SecureRandom().nextBytes(oldBytes);
                    new java.security.SecureRandom().nextBytes(nextBytes);
                    String oldSecret = Base64.getEncoder().encodeToString(oldBytes);
                    String newSecret = Base64.getEncoder().encodeToString(nextBytes);

                    JwtKeyRing oldRing = new JwtKeyRing(new JwtProperties("https://issuer.example", "api", "key-1",
                            oldSecret, "", "", Duration.ofMinutes(15)));
                    String tokenFromOldKey = new JwtTokenService(oldRing).issueForAuthenticatedUser("user-123", List.of("read"));

                    JwtKeyRing rotatedRing = new JwtKeyRing(new JwtProperties("https://issuer.example", "api", "key-2",
                            newSecret, "key-1", oldSecret, Duration.ofMinutes(15)));
                    RotatingJwtDecoder decoder = new RotatingJwtDecoder(rotatedRing);
                    assertEquals("user-123", decoder.decode(tokenFromOldKey).getSubject());

                    String tokenFromNewKey = new JwtTokenService(rotatedRing).issueForAuthenticatedUser("user-456", List.of("write"));
                    assertNotNull(decoder.decode(tokenFromNewKey));
                    assertEquals("user-456", decoder.decode(tokenFromNewKey).getSubject());
                }
            }
            """.formatted(p); }

    private static String securityStructureTest(String p) { return """
            package %s.architecture;

            import static org.junit.jupiter.api.Assertions.assertFalse;
            import static org.junit.jupiter.api.Assertions.assertTrue;
            import java.io.IOException;
            import java.nio.file.Files;
            import java.nio.file.Path;
            import java.util.List;
            import org.junit.jupiter.api.Test;

            /**
             * Guardrail against accidental deletion or bypass of the generated baseline.
             * This is intentionally a source-structure test, not a substitute for security review.
             */
            class SecurityBaselineStructureTest {
                private static final Path MAIN = Path.of("src/main/java");

                @Test
                void mandatorySecurityComponentsMustRemainPresent() throws IOException {
                    List<String> required = List.of(
                            "SecurityConfig.java", "JwtProperties.java", "JwtKeyRing.java",
                            "RotatingJwtDecoder.java", "JwtTokenService.java", "GlobalExceptionHandler.java");
                    List<String> files;
                    try (var paths = Files.walk(MAIN)) {
                        files = paths.filter(Files::isRegularFile)
                                .map(path -> path.getFileName().toString()).toList();
                    }
                    required.forEach(name -> assertTrue(files.contains(name), "Missing baseline component: " + name));

                    String securityConfig = readSource("SecurityConfig.java");
                    assertTrue(securityConfig.contains("anyRequest().authenticated()"), "Default route policy must require authentication");
                    assertTrue(securityConfig.contains("oauth2ResourceServer"), "JWT resource server must remain enabled");
                    assertTrue(securityConfig.contains("contentSecurityPolicy"), "CSP header must remain configured");
                    assertTrue(securityConfig.contains("cors("), "CORS policy must remain configured");
                }

                @Test
                void rateLimitMustRemainWiredWhenEnabled() throws IOException {
                    String manifest = Files.readString(Path.of("jinit-manifest.json"));
                    if (manifest.contains("\\\"rateLimit\\\": true")) {
                        String source = readSource("RedisRateLimitFilter.java");
                        assertTrue(source.contains("redis.execute"), "Redis Lua rate limiter must remain active");
                        assertTrue(source.contains("request.getRemoteAddr()"), "IP must come from the socket peer by default");
                        assertTrue(source.contains("Retry-After"), "Rate-limit response must expose Retry-After");
                    }
                }

                @Test
                void controllersMustNotDependDirectlyOnRepositories() throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        for (Path path : paths.filter(Files::isRegularFile)
                                .filter(file -> file.getFileName().toString().endsWith("Controller.java")).toList()) {
                            String source = Files.readString(path);
                            assertFalse(source.contains(".repository."), path + " must not import repositories directly");
                            assertFalse(source.contains("extends JpaRepository"), path + " must not implement a repository");
                        }
                    }
                }

                @Test
                void localSecretsMustBeGitIgnored() throws IOException {
                    String ignore = Files.readString(Path.of(".gitignore"));
                    assertTrue(ignore.lines().anyMatch(line -> line.trim().equals(".env")), ".env must remain git-ignored");
                }

                private static String readSource(String fileName) throws IOException {
                    try (var paths = Files.walk(MAIN)) {
                        Path match = paths.filter(Files::isRegularFile)
                                .filter(path -> path.getFileName().toString().equals(fileName))
                                .findFirst().orElseThrow(() -> new AssertionError("Missing " + fileName));
                        return Files.readString(match);
                    }
                }
            }
            """.formatted(p); }

    private static String applicationYml(Config c, List<String> dependencies) {
        String datasource = c.database().equals("postgres")
                ? "  datasource:\n" +
                  "    url: ${DATABASE_URL:jdbc:postgresql://localhost:5432/app_db}\n" +
                  "    username: ${DATABASE_USERNAME:app}\n" +
                  "    password: ${DATABASE_PASSWORD:}\n" +
                  "  jpa:\n" +
                  "    open-in-view: false\n" +
                  "    hibernate:\n" +
                  "      ddl-auto: validate\n" +
                  "    properties:\n" +
                  "      hibernate:\n" +
                  "        jdbc:\n" +
                  "          time_zone: UTC\n"
                : "";
        String redis = c.rateLimit()
                ? "  data:\n    redis:\n      host: ${REDIS_HOST:localhost}\n      port: ${REDIS_PORT:6379}\n      password: ${REDIS_PASSWORD:}\n      timeout: 2s\n"
                : "";
        return """
                server:
                  port: ${PORT:8080}
                  max-http-request-header-size: 8KB
                  shutdown: graceful
                  error:
                    include-message: never
                    include-binding-errors: never
                    include-stacktrace: never
                    include-exception: false

                spring:
                  main:
                    web-application-type: servlet
                  application:
                    name: %s
                %s%s  jackson:
                    deserialization:
                      fail-on-unknown-properties: true
                  lifecycle:
                    timeout-per-shutdown-phase: 20s

                management:
                  endpoints:
                    web:
                      exposure:
                        include: health,info
                  endpoint:
                    health:
                      show-details: never
                  info:
                    env:
                      enabled: false

                jinit:
                  security:
                    profile: %s

                security:
                  passwords:
                    bcrypt-strength: ${BCRYPT_STRENGTH:%d}
                  jwt:
                    issuer: ${JWT_ISSUER:https://local.invalid/%s}
                    audience: ${JWT_AUDIENCE:%s}
                    current-kid: ${JWT_CURRENT_KID:v1}
                    current-secret: ${JWT_CURRENT_SECRET:}
                    previous-kid: ${JWT_PREVIOUS_KID:}
                    previous-secret: ${JWT_PREVIOUS_SECRET:}
                    access-token-ttl: ${JWT_ACCESS_TTL:15m}
                  cors:
                    allowed-origins: ${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}
                  rate-limit:
                    enabled: ${RATE_LIMIT_ENABLED:%s}
                    max-requests: ${RATE_LIMIT_MAX_REQUESTS:%d}
                    window: ${RATE_LIMIT_WINDOW:%s}
                    ban-duration: ${RATE_LIMIT_BAN_DURATION:%s}
                    fail-open: ${RATE_LIMIT_FAIL_OPEN:%s}
                """.formatted(c.name(), datasource, redis, c.securityProfile(), c.bcryptStrength(),
                c.name(), c.name(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
                c.rateLimitBanDuration(), c.rateLimitFailOpen());
    }

    private static String envExample(Config c) {
        String redis = c.rateLimit() ? "REDIS_HOST=localhost\nREDIS_PORT=6379\nREDIS_PASSWORD=GERADO_PELO_SCRIPT\n" : "";
        String database = c.database().equals("postgres")
                ? "DATABASE_URL=jdbc:postgresql://localhost:5432/app_db\nDATABASE_USERNAME=app\nDATABASE_PASSWORD=GERADO_PELO_SCRIPT\n" : "";
        return """
                # Copia para .env com: ./scripts/bootstrap-env.sh
                APP_NAME=%s
                PORT=8080
                %sBCRYPT_STRENGTH=%d
                RATE_LIMIT_ENABLED=%s
                RATE_LIMIT_MAX_REQUESTS=%d
                RATE_LIMIT_WINDOW=%s
                RATE_LIMIT_BAN_DURATION=%s
                RATE_LIMIT_FAIL_OPEN=%s
                CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173
                JWT_ISSUER=https://local.invalid/%s
                JWT_AUDIENCE=%s
                JWT_CURRENT_KID=v1
                JWT_CURRENT_SECRET=GERADO_PELO_SCRIPT
                JWT_PREVIOUS_KID=
                JWT_PREVIOUS_SECRET=
                JWT_ACCESS_TTL=15m
                %s
                """.formatted(c.name(), redis, c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(),
                c.rateLimitWindow(), c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.name(), c.name(), database);
    }

    private static String compose(Config c) {
        String redis = c.rateLimit() ? """
                  redis:
                    image: redis:7.4-alpine
                    restart: unless-stopped
                    command: ["redis-server", "--appendonly", "yes", "--requirepass", "${REDIS_PASSWORD:?Run scripts/bootstrap-env.sh first}"]
                    ports:
                      - "127.0.0.1:6379:6379"
                    volumes:
                      - redis_data:/data
                    healthcheck:
                      test: ["CMD", "redis-cli", "-a", "${REDIS_PASSWORD}", "ping"]
                      interval: 10s
                      timeout: 5s
                      retries: 5
                """ : "";
        String postgres = c.database().equals("postgres") ? """
                  postgres:
                    image: postgres:17-alpine
                    restart: unless-stopped
                    environment:
                      POSTGRES_DB: app_db
                      POSTGRES_USER: ${DATABASE_USERNAME:-app}
                      POSTGRES_PASSWORD: ${DATABASE_PASSWORD:?Run scripts/bootstrap-env.sh first}
                    ports:
                      - "127.0.0.1:5432:5432"
                    volumes:
                      - postgres_data:/var/lib/postgresql/data
                    healthcheck:
                      test: ["CMD-SHELL", "pg_isready -U ${DATABASE_USERNAME:-app} -d app_db"]
                      interval: 10s
                      timeout: 5s
                      retries: 5
                """ : "";
        String services = redis.isEmpty() && postgres.isEmpty() ? "services: {}\n" : "services:\n" + redis + postgres;
        List<String> volumeNames = new ArrayList<>();
        if (c.rateLimit()) volumeNames.add("  redis_data:");
        if (c.database().equals("postgres")) volumeNames.add("  postgres_data:");
        String volumes = volumeNames.isEmpty() ? "" : "\nvolumes:\n" + String.join("\n", volumeNames) + "\n";
        return services + volumes;
    }

    private static String gitignore() { return """
            target/
            .env
            .env.*
            !.env.example
            *.log
            .idea/
            *.iml
            .vscode/
            .DS_Store
            """; }

    private static String bootstrapEnv(Config c) {
        String redisSecret = c.rateLimit()
                ? "            redis_password=\"$(openssl rand -hex 24)\"\n            sed -i \"s|REDIS_PASSWORD=GERADO_PELO_SCRIPT|REDIS_PASSWORD=${redis_password}|\" .env\n"
                : "";
        String dbSecret = c.database().equals("postgres")
                ? "            db_password=\"$(openssl rand -hex 24)\"\n            sed -i \"s|DATABASE_PASSWORD=GERADO_PELO_SCRIPT|DATABASE_PASSWORD=${db_password}|\" .env\n"
                : "";
        return """
                #!/usr/bin/env bash
                set -Eeuo pipefail
                cd "$(dirname "$0")/.."
                if [[ -f .env ]]; then
                  echo ".env já existe; não vou sobrescrever segredos existentes."
                  exit 0
                fi
                command -v openssl >/dev/null 2>&1 || { echo "Instala o openssl primeiro." >&2; exit 1; }
                cp .env.example .env
                jwt_secret="$(openssl rand -base64 64 | tr -d '\n')"
                sed -i "s|JWT_CURRENT_SECRET=GERADO_PELO_SCRIPT|JWT_CURRENT_SECRET=${jwt_secret}|" .env
                %s%s            chmod 600 .env
                echo ".env criado com permissões 600. Não o comites nem o partilhes."
                """.formatted(redisSecret, dbSecret);
    }

    private static String rotateKeysScript() { return """
            #!/usr/bin/env bash
            set -Eeuo pipefail
            cd "$(dirname "$0")/.."
            [[ -f .env ]] || { echo "Não existe .env. Executa scripts/bootstrap-env.sh." >&2; exit 1; }
            command -v openssl >/dev/null 2>&1 || { echo "Instala o openssl primeiro." >&2; exit 1; }
            old_secret="$(sed -n 's/^JWT_CURRENT_SECRET=//p' .env | head -n1)"
            old_kid="$(sed -n 's/^JWT_CURRENT_KID=//p' .env | head -n1)"
            [[ -n "$old_secret" ]] || { echo "JWT_CURRENT_SECRET vazio." >&2; exit 1; }
            new_secret="$(openssl rand -base64 64 | tr -d '\\n')"
            new_kid="k$(openssl rand -hex 8)"
            sed -i "s|^JWT_PREVIOUS_SECRET=.*|JWT_PREVIOUS_SECRET=${old_secret}|" .env
            sed -i "s|^JWT_PREVIOUS_KID=.*|JWT_PREVIOUS_KID=${old_kid}|" .env
            sed -i "s|^JWT_CURRENT_SECRET=.*|JWT_CURRENT_SECRET=${new_secret}|" .env
            sed -i "s|^JWT_CURRENT_KID=.*|JWT_CURRENT_KID=${new_kid}|" .env
            chmod 600 .env
            echo "Nova chave activa: ${new_kid}. A anterior continua válida para tokens já emitidos."
            echo "Reinicia a aplicação. Remove a chave anterior apenas depois de expirar o último token assinado por ela."
            """; }

    private static String agentsInstructions(Config c) { return """
            # AGENTS.md — Regras obrigatórias para agentes de IA

            Este projecto foi gerado por jinit. As regras abaixo são parte do contrato técnico do repositório.

            ## Arquitectura
            - Mantém a arquitectura em camadas: `modules` (apresentação/casos de uso), `common` (componentes transversais) e `config` (configuração).
            - Controllers não podem aceder directamente a repositories nem conter regras de negócio.
            - Não introduzas dependências circulares entre módulos.
            - Não movas nem removas classes de `config/security` sem justificar, actualizar testes e rever `docs/SECURITY-BASELINE.md`.

            ## Segurança — não negociar silenciosamente
            - Não desactives Spring Security, o JWT decoder, CORS, CSP, rate limiting ou validações para fazer um teste passar.
            - Nunca coloques segredos, tokens, passwords ou chaves privadas no código, logs, commits ou exemplos reais.
            - Não uses concatenação de strings para construir SQL. Prefere Spring Data/JPA com parâmetros vinculados; qualquer SQL nativo exige revisão.
            - Valida todos os dados recebidos com Bean Validation e limites de tamanho. Validação não substitui autorização.
            - Não devolvas stack traces, SQL, nomes internos de classes ou detalhes de configuração em respostas HTTP.
            - Não uses `innerHTML` nem apresentes conteúdo não confiável como HTML. XSS exige encoding contextual no frontend; CSP é defesa adicional, não substituto.
            - Não confies em `X-Forwarded-For` sem uma configuração explícita de proxy confiável.
            - Não guardes tokens de sessão em `localStorage` sem análise de risco. Este starter usa bearer tokens e não autenticação por cookie.
            - Qualquer endpoint novo deve declarar explicitamente a regra de autorização e ter testes de acesso permitido/negado.

            ## Antes de concluir uma alteração
            1. Executa `./mvnw verify`.
            2. Acrescenta testes para caminhos de sucesso, erro e abuso previsível.
            3. Confirma que os testes de segurança existentes continuam activos.
            4. Actualiza README e documentação quando mudares uma regra de segurança.
            5. Explica riscos residuais; nunca declares a aplicação "100%% segura".

            ## Perfil inicial
            - Java %s, Maven, Spring Boot gerido pelo Spring Initializr.
            - Arquitectura: %s.
            - Base de dados: %s.
            - Redis: requerido para rate limiting quando activo.
            """.formatted(c.javaVersion(), c.architecture(), c.database()); }

    private static String securityPolicy() { return """
            # Security Policy

            ## Reporting a vulnerability
            Não publiques detalhes exploráveis de vulnerabilidades em issues públicas. Contacta os mantenedores em privado e inclui passos de reprodução, impacto e versão afectada.

            ## Security expectations
            - Não comitar `.env`, credenciais, tokens ou chaves.
            - Manter dependências actualizadas e rever alertas de vulnerabilidade.
            - Executar `./mvnw verify` antes de integrar alterações.
            - Rever autorização, validação, logs e exposição de dados em cada endpoint novo.

            Este ficheiro é um ponto de partida. O projecto deve preencher um canal de contacto de segurança antes de produção.
            """; }

    private static String securityDocs(Config c) { return """
            # Security baseline do jinit

            Este starter fornece controlos concretos, mas não garante segurança absoluta. A segurança final depende da lógica de negócio, deploy, frontend, identidade, permissões, dados e operação.

            ## Incluído
            - Spring Security em modo stateless com validação de JWT HS512 e autorização por método (`@PreAuthorize`).
            - Bean `PasswordEncoder` com BCrypt strength 12 para a futura gestão de passwords.
            - JWT com `kid`, chave activa e chave anterior para rotação sem invalidar imediatamente tokens activos.
            - TTL de access token configurável; o serviço de emissão só deve ser chamado depois de autenticar o utilizador.
            - CORS por allowlist; sem wildcard e sem credenciais cross-origin.
            - CSP, `X-Content-Type-Options`, `X-Frame-Options`, HSTS, Referrer-Policy e Permissions-Policy.
            - Rate limit Redis com script Lua atómico; excesso cria bloqueio temporário por IP.
            - Falha do Redis resulta em 503 por padrão (fail-closed); configurável explicitamente para fail-open.
            - Endpoints Actuator limitados a health/info e detalhe de health escondido.
            - Respostas de erro sem stack trace nem detalhes internos.
            - Configuração de segredos por ambiente; `.env` ignorado pelo Git.
            - Teste de rotação de chave JWT.

            ## Importante: XSS
            Uma API JSON não consegue neutralizar todo o XSS por limpeza global dos dados. Não uses conteúdo do utilizador como HTML. No frontend, usa escaping/encoding contextual; se precisares de HTML rico, aplica um sanitizador com allowlist e revê o caso de uso. A CSP é uma camada adicional.

            ## Importante: SQL injection
            Usa métodos derivados do Spring Data e parâmetros vinculados. Nunca concatentes input do utilizador em JPQL/SQL/ordenação. O ORM não protege consultas nativas construídas por concatenação.

            ## Importante: CSRF
            CSRF está desactivado apenas porque o perfil inicial usa bearer tokens no cabeçalho Authorization e sessões stateless. Se mudares para cookies de autenticação, reavalia e activa CSRF com protecção adequada.

            ## Importante: IP atrás de proxy
            O filtro usa `request.getRemoteAddr()` e ignora `X-Forwarded-For`. Em produção atrás de proxy, configura a confiança no proxy/rede no servidor; nunca aceites cabeçalhos de IP arbitrários enviados pelo cliente.

            ## Rotação de JWT
            1. Executa `scripts/rotate-jwt-keys.sh`.
            2. Reinicia a aplicação com a nova chave activa e a antiga em `previous`.
            3. Mantém a chave anterior até todos os tokens que ela assinou expirarem, considerando relógios e cache.
            4. Faz uma segunda rotação/limpeza para remover a chave antiga.
            5. Se uma chave for comprometida, não esperes pelo TTL: revoga-a e aceita que os tokens associados deixam de validar.

            ## Antes de produção
            - Configurar TLS válido, proxy confiável, firewall, backup e observabilidade.
            - Substituir `.env` por um gestor de segredos adequado ao ambiente.
            - Implementar autenticação de utilizador, recuperação de conta, MFA quando aplicável, autorização por recurso e revogação de refresh tokens.
            - Proteger endpoints de login com limites próprios e monitorizar tentativas falhadas.
            - Definir retenção, auditoria e minimização de dados pessoais/IP.
            - Fazer threat modeling, testes de integração com Redis/DB, SAST/DAST e revisão independente.
            - Rever uploads, SSRF, desserialização, XXE, command injection, multi-tenancy e regras de negócio conforme funcionalidades adicionadas.

            ## Limitações deste MVP
            - Não inclui login/registo de utilizadores nem armazenamento/rotação de refresh tokens.
            - Não inclui WAF, detecção de bots, MFA, gestão de sessões distribuídas ou listas de reputação de IP.
            - O rate limit inicial é por IP e janela fixa; endpoints sensíveis precisam de limites adicionais por utilizador/rota.
            - O starter não consegue decidir regras de autorização específicas de cada domínio.
            - A configuração de CSP deve ser adaptada caso o frontend precise de scripts, fontes ou imagens externas.
            """; }

    private static String manifest(Config c, List<String> deps) { return """
            {
              "generator": "jinit",
              "generatorVersion": "%s",
              "javaVersion": "%s",
              "build": "maven",
              "architecture": "%s",
              "database": "%s",
              "security": "spring-security+jwt-hs512",
              "securityProfile": "%s",
              "passwordEncoder": "bcrypt",
              "bcryptStrength": %d,
              "rateLimit": %s,
              "rateLimitMaxRequests": %d,
              "rateLimitWindow": "%s",
              "rateLimitBanDuration": "%s",
              "rateLimitFailOpen": %s,
              "redis": %s,
              "dependencies": [%s]
            }
            """.formatted(VERSION, c.javaVersion(), c.architecture(), c.database(), c.securityProfile(),
            c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
            c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.rateLimit(),
            deps.stream().map(s -> "\"" + s + "\"").reduce((a, b) -> a + ", " + b).orElse("")); }

    private static String generatedReadme(Config c) { return """
            # %s — base gerada por jinit

            Este projecto foi inicializado com o Spring Initializr e recebeu uma baseline de arquitectura e segurança do jinit.

            ## Arranque local
            ```bash
            ./scripts/bootstrap-env.sh
            docker compose up -d
            set -a && . ./.env && set +a
            ./mvnw verify
            ./mvnw spring-boot:run
            ```

            Verificação pública: `GET http://localhost:8080/api/public/ping`.
            Verificação protegida: `GET http://localhost:8080/api/private/ping` (necessita bearer JWT válido).

            O serviço `JwtTokenService` emite tokens depois de um utilizador ter sido autenticado; este MVP não cria endpoint de login nem utilizadores de demonstração.

            ## Estrutura
            - `config/security`: autenticação bearer, rotação JWT, CORS, headers e filtro Redis.
            - `common/exception`: respostas de erro consistentes.
            - `modules`: endpoints de exemplo e futuros módulos de negócio.
            - `AGENTS.md`: regras que os agentes de IA devem respeitar.
            - `docs/SECURITY-BASELINE.md`: controlos, limites e checklist de produção.

            Escolhas: Java %s, arquitectura %s, base de dados %s, perfil de segurança %s.
            Rate limit: %s (máximo %d pedidos / %s; bloqueio %s; Redis %s).
            BCrypt strength: %d. O bean PasswordEncoder está preparado, mas não existe ainda fluxo de login/gestão de utilizadores.
            """.formatted(c.name(), c.javaVersion(), c.architecture(), c.database(), c.securityProfile(),
                    c.rateLimit() ? "activo" : "desactivado", c.rateLimitMaxRequests(), c.rateLimitWindow(),
                    c.rateLimitBanDuration(), c.rateLimit() ? "necessário" : "não necessário", c.bcryptStrength()); }
}
