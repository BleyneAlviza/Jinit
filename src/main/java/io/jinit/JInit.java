package io.jinit;

import io.jinit.cli.Console;
import io.jinit.cli.Menu;
import io.jinit.domain.ArchitectureOption;
import io.jinit.domain.DatabaseOption;
import io.jinit.domain.ProjectConfig;
import io.jinit.domain.SecurityProfile;
import io.jinit.diagnostics.Doctor;
import io.jinit.generator.ArchitectureGenerator;
import io.jinit.infrastructure.initializr.InitializrClient;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import io.jinit.i18n.UserPreferences;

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
import io.jinit.validation.InputNormalizer;
import io.jinit.validation.JavaPackageValidator;
import io.jinit.validation.SecurityConfigValidator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * jinit - secure-by-default Spring Boot project initializer.
 * The generator itself uses only the Java 21 standard library.
 */
public final class JInit {
    private static Messages msg = new Messages(Language.PT);
    private static final String INITIALIZR = "https://start.spring.io/starter.zip";
    private static final int MAX_DOWNLOAD_BYTES = 50 * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 5 * 1024 * 1024;
    private static final long MAX_EXTRACTED_BYTES = 250L * 1024 * 1024;
    private static final long MAX_ENTRY_BYTES = 50L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 10_000;
    private static final Set<String> VALUE_OPTIONS = Set.of(
            "--name", "--package", "--java", "--architecture", "--db", "--rate-limit",
            "--output", "--security-profile", "--rate-limit-max", "--rate-limit-window",
            "--rate-limit-ban-duration", "--rate-limit-fail-mode", "--bcrypt-strength", "--docker");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private JInit() {}

    public static void main(String[] args) {
        try {
            UserPreferences preferences = new UserPreferences();
            String[] effective = resolveLanguage(args, preferences);
            if (effective.length == 0 || isHelp(effective[0])) {
                printHelp();
                return;
            }
            switch (effective[0]) {
                case "--version", "-v", "version" -> System.out.println("jinit " + Brand.VERSION);
                case "create", "init" -> create(parseOptions(effective));
                case "doctor", "verify" -> {
                    if (effective.length > 2) throw new IllegalArgumentException("Uso: jinit " + effective[0] + " [pasta]");
                    Path project = effective.length > 1 ? Path.of(effective[1]) : Path.of(".");
                    doctor(project);
                    for (Doctor.Result result : Doctor.check(project)) {
                        System.out.println("[" + result.status() + "] " + msg.get(result.messageKey(), result.detail()));
                    }
                }
                case "config" -> configCommand(effective, preferences);
                case "self-test" -> selfTest();
                default -> {
                    System.err.println(msg.get("error.unknownCommand", effective[0]));
                    printHelp();
                    System.exit(2);
                }
            }
        } catch (Exception e) {
            System.err.println("\n[jinit] " + msg.get("error.label") + " " + safeMessage(e));
            System.err.println(msg.get("error.consult"));
            System.exit(1);
        }
    }

