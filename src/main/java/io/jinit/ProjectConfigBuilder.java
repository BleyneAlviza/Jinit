package io.jinit;

import io.jinit.cli.Console;
import io.jinit.cli.CheckboxMenu;
import io.jinit.cli.Menu;
import io.jinit.domain.ArchitectureOption;
import io.jinit.domain.AuthenticationOption;
import io.jinit.domain.DatabaseOption;
import io.jinit.domain.LoginIdentifierOption;
import io.jinit.domain.PasswordEncoderOption;
import io.jinit.domain.ProjectConfig;
import io.jinit.domain.ProjectModuleCatalog;
import io.jinit.domain.SecurityProfile;
import io.jinit.infrastructure.initializr.InitializrClient;
import io.jinit.infrastructure.initializr.InitializrMetadataService;
import io.jinit.i18n.Messages;
import io.jinit.toolchain.JavaReleaseCatalog;
import io.jinit.toolchain.JavaToolchainManager;
import io.jinit.validation.InputNormalizer;
import io.jinit.validation.JavaPackageValidator;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

/** Constrói e valida a configuração escolhida pelo utilizador ou recebida pela CLI. */
final class ProjectConfigBuilder {
    private final Messages msg;

    private static final Set<String> VALUE_OPTIONS = Set.of(
            "--name", "--package", "--java", "--spring-boot", "--project-language", "--architecture", "--db", "--rate-limit",
            "--output", "--security-profile", "--rate-limit-max", "--rate-limit-window",
            "--rate-limit-ban-duration", "--rate-limit-fail-mode", "--bcrypt-strength", "--docker", "--authentication", "--password-encoder", "--login-identifier",
            "--public-registration", "--access-token-ttl", "--refresh-token-ttl", "--modules", "--components", "--packages");

    record ProfileDefaults(long maxRequests, Duration window, Duration banDuration) {}

    ProjectConfigBuilder(Messages messages) {
        this.msg = messages;
    }