    /** Resolve o idioma antes de qualquer pedido de rede. Precedência: --lang, variável de ambiente, preferência guardada, primeiro arranque. */
    private static String[] resolveLanguage(String[] args, UserPreferences preferences) throws IOException {
        Language explicit = null;
        List<String> remaining = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--lang")) {
                if (++i >= args.length) throw new IllegalArgumentException(msg.get("error.missingValue", "--lang"));
                explicit = Language.fromCode(args[i]);
                if (explicit == null) throw new IllegalArgumentException(msg.get("config.invalid"));
            } else remaining.add(args[i]);
        }
        Language selected = explicit;
        if (selected == null) selected = Language.fromCode(System.getenv("JINIT_LANG"));
        if (selected == null) selected = preferences.savedLanguage();
        String command = remaining.isEmpty() ? "" : remaining.get(0);
        if (selected == null && List.of("create", "init", "doctor", "verify").contains(command)) {
            selected = firstRunLanguage();
            preferences.saveLanguage(selected);
        }
        if (selected == null) selected = Language.PT;
        msg = new Messages(selected);
        return remaining.toArray(String[]::new);
    }

    private static Language firstRunLanguage() throws IOException {
        Console console = Console.system();
        console.println(msg.get("prompt.language"));
        console.println(msg.get("menu.language.pt"));
        console.println(msg.get("menu.language.en"));
        console.print(msg.get("prompt.language.choice") + " ");
        String answer = InputNormalizer.normalize(console.readLine());
        if (answer.isEmpty() || answer.equals("1")) return Language.PT;
        if (answer.equals("2")) return Language.EN;
        Language parsed = Language.fromCode(answer);
        return parsed == null ? Language.PT : parsed;
    }

    private static void configCommand(String[] args, UserPreferences preferences) throws IOException {
        if (args.length == 2 && args[1].equals("language")) {
            Language current = preferences.savedLanguage();
            System.out.println(msg.get("config.current", current == null ? "pt" : current.code()));
            return;
        }
        if (args.length == 4 && args[1].equals("set") && args[2].equals("language")) {
            Language language = Language.fromCode(args[3]);
            if (language == null) throw new IllegalArgumentException(msg.get("config.invalid"));
            preferences.saveLanguage(language);
            System.out.println(msg.get("config.saved", language.code()));
            return;
        }
        throw new IllegalArgumentException("Uso: jinit config language | jinit config set language pt|en");
    }

    private static void create(Map<String, String> options) throws Exception {
        // Reject invalid non-interactive options locally before depending on network access.
        if (options.containsKey("--non-interactive")) validateNonInteractiveOptions(options);
        System.out.println("[Initializr] " + msg.get("progress.metadata"));
        InitializrClient client = new InitializrClient();
        InitializrClient.Metadata metadata = client.fetch();
        if (metadata.fromCache()) System.out.println(msg.get("warning.cachedMetadata"));
        ProjectConfig config = options.containsKey("--non-interactive")
                ? configFromOptions(options, metadata.defaultJavaVersion())
                : interactiveConfig(options, metadata);
        validate(config);
        List<SecurityConfigValidator.Finding> findings = SecurityConfigValidator.validate(config);
        for (SecurityConfigValidator.Finding finding : findings) {
            System.out.println("[" + finding.status() + "] " + msg.get(finding.messageKey(), finding.arguments().toArray()));
        }
        if (SecurityConfigValidator.blocksGeneration(findings)) {
            throw new IllegalArgumentException(msg.get("error.invalidConfiguration"));
        }
        JavaPackageValidator.Result packageResult = JavaPackageValidator.validate(config.packageName());
        if (packageResult.styleWarning()) System.out.println(msg.get("warning.package.single", msg.packageStyleWarning(packageResult.detail())));
        if (!config.rateLimit()) System.out.println(msg.get("warning.rateLimit.disabled"));
        Set<String> catalog = client.dependencies(metadata);
        InitializrClient.validate(metadata, config.javaVersion(), dependenciesFor(config), catalog);

        Path output = config.output().toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path target = output.resolve(config.name()).normalize();
        if (!target.startsWith(output) || target.equals(output)) {
            throw new IllegalArgumentException(msg.get("error.targetInvalid"));
        }
        boolean targetExisted = Files.exists(target);
        if (targetExisted) {
            if (Files.isSymbolicLink(target) || !Files.isDirectory(target)) {
                throw new IllegalStateException("O destino existe e não é uma pasta normal: " + target);
            }
            try (var entries = Files.list(target)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalStateException(msg.get("error.targetExists", target));
                }
            }
        }

        Path staging = Files.createTempDirectory(output, ".jinit-" + config.name() + "-");
        try {
            List<String> dependencies = dependenciesFor(config);
            System.out.println("\n[1/4] " + msg.get("step.1"));
            byte[] archive = client.download(initializrParameters(config, dependencies, metadata));
            System.out.println("[2/4] " + msg.get("step.2"));
            InitializrClient.extractSafely(archive, staging);
            System.out.println("[3/4] " + msg.get("step.3"));
            applySecureBaseline(config, staging, dependencies);
            System.out.println("[4/4] " + msg.get("step.4"));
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

        System.out.println("\n" + msg.get("created", target));
        System.out.println("\n" + msg.get("next.steps"));
        System.out.println("  cd " + config.name());
        System.out.println("  ./scripts/bootstrap-env.sh");
        if (config.docker() && (config.usesRedis() || config.database().equals("postgres"))) System.out.println("  docker compose up -d");
        System.out.println("  set -a && . ./.env && set +a");
        System.out.println("  ./mvnw verify");
        System.out.println("  ./mvnw spring-boot:run");
        System.out.println("\n" + msg.get("note.network"));
    }

    private static ProjectConfig interactiveConfig(Map<String, String> options, InitializrClient.Metadata metadata) throws IOException {
        Scanner scanner = new Scanner(System.in);
        Menu menu = new Menu(Console.system(), msg);
        System.out.println("\n " + msg.get("app.title"));
        System.out.println(" " + msg.get("prompt.intro") + "\n");

        String name = ask(scanner, options, "--name", msg.get("prompt.name"), "secure-api");
        String packageName = ask(scanner, options, "--package", msg.get("prompt.package"),
                "ao.tech360." + slug(name).replace('-', '_'));
        System.out.println("Versões Java disponíveis: " + String.join(", ", metadata.javaVersions().stream()
                .sorted(java.util.Comparator.comparingInt(Integer::parseInt)).toList()));
        String javaVersion = ask(scanner, options, "--java", msg.get("prompt.java"), metadata.defaultJavaVersion());

        List<Menu.Option<ArchitectureOption>> architectures = new ArrayList<>();
        int architectureNumber = 1;
        for (ArchitectureOption option : ArchitectureOption.available()) {
            architectures.add(new Menu.Option<>(architectureNumber++, msg.get(option.titleKey()),
                    msg.get(option.descriptionKey()), option));
        }
        ArchitectureOption architecture = options.containsKey("--architecture")
                ? architectureFromOption(options.get("--architecture"))
                : menu.select(msg.get("prompt.architecture"), architectures, 1);

        List<Menu.Option<DatabaseOption>> databases = new ArrayList<>();
        int databaseNumber = 1;
        for (DatabaseOption option : DatabaseOption.available()) {
            databases.add(new Menu.Option<>(databaseNumber++, msg.get(option.titleKey()),
                    msg.get(option.descriptionKey()), option));
        }
        DatabaseOption database = options.containsKey("--db")
                ? databaseFromOption(options.get("--db"))
                : menu.select(msg.get("prompt.database"), databases, 1);

        List<Menu.Option<SecurityProfile>> profiles = new ArrayList<>();
        int profileNumber = 1;
        for (SecurityProfile option : SecurityProfile.values()) {
            profiles.add(new Menu.Option<>(profileNumber++, msg.get(option.titleKey()),
                    msg.get(option.descriptionKey()), option));
        }
        SecurityProfile profile = options.containsKey("--security-profile")
                ? SecurityProfile.fromId(InputNormalizer.normalizeOption(options.get("--security-profile")))
                : menu.select(msg.get("prompt.profile"), profiles, 2);

        boolean docker = options.containsKey("--docker")
                ? parseBoolean(options.get("--docker"), "--docker")
                : menu.yesNo(msg.get("prompt.docker"), true);

        ProfileDefaults defaults = profileDefaults(profile.id());
        boolean rateLimit = true;
        int maxRequests = (int) defaults.maxRequests();
        Duration window = defaults.window();
        Duration banDuration = defaults.banDuration();
        boolean failOpen = false;
        int bcryptStrength = 12;
        if (profile.isCustom()) {
            rateLimit = options.containsKey("--rate-limit")
                    ? parseBoolean(options.get("--rate-limit"), "--rate-limit")
                    : menu.yesNo(msg.get("prompt.rateLimit"), true);
            if (rateLimit) {
                maxRequests = parsePositiveInt(ask(scanner, options, "--rate-limit-max",
                        msg.get("prompt.rateMax"), Long.toString(defaults.maxRequests())), "--rate-limit-max");
                window = parseDuration(ask(scanner, options, "--rate-limit-window",
                        msg.get("prompt.rateWindow"), defaults.window().toString()), "--rate-limit-window");
                banDuration = parseDuration(ask(scanner, options, "--rate-limit-ban-duration",
                        msg.get("prompt.rateBan"), defaults.banDuration().toString()), "--rate-limit-ban-duration");
                failOpen = options.containsKey("--rate-limit-fail-mode")
                        ? parseFailOpen(options.get("--rate-limit-fail-mode"))
                        : !menu.yesNo(msg.get("prompt.failClosed"), !profile.failClosedRequired());
            }
            bcryptStrength = parsePositiveInt(ask(scanner, options, "--bcrypt-strength",
                    msg.get("prompt.bcrypt"), "12"), "--bcrypt-strength");
        } else {
            if (options.containsKey("--rate-limit")) rateLimit = parseBoolean(options.get("--rate-limit"), "--rate-limit");
            if (options.containsKey("--bcrypt-strength")) {
                bcryptStrength = parsePositiveInt(options.get("--bcrypt-strength"), "--bcrypt-strength");
            }
        }

        String output = ask(scanner, options, "--output", msg.get("prompt.output"), ".");
        System.out.println(msg.get("summary.profile", msg.get(profile.titleKey())));
        if (rateLimit) {
            System.out.println(msg.get("summary.rateLimit", maxRequests, window, banDuration,
                    msg.get(profile.rateLimitStorage().equals("memory")
                            ? "summary.storage.memory" : "summary.storage.redis")));
        } else {
            System.out.println(msg.get("warning.rateLimit.disabled"));
        }
        return new ProjectConfig(name, packageName, javaVersion, architecture.id(), database.id(), profile.id(),
                rateLimit, maxRequests, window, banDuration, failOpen, bcryptStrength, Path.of(output), docker);
    }

    private static ArchitectureOption architectureFromOption(String value) {
        ArchitectureOption option = ArchitectureOption.fromId(InputNormalizer.normalizeOption(value));
        if (!option.implemented()) throw new IllegalArgumentException(msg.get("error.invalidArchitecture", option.id()));
        return option;
    }

    private static DatabaseOption databaseFromOption(String value) {
        DatabaseOption option = DatabaseOption.fromId(InputNormalizer.normalizeOption(value));
        if (!option.implemented()) throw new IllegalArgumentException(msg.get("error.invalidDatabase", option.id()));
        return option;
    }

    private static void validateNonInteractiveOptions(Map<String, String> options) {
        ProjectConfig preflight = configFromOptions(options, options.getOrDefault("--java", "21"));
        validate(preflight);
    }

    private static ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion) {
        String profile = InputNormalizer.normalizeOption(options.getOrDefault("--security-profile", "standard"));
        ProfileDefaults defaults = profileDefaults(profile);
        return new ProjectConfig(
                InputNormalizer.orDefault(options.get("--name"), "secure-api"),
                InputNormalizer.orDefault(options.get("--package"), "ao.tech360.secureapi"),
                InputNormalizer.orDefault(options.get("--java"), defaultJavaVersion),
                InputNormalizer.normalizeOption(options.getOrDefault("--architecture", "layered")),
                InputNormalizer.normalizeOption(options.getOrDefault("--db", "postgres")),
                profile,
                parseBoolean(options.getOrDefault("--rate-limit", "true"), "--rate-limit"),
                parsePositiveInt(options.getOrDefault("--rate-limit-max", Long.toString(defaults.maxRequests())), "--rate-limit-max"),
                parseDuration(options.getOrDefault("--rate-limit-window", defaults.window().toString()), "--rate-limit-window"),
                parseDuration(options.getOrDefault("--rate-limit-ban-duration", defaults.banDuration().toString()), "--rate-limit-ban-duration"),
                parseFailOpen(options.getOrDefault("--rate-limit-fail-mode", "fail-closed")),
                parsePositiveInt(options.getOrDefault("--bcrypt-strength", "12"), "--bcrypt-strength"),
                Path.of(InputNormalizer.orDefault(options.get("--output"), ".")),
                parseBoolean(options.getOrDefault("--docker", "true"), "--docker"));
    }

    private static ProfileDefaults profileDefaults(String profile) {
        SecurityProfile selected = SecurityProfile.fromId(profile);
        return new ProfileDefaults(selected.maxRequests(), selected.window(), selected.banDuration());
    }

    private static String ask(Scanner scanner, Map<String, String> options, String flag, String label, String fallback) {
        if (options.containsKey(flag)) return options.get(flag);
        System.out.print(label + " [" + fallback + "]: ");
        String value = scanner.hasNextLine() ? scanner.nextLine() : "";
        return InputNormalizer.orDefault(value, fallback);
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
        throw new IllegalArgumentException(msg.get("error.invalidBoolean", option));
    }

    private static boolean parseFailOpen(String value) {
        if (value.equalsIgnoreCase("fail-open")) return true;
        if (value.equalsIgnoreCase("fail-closed")) return false;
        throw new IllegalArgumentException(msg.get("error.invalidFailMode"));
    }

    private static int parsePositiveInt(String value, String option) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(msg.get("error.invalidPositiveInt", option));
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
            throw new IllegalArgumentException(msg.get("error.invalidDuration", option));
        }
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            String key = args[i];
            if (!key.startsWith("--")) throw new IllegalArgumentException(msg.get("error.unexpectedArgument", key));
            if (!key.equals("--non-interactive") && !VALUE_OPTIONS.contains(key)) {
                throw new IllegalArgumentException(msg.get("error.invalidOption", key));
            }
            if (result.containsKey(key)) throw new IllegalArgumentException(msg.get("error.duplicateOption", key));
            if (key.equals("--non-interactive")) {
                result.put(key, "true");
            } else {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new IllegalArgumentException(msg.get("error.missingValue", key));
                }
                result.put(key, args[++i]);
            }
        }
        return result;
    }

    private static void validate(ProjectConfig c) {
        if (!c.name().matches("[a-zA-Z0-9][a-zA-Z0-9._-]{1,49}")) {
            throw new IllegalArgumentException(msg.get("error.invalidName"));
        }
        JavaPackageValidator.Result packageCheck = JavaPackageValidator.validate(c.packageName());
        if (!packageCheck.valid()) throw new IllegalArgumentException(msg.get("error.invalidPackage", msg.packageProblem(packageCheck)));
        try {
            int requestedJava = Integer.parseInt(c.javaVersion());
            if (requestedJava < 17 || requestedJava > 99) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(msg.get("error.invalidJava"));
        }
        if (!ArchitectureOption.available().stream().anyMatch(option -> option.id().equals(c.architecture()))) {
            throw new IllegalArgumentException(msg.get("error.invalidArchitecture", c.architecture()));
        }
        if (!DatabaseOption.available().stream().anyMatch(option -> option.id().equals(c.database()))) {
            throw new IllegalArgumentException(msg.get("error.invalidDatabase", c.database()));
        }
        profileDefaults(c.securityProfile());
        if (c.rateLimitMaxRequests() < 1 || c.rateLimitMaxRequests() > 1_000_000) {
            throw new IllegalArgumentException(msg.get("error.invalidRateMax"));
        }
        if (c.rateLimitWindow() == null || c.rateLimitWindow().toMillis() < 1 || c.rateLimitWindow().compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException(msg.get("error.invalidWindow"));
        }
        if (c.rateLimitBanDuration() == null || c.rateLimitBanDuration().toMillis() < 1 || c.rateLimitBanDuration().compareTo(Duration.ofDays(30)) > 0) {
            throw new IllegalArgumentException(msg.get("error.invalidBan"));
        }
        if (c.rateLimit() && c.securityProfile().equals("strict") && c.rateLimitFailOpen()) {
            throw new IllegalArgumentException(msg.get("error.strictFailOpen"));
        }
        if (c.bcryptStrength() < 10 || c.bcryptStrength() > 14) {
            throw new IllegalArgumentException(msg.get("error.invalidBcrypt"));
        }
        if (c.output().toString().isBlank()) throw new IllegalArgumentException(msg.get("error.invalidOutput"));
    }

    /** Packages de segmento único são válidos: o groupId é o próprio package. */
    static String groupIdFromPackage(String packageName) {
        int lastDot = packageName.lastIndexOf('.');
        return lastDot > 0 ? packageName.substring(0, lastDot) : packageName;
    }

    static List<String> dependenciesFor(ProjectConfig c) {
        List<String> dependencies = new ArrayList<>(List.of("web", "validation", "security", "actuator", "oauth2-resource-server"));
        if (c.usesRedis()) dependencies.add("data-redis");
        if (c.database().equals("postgres")) {
            dependencies.add("data-jpa");
            dependencies.add("postgresql");
        }
        if (!c.database().equals("none")) dependencies.add("h2");
        return dependencies;
    }

    static Map<String, String> initializrParameters(ProjectConfig c, List<String> dependencies,
                                                     InitializrClient.Metadata metadata) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "maven-project");
        params.put("language", "java");
        params.put("packaging", "jar");
        params.put("javaVersion", c.javaVersion());
        params.put("bootVersion", metadata.defaultBootVersion());
        params.put("configurationFileFormat", "yaml");
        params.put("version", "0.0.1-SNAPSHOT");
        params.put("groupId", groupIdFromPackage(c.packageName()));
        params.put("artifactId", c.name());
        params.put("name", c.name());
        params.put("description", c.name());
        params.put("packageName", c.packageName());
        params.put("dependencies", String.join(",", dependencies));
        return params;
    }

    private static void applySecureBaseline(ProjectConfig c, Path root, List<String> dependencies) throws IOException {
        String pkgPath = c.packageName().replace('.', '/');
        Path javaRoot = root.resolve("src/main/java").resolve(pkgPath);
        Path testRoot = root.resolve("src/test/java").resolve(pkgPath);
        Files.createDirectories(javaRoot.resolve("config/security"));
        Files.createDirectories(javaRoot.resolve("common/exception"));
        Files.createDirectories(javaRoot.resolve("modules/system/dto"));
        Files.createDirectories(testRoot.resolve("config/security"));
        Files.createDirectories(testRoot.resolve("architecture"));

        write(javaRoot.resolve("config/security/SecurityConfig.java"), securityConfig(c.packageName(), rateLimitClassName(c)));
        write(javaRoot.resolve("config/security/JwtProperties.java"), jwtProperties(c.packageName()));
        write(javaRoot.resolve("config/security/JwtKeyRing.java"), jwtKeyRing(c.packageName()));
        write(javaRoot.resolve("config/security/RotatingJwtDecoder.java"), jwtDecoder(c.packageName()));
        write(javaRoot.resolve("config/security/JwtTokenService.java"), jwtTokenService(c.packageName()));
        write(javaRoot.resolve("config/security/RateLimitProperties.java"), rateLimitProperties(c.packageName()));
        if (c.usesRedis()) {
            write(javaRoot.resolve("config/security/RedisRateLimitFilter.java"), rateLimitFilter(c.packageName()));
        } else if (c.usesInMemoryRateLimit()) {
            write(javaRoot.resolve("config/security/InMemoryRateLimitFilter.java"), inMemoryRateLimitFilter(c.packageName()));
        } else {
            write(javaRoot.resolve("config/security/DisabledRateLimitFilter.java"), disabledRateLimitFilter(c.packageName()));
        }
        write(javaRoot.resolve("common/exception/GlobalExceptionHandler.java"), exceptionHandler(c.packageName()));
        if (c.architecture().equals("layered")) {
            write(javaRoot.resolve("modules/system/PublicController.java"), publicController(c.packageName()));
            write(javaRoot.resolve("modules/system/PrivateController.java"), privateController(c.packageName()));
            write(javaRoot.resolve("modules/system/dto/ExampleRequest.java"), exampleRequest(c.packageName()));
        }
        ArchitectureGenerator.apply(c, root);
        write(testRoot.resolve("config/security/JwtKeyRotationTest.java"), jwtRotationTest(c.packageName()));
        write(testRoot.resolve("architecture/SecurityBaselineStructureTest.java"), securityStructureTest(c.packageName(), rateLimitClassName(c), c.usesRedis(), "\"" + c.architecture() + "\""));

        write(root.resolve("src/main/resources/application.yml"), applicationYml(c, dependencies));
        if (c.database().equals("h2")) write(root.resolve("src/main/resources/application-dev.yml"), applicationDevYml(c));
        write(root.resolve("src/test/resources/application.yml"), applicationTestYml(c));
        if (c.docker()) {
            write(root.resolve("src/main/resources/application-docker.yml"), applicationDockerYml(c));
            write(root.resolve("Dockerfile"), dockerfile());
            write(root.resolve(".dockerignore"), dockerignore());
            write(root.resolve("docs/DOCKER-GUIDE.md"), dockerGuide(c));
        }
        write(root.resolve(".env.example"), envExample(c));
        write(root.resolve(".gitignore"), gitignore());
        if (c.docker()) write(root.resolve("compose.yaml"), compose(c));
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

    static void doctor(Path root) throws IOException {
        Path p = root.toAbsolutePath().normalize();
        List<String> required = List.of(
                "pom.xml", "src/main/resources/application.yml", "AGENTS.md", "SECURITY.md",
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
                case "modular" -> "AuthenticationFacade.java";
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
            Path appConfig = p.resolve("src/main/resources/application.yml");
            if (Files.exists(appConfig)) {
                boolean redisConfigured = Files.readString(appConfig).contains("    redis:");
                if (redisStorage != redisConfigured) missing.add("application.yml inconsistente com o storage do rateLimit");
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

    private static void selfTest() throws Exception {
        int checks = 0;
        require(slug("Gas Express API").equals("gas-express-api"), "slug normalizer"); checks++;
        require(InputNormalizer.normalize(" lumi  ").equals("lumi"), "input whitespace normalization"); checks++;
        require(JavaPackageValidator.validate("lumi").valid(), "single-segment Java package accepted"); checks++;
        require(JavaPackageValidator.validate(" lumi  ").styleWarning(), "style warning for single segment"); checks++;
        require(!JavaPackageValidator.validate(".lumi").valid() && !JavaPackageValidator.validate("ao..lumi").valid()
                && !JavaPackageValidator.validate("ao.class").valid(), "malformed packages rejected"); checks++;
        require(enc("a b").equals("a+b"), "URL encoding"); checks++;
        ProjectConfig standard = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
        validate(standard); checks++;
        require(!dependenciesFor(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).contains("data-redis"),
                "Redis dependency omitted when rate limiting disabled"); checks++;
        String noRedisYaml = applicationYml(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of(".")), List.of());
        require(!noRedisYaml.contains("    redis:"), "Redis application config omitted when disabled"); checks++;
        require(compose(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))).isEmpty(),
                "no compose file when Docker is disabled"); checks++;
        require(profileDefaults("strict").maxRequests() == 60, "strict profile defaults"); checks++;
        require(parseDuration("30s", "test").equals(Duration.ofSeconds(30)), "duration parser"); checks++;
        require(parseBoolean("yes", "test") && !parseBoolean("false", "test"), "strict boolean parser"); checks++;
        expectFailure(() -> parseBoolean("maybe", "--rate-limit"), "invalid boolean rejected"); checks++;
        require(parseFailOpen("fail-closed") == false && parseFailOpen("fail-open"), "fail mode parser"); checks++;
        expectFailure(() -> parseFailOpen("sometimes"), "invalid fail mode rejected"); checks++;
        expectFailure(() -> configFromOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit-fail-mode", "sometimes"}), "21"), "invalid non-interactive fail mode rejected"); checks++;
        expectFailure(() -> validateNonInteractiveOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit", "maybe"})), "non-interactive preflight rejects invalid boolean before network"); checks++;
        InitializrClient.Metadata sampleMetadata = InitializrClient.parseMetadata("{\"_links\":{\"dependencies\":{\"href\":\"/dependencies{?bootVersion}\"}},\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"17\"},{\"id\":\"21\"},{\"id\":\"25\"}]},\"dependencies\":{\"values\":[{\"id\":\"web\"},{\"id\":\"validation\"},{\"id\":\"security\"},{\"id\":\"actuator\"},{\"id\":\"oauth2-resource-server\"},{\"id\":\"data-redis\"}]}}");
        require(sampleMetadata.javaVersions().contains("25") && sampleMetadata.dependencyIds().contains("data-redis") && sampleMetadata.defaultJavaVersion().equals("21"), "Initializr metadata parser/default"); checks++;
        InitializrClient.validate(sampleMetadata, standard.javaVersion(), dependenciesFor(standard), sampleMetadata.dependencyIds());
        // A compact mock verifies unsupported options fail before a project download.
        expectFailure(() -> InitializrClient.validate(sampleMetadata, standard.javaVersion(), List.of("data-jpa"), sampleMetadata.dependencyIds()), "unsupported Initializr dependency rejected"); checks++;
        expectFailure(() -> parseOptions(new String[]{"create", "--unknown", "x"}), "unknown CLI option rejected"); checks++;
        expectFailure(() -> validate(new ProjectConfig("demo-api", "ao.demo.class", "21", "layered", "none", "standard",
                false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."))), "Java keyword rejected in package"); checks++;
        expectFailure(() -> validate(new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "strict",
                true, 60, Duration.ofMinutes(1), Duration.ofMinutes(30), true, 12, Path.of("."))), "strict profile rejects fail-open"); checks++;

        Path safeRoot = Files.createTempDirectory("jinit-self-test-safe-");
        InitializrClient.extractSafely(singleEntryZip("safe.txt", "works"), safeRoot);
        require(Files.readString(safeRoot.resolve("safe.txt")).equals("works"), "ZIP extraction"); checks++;
        deleteTree(safeRoot);

        Path attackRoot = Files.createTempDirectory("jinit-self-test-zip-slip-");
        boolean zipSlipBlocked = false;
        try { InitializrClient.extractSafely(singleEntryZip("../escape.txt", "blocked"), attackRoot); }
        catch (IOException expected) { zipSlipBlocked = true; }
        require(zipSlipBlocked, "ZIP path traversal protection"); checks++;
        deleteTree(attackRoot);

        boolean responseLimitWorks = false;
        try { InitializrClient.readLimited(new java.io.ByteArrayInputStream(new byte[10]), 9); }
        catch (IOException expected) { responseLimitWorks = true; }
        require(responseLimitWorks, "bounded HTTP response reader"); checks++;

        Path generatedRoot = Files.createTempDirectory("jinit-generated-self-test-");
        try {
            Files.writeString(generatedRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            ProjectConfig disabled = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "custom",
                    false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
            applySecureBaseline(disabled, generatedRoot, dependenciesFor(disabled));
            doctor(generatedRoot);
            String generatedYaml = Files.readString(generatedRoot.resolve("src/main/resources/application.yml"));
            String generatedEnv = Files.readString(generatedRoot.resolve(".env.example"));
            require(!generatedYaml.contains("    redis:") && !generatedEnv.contains("REDIS_PASSWORD"), "disabled Redis omitted from generated files"); checks++;
            require(!Files.exists(generatedRoot.resolve("compose.yaml")), "no compose file when Docker is disabled"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/bootstrap-env.sh")), "generated bootstrap shell syntax"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/rotate-jwt-keys.sh")), "generated key rotation shell syntax"); checks++;
        } finally { deleteTree(generatedRoot); }

        Path redisRoot = Files.createTempDirectory("jinit-generated-redis-self-test-");
        try {
            Files.writeString(redisRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            ProjectConfig enabled = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "standard",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true);
            applySecureBaseline(enabled, redisRoot, dependenciesFor(enabled));
            doctor(redisRoot);
            require(Files.readString(redisRoot.resolve("compose.yaml")).contains("  redis:"), "Redis service generated when rate limiting enabled"); checks++;
            require(Files.readString(redisRoot.resolve(".env.example")).contains("REDIS_PASSWORD"), "Redis secret placeholder generated when enabled"); checks++;
            require(Files.exists(redisRoot.resolve("Dockerfile")) && Files.exists(redisRoot.resolve(".dockerignore"))
                    && Files.exists(redisRoot.resolve("docs/DOCKER-GUIDE.md")), "Docker files generated when Docker is enabled"); checks++;
        String generatedSecurityConfig = Files.readString(redisRoot.resolve("src/main/java/ao/demo/api/config/security/SecurityConfig.java"));
        require(generatedSecurityConfig.contains("corsConfigurationSource(allowedOrigins)"), "generated CORS wiring passes allowed origins"); checks++;
        } finally { deleteTree(redisRoot); }
        System.out.println("[self-test] " + msg.get("selftest.pass", checks));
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
        System.out.println(msg.get("help.text"));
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

    private record ProfileDefaults(long maxRequests, Duration window, Duration banDuration) {}

    // ------------------------ Generated application templates ------------------------

    private static String securityConfig(String p, String filterClass) { return """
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
                FilterRegistrationBean<%s> rateLimitFilterRegistration(%s filter) {
                    FilterRegistrationBean<%s> registration = new FilterRegistrationBean<>(filter);
                    registration.setEnabled(false);
                    return registration;
                }

                @Bean
                SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                        %s rateLimitFilter,
                                                        @Value("${security.cors.allowed-origins}") List<String> allowedOrigins) throws Exception {
                    http
                        // CSRF is disabled only because this starter is stateless and uses bearer tokens,
                        // never browser cookies for authentication. Re-enable CSRF for cookie-based auth.
                        .csrf(csrf -> csrf.disable())
                        .cors(cors -> cors.configurationSource(corsConfigurationSource(allowedOrigins)))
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
            """.formatted(p, filterClass, filterClass, filterClass, filterClass); }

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

    private static String rateLimitClassName(ProjectConfig c) {
        if (c == null) return "RateLimitFilter";
        if (c.usesRedis()) return "RedisRateLimitFilter";
        if (c.usesInMemoryRateLimit()) return "InMemoryRateLimitFilter";
        return "DisabledRateLimitFilter";
    }

    static String inMemoryRateLimitFilter(String p) { return """
            package %s.config.security;

            import jakarta.servlet.FilterChain;
            import jakarta.servlet.ServletException;
            import jakarta.servlet.http.HttpServletRequest;
            import jakarta.servlet.http.HttpServletResponse;
            import java.io.IOException;
            import java.util.concurrent.ConcurrentHashMap;
            import org.springframework.http.MediaType;
            import org.springframework.stereotype.Component;
            import org.springframework.web.filter.OncePerRequestFilter;

            /**
             * Development-only fixed-window limiter. It is local to one JVM and is not distributed.
             * Do not use it for horizontally scaled production applications.
             */
            @Component
            public class InMemoryRateLimitFilter extends OncePerRequestFilter {
                private final RateLimitProperties properties;
                private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

                public InMemoryRateLimitFilter(RateLimitProperties properties) {
                    this.properties = properties;
                    if (properties.maxRequests() < 1 || properties.maxRequests() > 1_000_000
                            || properties.window() == null || properties.window().toMillis() < 1
                            || properties.banDuration() == null || properties.banDuration().toMillis() < 1) {
                        throw new IllegalStateException("Configuração de rate limit inválida.");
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
                    String ip = request.getRemoteAddr();
                    long now = System.currentTimeMillis();
                    Window state = windows.compute(ip, (key, current) -> {
                        Window value = current == null || current.resetAt <= now
                                ? new Window(0, now + properties.window().toMillis())
                                : current;
                        if (value.bannedUntil > now) return value;
                        value.count++;
                        if (value.count > properties.maxRequests()) {
                            value.bannedUntil = now + properties.banDuration().toMillis();
                        }
                        return value;
                    });
                    if (windows.size() > 10_000) windows.clear();
                    response.setHeader("X-RateLimit-Limit", Long.toString(properties.maxRequests()));
                    if (state.bannedUntil > now) {
                        response.setStatus(429);
                        response.setHeader("Retry-After", Long.toString(Math.max(1, properties.banDuration().toSeconds())));
                        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                        response.getWriter().write("{\\\"type\\\":\\\"about:blank\\\",\\\"title\\\":\\\"Too Many Requests\\\",\\\"status\\\":429,\\\"detail\\\":\\\"IP temporariamente bloqueado por excesso de pedidos.\\\"}");
                        return;
                    }
                    response.setHeader("X-RateLimit-Remaining",
                            Long.toString(Math.max(0, properties.maxRequests() - state.count)));
                    chain.doFilter(request, response);
                }

                private static final class Window {
                    private long count;
                    private final long resetAt;
                    private long bannedUntil;

                    private Window(long count, long resetAt) {
                        this.count = count;
                        this.resetAt = resetAt;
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
            public class DisabledRateLimitFilter extends OncePerRequestFilter {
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

    private static String securityStructureTest(String p, String filterClass, boolean redis, String architectureLiteral) { return """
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
                private static final boolean REDIS = %s;
                private static final String ARCHITECTURE = %s;

                @Test
                void mandatorySecurityComponentsMustRemainPresent() throws IOException {
                    List<String> required = List.of(
                            "SecurityConfig.java", "JwtProperties.java", "JwtKeyRing.java",
                            "RotatingJwtDecoder.java", "JwtTokenService.java", "GlobalExceptionHandler.java",
                            "%s.java");
                    List<String> files;
                    try (var paths = Files.walk(MAIN)) {
                        files = paths.filter(Files::isRegularFile)
                                .map(path -> path.getFileName().toString()).toList();
                    }
                    required.forEach(name -> assertTrue(files.contains(name), "Missing baseline component: " + name));
                    assertTrue(files.contains(architectureFile(ARCHITECTURE)), "Missing architecture component: " + ARCHITECTURE);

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
                        String source = readSource("%s.java");
                        if (REDIS) assertTrue(source.contains("redis.execute"), "Redis Lua rate limiter must remain active");
                        else assertTrue(source.contains("ConcurrentHashMap"), "In-memory rate limiter must remain active");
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

                private static String architectureFile(String architecture) {
                    return switch (architecture) {
                        case "hexagonal" -> "HealthService.java";
                        case "clean" -> "HealthUseCase.java";
                        case "modular" -> "AuthenticationFacade.java";
                        default -> "SystemService.java";
                    };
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
            """.formatted(p, redis, architectureLiteral, filterClass, filterClass); }

    private static String applicationDevYml(ProjectConfig c) { return """
            # Perfil de desenvolvimento: activo apenas com SPRING_PROFILES_ACTIVE=development.
            spring:
              datasource:
                url: ${DATABASE_URL:jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1}
                username: ${DATABASE_USERNAME:sa}
                password: ${DATABASE_PASSWORD:}
              h2:
                console:
                  enabled: true
                  path: /h2-console
                  settings:
                    web-allow-others: false
            jinit:
              security:
                profile: development
            """; }

    static String applicationDockerYml(ProjectConfig c) {
        StringBuilder yaml = new StringBuilder("""
                # Perfil docker: activo apenas com SPRING_PROFILES_ACTIVE=docker.
                # Nomes de serviço são usados dentro da rede do Compose, nunca "localhost".
                """);
        if (c.database().equals("postgres")) {
            yaml.append("spring:\n  datasource:\n    url: ${DATABASE_URL:jdbc:postgresql://postgres:5432/app_db}\n");
        }
        if (c.usesRedis()) {
            if (c.database().equals("postgres")) yaml.append("  data:\n");
            else yaml.append("spring:\n  data:\n");
            yaml.append("    redis:\n      host: ${REDIS_HOST:redis}\n      port: ${REDIS_PORT:6379}\n      password: ${REDIS_PASSWORD:}\n");
        }
        return yaml.toString();
    }

    private static String applicationTestYml(ProjectConfig c) {
        String h2 = c.database().equals("none") ? "" :
                "spring:\n  datasource:\n    url: jdbc:h2:mem:test_db;DB_CLOSE_DELAY=-1\n" +
                "    driver-class-name: org.h2.Driver\n    username: sa\n    password: \"\"\n" +
                "  jpa:\n    hibernate:\n      ddl-auto: create-drop\n";
        return h2 + """
                # APENAS PARA TESTES: valores fictícios, nunca usar em produção.
                jinit:
                  security:
                    profile: %s
                security:
                  passwords:
                    bcrypt-strength: 10
                  jwt:
                    issuer: https://test.invalid/issuer
                    audience: test-api
                    current-kid: test-key-1
                    current-secret: dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dHR0dA==
                    access-token-ttl: 15m
                  cors:
                    allowed-origins: http://localhost:3000
                  rate-limit:
                    enabled: false
                    max-requests: 120
                    window: 1m
                    ban-duration: 15m
                    fail-open: false
                """.formatted(c.securityProfile());
    }

    private static String dockerfile() { return """
            # Construir: docker build -t app-local .
            FROM maven:3.9-eclipse-temurin-21 AS build
            WORKDIR /workspace
            COPY . .
            RUN mvn -q -DskipTests package

            FROM eclipse-temurin:21-jre-jammy AS runtime
            WORKDIR /app
            RUN groupadd --system app && useradd --system --gid app app
            COPY --from=build /workspace/target/*.jar app.jar
            USER app
            EXPOSE 8080
            ENTRYPOINT ["java", "-jar", "/app/app.jar"]
            """; }

    private static String dockerignore() { return """
            target/
            .git/
            .env
            .env.*
            !.env.example
            *.log
            .idea/
            .vscode/
            """; }

    private static String dockerGuide(ProjectConfig c) {
        StringBuilder text = new StringBuilder("# Docker — ")
                .append(c.name()).append("\n\n");
        text.append("Ficheiros gerados: `compose.yaml`, `Dockerfile`, `.dockerignore`, `.env.example` e `application-docker.yml`.\n\n");
        text.append("## Arranque\n\n```bash\n./scripts/bootstrap-env.sh\ndocker compose up -d\nSPRING_PROFILES_ACTIVE=docker ./mvnw spring-boot:run\n```\n\n");
        if (c.usesRedis()) text.append("Redis (`redis:6379` no interior da rede; `127.0.0.1:6379` no host) é usado pelo limitador distribuído.\n");
        if (c.database().equals("postgres")) text.append("PostgreSQL (`postgres:5432` na rede; `127.0.0.1:5432` no host) usa as variáveis DATABASE_USERNAME e DATABASE_PASSWORD.\n");
        if (c.database().equals("h2")) text.append("H2 não cria contentor. Os dados em memória desaparecem quando a aplicação para.\n");
        text.append("\nA aplicação na pasta do projecto corre no host e usa `localhost`. Dentro do Compose, use o perfil `docker` para usar os nomes de serviço `redis` e `postgres`.\n");
        text.append("\nNão existe `.env` versionado. Nunca comite segredos reais.\n");
        return text.toString();
    }

    static String applicationYml(ProjectConfig c, List<String> dependencies) {
        String datasource = switch (c.database()) {
            case "postgres" -> "  datasource:\n" +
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
                    "          time_zone: UTC\n";
            case "h2" -> "  datasource:\n" +
                    "    url: ${DATABASE_URL:jdbc:h2:mem:app_db;DB_CLOSE_DELAY=-1}\n" +
                    "    username: ${DATABASE_USERNAME:sa}\n" +
                    "    password: ${DATABASE_PASSWORD:}\n" +
                    "  jpa:\n" +
                    "    open-in-view: false\n" +
                    "    hibernate:\n" +
                    "      ddl-auto: update\n" +
                    "  h2:\n" +
                    "    console:\n" +
                    "      enabled: false\n" +
                    "      settings:\n" +
                    "        web-allow-others: false\n";
            default -> "";
        };
        String redis = c.usesRedis()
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
                    rate-limit-storage: %s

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
                """.formatted(c.name(), datasource, redis, c.securityProfile(),
                c.usesRedis() ? "redis" : c.usesInMemoryRateLimit() ? "memory" : "none", c.bcryptStrength(),
                c.name(), c.name(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
                c.rateLimitBanDuration(), c.rateLimitFailOpen());
    }

    static String envExample(ProjectConfig c) {
        String redis = c.usesRedis() ? "REDIS_PORT=6379\nREDIS_PASSWORD=GERADO_PELO_SCRIPT\n" : "";
        String database = c.database().equals("postgres")
                ? "DATABASE_USERNAME=app\nDATABASE_PASSWORD=GERADO_PELO_SCRIPT\n" : "";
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

    static String compose(ProjectConfig c) {
        if (!c.docker()) return "";
        String redis = c.usesRedis() ? """
                  redis:
                    image: redis:7.4-alpine
                    container_name: ${COMPOSE_PROJECT_NAME:-jinit}-redis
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
                      start_period: 10s
                """ : "";
        String postgres = c.database().equals("postgres") ? """
                  postgres:
                    image: postgres:17-alpine
                    container_name: ${COMPOSE_PROJECT_NAME:-jinit}-postgres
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
                      start_period: 10s
                """ : "";
        String services = redis.isEmpty() && postgres.isEmpty() ? "services: {}\n" : "services:\n" + redis + postgres;
        List<String> volumeNames = new ArrayList<>();
        if (c.usesRedis()) volumeNames.add("  redis_data:");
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

    private static String bootstrapEnv(ProjectConfig c) {
        String redisSecret = c.usesRedis()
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

    private static String agentsInstructions(ProjectConfig c) { return """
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

    private static String securityDocs(ProjectConfig c) { return """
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

    static String manifest(ProjectConfig c, List<String> deps) { return """
            {
              "generator": "jinit",
              "generatorVersion": "%s",
              "javaVersion": "%s",
              "build": "maven",
              "architecture": "%s",
              "database": "%s",
              "docker": %s,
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
              "rateLimitStorage": "%s",
              "dependencies": [%s]
            }
            """.formatted(Brand.VERSION, c.javaVersion(), c.architecture(), c.database(), c.docker(), c.securityProfile(),
            c.bcryptStrength(), c.rateLimit(), c.rateLimitMaxRequests(), c.rateLimitWindow(),
            c.rateLimitBanDuration(), c.rateLimitFailOpen(), c.usesRedis(),
            c.usesRedis() ? "redis" : c.usesInMemoryRateLimit() ? "memory" : "none",
            deps.stream().map(s -> "\"" + s + "\"").reduce((a, b) -> a + ", " + b).orElse("")); }

    private static String generatedReadme(ProjectConfig c) { return """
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