    ProjectConfig interactiveConfig(Map<String, String> options, InitializrClient.Metadata metadata,
                                                   String recommendedBoot) throws IOException, InterruptedException {
        Scanner scanner = new Scanner(System.in);
        Menu menu = new Menu(Console.system(), msg);
        System.out.println("\n " + msg.get("app.title"));
        System.out.println(" " + msg.get("prompt.intro") + "\n");

        String name = ask(scanner, options, "--name", msg.get("prompt.name"), "secure-api");
        String packageName = ask(scanner, options, "--package", msg.get("prompt.package"),
                "ao.tech360." + slug(name).replace('-', '_'));
        Set<String> ltsVersions;
        boolean ltsLive = true;
        try { ltsVersions = JavaReleaseCatalog.fetchLtsVersions(); }
        catch (Exception unavailable) { ltsVersions = Set.of("17", "21", "25"); ltsLive = false; }
        String recommendedJava = JavaReleaseCatalog.recommend(metadata.javaVersions(), metadata.defaultJavaVersion(), ltsVersions);
        int installedMajor = JavaToolchainManager.detect().compilerMajor();
        String localJava = Integer.toString(installedMajor);
        String javaDefault = metadata.javaVersions().contains(localJava) ? localJava : recommendedJava;
        System.out.println(msg.get("prompt.javaInfo", recommendedJava, javaDefault));
        if (!ltsLive) System.out.println(msg.get("versions.ltsFallback"));
        List<Menu.Option<String>> javaChoices = new ArrayList<>();
        int javaNumber = 1;
        for (String version : sortVersions(metadata.javaVersions(), false)) {
            List<String> notes = new ArrayList<>();
            if (version.equals(recommendedJava)) notes.add(msg.get("versions.recommended"));
            if (version.equals(localJava)) notes.add(msg.get("versions.installed"));
            javaChoices.add(new Menu.Option<>(javaNumber++, "Java " + version,
                    notes.isEmpty() ? msg.get("versions.supported") : String.join("; ", notes), version));
        }
        String javaVersion = options.containsKey("--java") ? options.get("--java")
                : menu.select(msg.get("prompt.java"), javaChoices,
                        Math.max(1, javaChoices.stream().filter(option -> option.value().equals(javaDefault)).mapToInt(Menu.Option::number).findFirst().orElse(1)));
        List<Menu.Option<String>> bootChoices = new ArrayList<>();
        int bootNumber = 1;
        for (String version : InitializrMetadataService.sortedBootVersions(metadata.bootVersions())) {
            List<String> notes = new ArrayList<>();
            if (version.equals(recommendedBoot)) notes.add(msg.get("versions.recommendedBoot"));
            if (version.equals(metadata.defaultBootVersion())) notes.add(msg.get("versions.initializrRecommended"));
            if (InitializrMetadataService.isSnapshot(version)) notes.add(msg.get("versions.snapshot"));
            if (notes.isEmpty()) notes.add(msg.get("versions.supported"));
            bootChoices.add(new Menu.Option<>(bootNumber++, "Spring Boot " + version, String.join("; ", notes), version));
        }
        String bootVersion = options.containsKey("--spring-boot") ? options.get("--spring-boot")
                : menu.select(msg.get("prompt.bootVersion"), bootChoices,
                        Math.max(1, bootChoices.stream().filter(option -> option.value().equals(recommendedBoot)).mapToInt(Menu.Option::number).findFirst().orElse(1)));
        String projectLanguage = options.getOrDefault("--project-language", msg.language().code());
        if (!options.containsKey("--project-language")) {
            List<Menu.Option<String>> languages = List.of(
                    new Menu.Option<>(1, msg.get("projectLanguage.pt"), msg.get("projectLanguage.pt.desc"), "pt"),
                    new Menu.Option<>(2, msg.get("projectLanguage.en"), msg.get("projectLanguage.en.desc"), "en"));
            projectLanguage = menu.select(msg.get("prompt.projectLanguage"), languages, msg.language().code().equals("en") ? 2 : 1);
        }
        if (!metadata.javaVersions().contains(javaVersion)) throw new IllegalArgumentException(msg.get("error.javaUnsupported", javaVersion));
        if (!metadata.bootVersions().contains(bootVersion)) throw new IllegalArgumentException(msg.get("error.bootUnsupported", bootVersion));
        InitializrMetadataService.requireCompatible(bootVersion, javaVersion);
        if (installedMajor > 0 && Integer.parseInt(javaVersion) > installedMajor) {
            System.out.println(msg.get("warning.javaInstallNeeded", javaVersion));
        }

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


        List<Menu.Option<AuthenticationOption>> authentications = new ArrayList<>();
        int authNumber = 1;
        for (AuthenticationOption option : AuthenticationOption.values()) {
            authentications.add(new Menu.Option<>(authNumber++, msg.get(option.titleKey()),
                    msg.get(option.descriptionKey()), option));
        }
        AuthenticationOption authentication = options.containsKey("--authentication")
                ? AuthenticationOption.fromId(InputNormalizer.normalizeOption(options.get("--authentication")))
                : menu.select(msg.get("prompt.authentication"), authentications, 2);

        String passwordEncoder = "bcrypt";
        String loginIdentifier = "email";
        boolean publicRegistration = false;
        Duration accessTokenTtl = Duration.ofMinutes(15);
        Duration refreshTokenTtl = Duration.ofDays(7);
        if (authentication == AuthenticationOption.JWT) {
            List<Menu.Option<PasswordEncoderOption>> encoders = new ArrayList<>();
            int encoderNumber = 1;
            for (PasswordEncoderOption option : PasswordEncoderOption.values()) {
                encoders.add(new Menu.Option<>(encoderNumber++, msg.get(option.titleKey()),
                        msg.get(option.descriptionKey()), option));
            }
            passwordEncoder = options.containsKey("--password-encoder")
                    ? PasswordEncoderOption.fromId(InputNormalizer.normalizeOption(options.get("--password-encoder"))).id()
                    : menu.select(msg.get("prompt.passwordEncoder"), encoders, 1).id();

            List<Menu.Option<LoginIdentifierOption>> identifiers = new ArrayList<>();
            int identifierNumber = 1;
            for (LoginIdentifierOption option : LoginIdentifierOption.values()) {
                identifiers.add(new Menu.Option<>(identifierNumber++, msg.get(option.titleKey()),
                        msg.get(option.descriptionKey()), option));
            }
            loginIdentifier = options.containsKey("--login-identifier")
                    ? LoginIdentifierOption.fromId(InputNormalizer.normalizeOption(options.get("--login-identifier"))).id()
                    : menu.select(msg.get("prompt.loginIdentifier"), identifiers, 1).id();

            publicRegistration = options.containsKey("--public-registration")
                    ? parseBoolean(options.get("--public-registration"), "--public-registration")
                    : menu.yesNo(msg.get("prompt.publicRegistration"), false);
            if (profile.isCustom()) {
                accessTokenTtl = askDuration(scanner, options, "--access-token-ttl",
                        msg.get("prompt.accessTtl"), "15m");
                refreshTokenTtl = askDuration(scanner, options, "--refresh-token-ttl",
                        msg.get("prompt.refreshTtl"), "7d");
            } else {
                if (options.containsKey("--access-token-ttl")) accessTokenTtl = parseDuration(options.get("--access-token-ttl"), "--access-token-ttl");
                if (options.containsKey("--refresh-token-ttl")) refreshTokenTtl = parseDuration(options.get("--refresh-token-ttl"), "--refresh-token-ttl");
            }
        }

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
                window = askDuration(scanner, options, "--rate-limit-window",
                        msg.get("prompt.rateWindow"), defaults.window().toString());
                banDuration = askDuration(scanner, options, "--rate-limit-ban-duration",
                        msg.get("prompt.rateBan"), defaults.banDuration().toString());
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

        if (!docker && rateLimit && profile.rateLimitStorage().equals("redis")) {
            if (!menu.yesNo(msg.get("prompt.redis.external"), false)) {
                throw new IllegalStateException(msg.get("error.redisNeedsDockerOrExternal"));
            }
        }
        if (!docker && List.of("postgres", "mysql").contains(database.id())) {
            boolean mysql = database.id().equals("mysql");
            String promptKey = mysql ? "prompt.mysql.external" : "prompt.postgres.external";
            String errorKey = mysql ? "error.mysqlNeedsDockerOrExternal" : "error.postgresNeedsDockerOrExternal";
            if (!menu.yesNo(msg.get(promptKey), false)) {
                throw new IllegalStateException(msg.get(errorKey));
            }
        }

        Set<String> selectedModules;
        if (options.containsKey("--modules")) {
            selectedModules = ProjectModuleCatalog.expand(ProjectModuleCatalog.parse(options.get("--modules")));
        } else {
            selectedModules = ProjectModuleCatalog.expand(new CheckboxMenu(Console.system(), msg).select(
                    msg.get("prompt.modules"), ProjectModuleCatalog.moduleChoices(msg), Set.of()));
        }
        Set<String> selectedComponents;
        if (options.containsKey("--components")) {
            selectedComponents = ProjectModuleCatalog.parseComponents(options.get("--components"));
        } else {
            selectedComponents = ProjectModuleCatalog.expandComponents(new CheckboxMenu(Console.system(), msg).select(
                    msg.get("prompt.components"), ProjectModuleCatalog.componentChoices(msg),
                    Set.of("controller", "service", "repository", "dto", "entity")));
        }
        Set<String> selectedPackages;
        if (options.containsKey("--packages")) {
            selectedPackages = ProjectModuleCatalog.parsePackages(options.get("--packages"));
        } else {
            // The metadata/client catalogue already belongs to the default Boot version.
            // Other Boot versions need their own catalogue before showing package choices.
            Set<String> versionDependencies;
            if (bootVersion.equals(metadata.defaultBootVersion())) {
                versionDependencies = metadata.dependencyIds();
            } else {
                try {
                    versionDependencies = new InitializrClient().dependencies(metadata, bootVersion);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
            List<ProjectModuleCatalog.Choice> packageChoices =
                    ProjectModuleCatalog.packageChoices(versionDependencies,
                            managedDependencies(database, profile, rateLimit, authentication, selectedModules));
            selectedPackages = packageChoices.isEmpty() ? Set.of()
                    : new CheckboxMenu(Console.system(), msg).select(
                            msg.get("prompt.packages"), packageChoices, Set.of());
        }

        if ((selectedPackages.contains("data-jpa") || authentication == AuthenticationOption.JWT
                || ProjectModuleCatalog.requiresDatabase(selectedModules)) && database.id().equals("none")) {
            List<Menu.Option<DatabaseOption>> jpaDatabaseChoices = new ArrayList<>();
            int number = 1;
            for (DatabaseOption option : DatabaseOption.available()) {
                if (!option.id().equals("none")) {
                    jpaDatabaseChoices.add(new Menu.Option<>(number++, msg.get(option.titleKey()),
                            msg.get(option.descriptionKey()), option));
                }
            }
            int h2Default = jpaDatabaseChoices.stream().filter(option -> option.value().id().equals("h2"))
                    .mapToInt(Menu.Option::number).findFirst().orElse(1);
            database = menu.select(msg.get("prompt.jpaDatabaseRequired"), jpaDatabaseChoices, h2Default);
            if (!docker && List.of("postgres", "mysql").contains(database.id())) {
                boolean mysql = database.id().equals("mysql");
                String promptKey = mysql ? "prompt.mysql.external" : "prompt.postgres.external";
                String errorKey = mysql ? "error.mysqlNeedsDockerOrExternal" : "error.postgresNeedsDockerOrExternal";
                if (!menu.yesNo(msg.get(promptKey), false)) throw new IllegalStateException(msg.get(errorKey));
            }
        }

        String output = ask(scanner, options, "--output", msg.get("prompt.output"), ".");
        System.out.println(msg.get("summary.versions", javaVersion, bootVersion));
        System.out.println(msg.get("summary.projectLanguage", projectLanguage));
        System.out.println(msg.get("summary.profile", msg.get(profile.titleKey())));
        System.out.println(msg.get("summary.authentication", msg.get(authentication.titleKey()),
                passwordEncoder, loginIdentifier, publicRegistration ? msg.get("menu.yes") : msg.get("menu.no")));
        if (rateLimit) {
            System.out.println(msg.get("summary.rateLimit", maxRequests, window, banDuration,
                    msg.get(profile.rateLimitStorage().equals("memory")
                            ? "summary.storage.memory" : "summary.storage.redis")));
        } else {
            System.out.println(msg.get("warning.rateLimit.disabled"));
        }
        return new ProjectConfig(name, packageName, javaVersion, architecture.id(), database.id(), profile.id(),
                rateLimit, maxRequests, window, banDuration, failOpen, bcryptStrength, Path.of(output), docker,
                authentication.id(), passwordEncoder, loginIdentifier, publicRegistration,
                accessTokenTtl, refreshTokenTtl, true, bootVersion, projectLanguage, selectedModules, selectedComponents, selectedPackages);
    }

    private Set<String> managedDependencies(DatabaseOption database, SecurityProfile profile,
                                              boolean rateLimit, AuthenticationOption authentication,
                                              Set<String> selectedModules) {
        Set<String> included = new LinkedHashSet<>(List.of(
                "web", "validation", "security", "actuator", "oauth2-resource-server"));
        switch (database.id()) {
            case "postgres" -> included.addAll(List.of("data-jpa", "postgresql"));
            case "mysql" -> included.addAll(List.of("data-jpa", "mysql"));
            case "h2" -> included.addAll(List.of("data-jpa", "h2"));
            default -> { }
        }
        if (authentication == AuthenticationOption.JWT) included.add("data-jpa");
        if (rateLimit && profile.rateLimitStorage().equals("redis")) included.add("data-redis");
        included.addAll(ProjectModuleCatalog.dependencies(selectedModules));
        return Set.copyOf(included);
    }

    private ArchitectureOption architectureFromOption(String value) {
        ArchitectureOption option = ArchitectureOption.fromId(InputNormalizer.normalizeOption(value));
        if (!option.implemented()) throw new IllegalArgumentException(msg.get("error.invalidArchitecture", option.id()));
        return option;
    }

    private DatabaseOption databaseFromOption(String value) {
        DatabaseOption option = DatabaseOption.fromId(InputNormalizer.normalizeOption(value));
        if (!option.implemented()) throw new IllegalArgumentException(msg.get("error.invalidDatabase", option.id()));
        return option;
    }

    void validateNonInteractiveOptions(Map<String, String> options) {
        ProjectConfig preflight = configFromOptions(options, options.getOrDefault("--java", "21"),
                options.getOrDefault("--spring-boot", "0.0.0"));
        validate(preflight);
    }

    ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion) {
        return configFromOptions(options, defaultJavaVersion, "0.0.0");
    }

    ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion, String defaultBootVersion) {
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
                parseBoolean(options.getOrDefault("--docker", "true"), "--docker"),
                InputNormalizer.normalizeOption(options.getOrDefault("--authentication", "jwt")),
                InputNormalizer.normalizeOption(options.getOrDefault("--password-encoder", "bcrypt")),
                InputNormalizer.normalizeOption(options.getOrDefault("--login-identifier", "email")),
                parseBoolean(options.getOrDefault("--public-registration", "false"), "--public-registration"),
                parseDuration(options.getOrDefault("--access-token-ttl", "15m"), "--access-token-ttl"),
                parseDuration(options.getOrDefault("--refresh-token-ttl", "7d"), "--refresh-token-ttl"),
                true, options.getOrDefault("--spring-boot", defaultBootVersion),
                options.getOrDefault("--project-language", msg.language().code()),
                ProjectModuleCatalog.expand(ProjectModuleCatalog.parse(options.getOrDefault("--modules", ""))),
                ProjectModuleCatalog.parseComponents(options.getOrDefault("--components", "")),
                ProjectModuleCatalog.parsePackages(options.getOrDefault("--packages", "")));
    }

    ProfileDefaults profileDefaults(String profile) {
        SecurityProfile selected = SecurityProfile.fromId(profile);
        return new ProfileDefaults(selected.maxRequests(), selected.window(), selected.banDuration());
    }

    Duration askDuration(Scanner scanner, Map<String, String> options, String flag, String label, String fallback) {
        if (options.containsKey(flag)) return parseDuration(options.get(flag), flag);
        while (true) {
            String value = ask(scanner, options, flag, label, fallback);
            try {
                return parseDuration(value, flag);
            } catch (IllegalArgumentException invalid) {
                System.out.println(invalid.getMessage());
            }
        }
    }

    private String ask(Scanner scanner, Map<String, String> options, String flag, String label, String fallback) {
        if (options.containsKey(flag)) return options.get(flag);
        System.out.print(label + " [" + fallback + "]: ");
        String value = scanner.hasNextLine() ? scanner.nextLine() : "";
        return InputNormalizer.orDefault(value, fallback);
    }

    private String askChoice(Scanner scanner, Map<String, String> options, String flag,
                                    String label, String fallback, List<String> choices) {
        String value = ask(scanner, options, flag, label + " " + choices, fallback).toLowerCase(Locale.ROOT);
        if (!choices.contains(value)) throw new IllegalArgumentException("Opção inválida para " + label + ": " + value);
        return value;
    }

    boolean parseBoolean(String value, String option) {
        if (value.equalsIgnoreCase("true") || value.equalsIgnoreCase("yes") || value.equalsIgnoreCase("on") || value.equals("1")) return true;
        if (value.equalsIgnoreCase("false") || value.equalsIgnoreCase("no") || value.equalsIgnoreCase("off") || value.equals("0")) return false;
        throw new IllegalArgumentException(msg.get("error.invalidBoolean", option));
    }

    boolean parseFailOpen(String value) {
        if (value.equalsIgnoreCase("fail-open")) return true;
        if (value.equalsIgnoreCase("fail-closed")) return false;
        throw new IllegalArgumentException(msg.get("error.invalidFailMode"));
    }

    private int parsePositiveInt(String value, String option) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(msg.get("error.invalidPositiveInt", option));
        }
    }

    Duration parseDuration(String value, String option) {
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

    Map<String, String> parseOptions(String[] args) {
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

    void validate(ProjectConfig c) {
        if (!c.name().matches("[a-zA-Z0-9][a-zA-Z0-9._-]{1,49}")) {
            throw new IllegalArgumentException(msg.get("error.invalidName"));
        }
        JavaPackageValidator.Result packageCheck = JavaPackageValidator.validate(c.packageName());
        if (!packageCheck.valid()) throw new IllegalArgumentException(msg.get("error.invalidPackage", msg.packageProblem(packageCheck)));
        if (!Set.of("pt", "en").contains(c.projectLanguage())) {
            throw new IllegalArgumentException(msg.get("error.projectLanguage"));
        }
        if (c.springBootVersion() == null
                || !c.springBootVersion().matches("\\d+\\.\\d+\\.\\d+(?:[-.][A-Za-z0-9]+)*")) {
            throw new IllegalArgumentException(msg.get("error.invalidBootFormat", String.valueOf(c.springBootVersion())));
        }
        int requestedJava;
        try {
            requestedJava = Integer.parseInt(c.javaVersion());
            if (requestedJava < 17 || requestedJava > 99) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(msg.get("error.invalidJava"));
        }
        if (c.docker() && requestedJava >= 27) {
            throw new IllegalArgumentException(msg.get("error.dockerJavaUnsupported", c.javaVersion()));
        }
        if (!ArchitectureOption.available().stream().anyMatch(option -> option.id().equals(c.architecture()))) {
            throw new IllegalArgumentException(msg.get("error.invalidArchitecture", c.architecture()));
        }
        if (!DatabaseOption.available().stream().anyMatch(option -> option.id().equals(c.database()))) {
            throw new IllegalArgumentException(msg.get("error.invalidDatabase", c.database()));
        }
        profileDefaults(c.securityProfile());
        try { AuthenticationOption.fromId(c.authentication()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException(msg.get("error.invalidAuthentication", c.authentication())); }
        try { PasswordEncoderOption.fromId(c.passwordEncoder()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException(msg.get("error.invalidPasswordEncoder", c.passwordEncoder())); }
        try { LoginIdentifierOption.fromId(c.loginIdentifier()); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException(msg.get("error.invalidLoginIdentifier", c.loginIdentifier())); }
        if (c.authenticationEnabled() && c.database().equals("none")) throw new IllegalArgumentException(msg.get("error.authRequiresDatabase"));
        if (c.publicRegistration() && !c.authenticationEnabled()) throw new IllegalArgumentException(msg.get("error.publicRegistrationRequiresAuth"));
        if (c.authenticationEnabled()) {
            if (c.accessTokenTtl() == null || c.accessTokenTtl().compareTo(Duration.ofMinutes(1)) < 0
                    || c.accessTokenTtl().compareTo(Duration.ofHours(24)) > 0) {
                throw new IllegalArgumentException(msg.get("error.invalidAccessTokenTtl"));
            }
            if (c.refreshTokenTtl() == null || c.refreshTokenTtl().compareTo(Duration.ofHours(1)) < 0
                    || c.refreshTokenTtl().compareTo(Duration.ofDays(90)) > 0) {
                throw new IllegalArgumentException(msg.get("error.invalidRefreshTokenTtl"));
            }
        }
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
        ProjectModuleCatalog.validate(c.selectedModules(), c.selectedComponents());
        ProjectModuleCatalog.validatePackages(c.selectedPackages());
        if (c.selectedPackages().contains("data-jpa") && c.database().equals("none")) {
            throw new IllegalArgumentException(msg.get("error.packageRequiresDatabase"));
        }
        if (c.selectedModules().contains("mfa-totp") && !c.authenticationEnabled()) {
            throw new IllegalArgumentException(msg.get("error.moduleRequiresAuthentication"));
        }
        if (c.selectedModules().contains("payments") && !c.authenticationEnabled()) {
            throw new IllegalArgumentException(msg.get("error.moduleRequiresAuthentication"));
        }
        if (c.selectedModules().contains("account-recovery") && !c.authenticationEnabled()) {
            throw new IllegalArgumentException(msg.get("error.moduleRequiresAuthentication"));
        }
        if (c.selectedModules().contains("webauthn") && !c.authenticationEnabled()) {
            throw new IllegalArgumentException(msg.get("error.moduleRequiresAuthentication"));
        }
        if (ProjectModuleCatalog.requiresDatabase(c.selectedModules()) && c.database().equals("none")) {
            throw new IllegalArgumentException(msg.get("error.moduleRequiresDatabase"));
        }
        if (c.output().toString().isBlank()) throw new IllegalArgumentException(msg.get("error.invalidOutput"));
    }

    /** Packages de segmento único são válidos: o groupId é o próprio package. */
    String groupIdFromPackage(String packageName) {
        int lastDot = packageName.lastIndexOf('.');
        return lastDot > 0 ? packageName.substring(0, lastDot) : packageName;
    }

    List<String> dependenciesFor(ProjectConfig c) {
        List<String> dependencies = new ArrayList<>(List.of("web", "validation", "security", "actuator", "oauth2-resource-server"));
        if (c.usesRedis()) dependencies.add("data-redis");
        switch (c.database()) {
            case "postgres" -> {
                dependencies.add("data-jpa");
                dependencies.add("postgresql");
            }
            case "mysql" -> {
                dependencies.add("data-jpa");
                dependencies.add("mysql");
            }
            case "h2" -> {
                dependencies.add("data-jpa");
                dependencies.add("h2");
            }
            default -> { }
        }
        // H2 remains available as the isolated test database for persistent production databases.
        if (List.of("postgres", "mysql").contains(c.database())) dependencies.add("h2");
        if (c.authenticationEnabled() && !dependencies.contains("data-jpa")) dependencies.add("data-jpa");
        for (String dependency : ProjectModuleCatalog.dependencies(c.selectedModules())) {
            if (!dependencies.contains(dependency)) dependencies.add(dependency);
        }
        for (String dependency : c.selectedPackages()) {
            if (!dependencies.contains(dependency)) dependencies.add(dependency);
        }
        return dependencies;
    }

    Map<String, String> initializrParameters(ProjectConfig c, List<String> dependencies,
                                                     InitializrClient.Metadata metadata) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "maven-project");
        params.put("language", "java");
        params.put("packaging", "jar");
        params.put("javaVersion", c.javaVersion());
        params.put("bootVersion", c.springBootVersion());
        params.put("configurationFileFormat", c.docker() ? "yaml" : "properties");
        params.put("version", "0.0.1-SNAPSHOT");
        params.put("groupId", groupIdFromPackage(c.packageName()));
        params.put("artifactId", slug(c.name()));
        params.put("name", c.name());
        params.put("description", c.name());
        params.put("packageName", c.packageName());
        params.put("dependencies", String.join(",", dependencies));
        return params;
    }

    private static List<String> sortVersions(Set<String> versions, boolean descending) {
        return versions.stream().sorted((left, right) -> {
            String[] a = left.split("[.-]");
            String[] b = right.split("[.-]");
            int length = Math.max(a.length, b.length);
            for (int i = 0; i < length; i++) {
                String av = i < a.length ? a[i] : "0";
                String bv = i < b.length ? b[i] : "0";
                int cmp;
                try { cmp = Integer.compare(Integer.parseInt(av), Integer.parseInt(bv)); }
                catch (NumberFormatException ex) { cmp = av.compareToIgnoreCase(bv); }
                if (cmp != 0) return descending ? -cmp : cmp;
            }
            return 0;
        }).toList();
    }

    private static String slug(String value) {
        String out = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return out.isBlank() ? "project" : out;
    }
}
