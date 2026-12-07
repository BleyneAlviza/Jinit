package io.jinit;

import io.jinit.cli.Console;
import io.jinit.cli.Menu;
import io.jinit.domain.ArchitectureOption;
import io.jinit.domain.AuthenticationOption;
import io.jinit.domain.DatabaseOption;
import io.jinit.domain.LoginIdentifierOption;
import io.jinit.domain.PasswordEncoderOption;
import io.jinit.domain.ProjectConfig;
import io.jinit.domain.SecurityProfile;
import io.jinit.diagnostics.Doctor;
import io.jinit.generator.ArchitectureGenerator;
import io.jinit.generator.AuthenticationGenerator;
import io.jinit.infrastructure.initializr.InitializrClient;
import io.jinit.infrastructure.initializr.InitializrMetadataService;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import io.jinit.i18n.UserPreferences;
import io.jinit.toolchain.JavaReleaseCatalog;
import io.jinit.toolchain.JavaToolchainManager;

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
import java.util.Arrays;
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
import io.jinit.validation.ProjectValidator;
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
            "--name", "--package", "--java", "--spring-boot", "--project-language", "--architecture", "--db", "--rate-limit",
            "--output", "--security-profile", "--rate-limit-max", "--rate-limit-window",
            "--rate-limit-ban-duration", "--rate-limit-fail-mode", "--bcrypt-strength", "--docker", "--authentication", "--password-encoder", "--login-identifier",
            "--public-registration", "--access-token-ttl", "--refresh-token-ttl");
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
                    if (!doctorCommand(effective)) System.exit(1);
                }
                case "start" -> {
                    int code = startCommand(effective);
                    if (code != 0) System.exit(code);
                }
                case "config" -> configCommand(effective, preferences);
                case "versions" -> printVersions();
                case "java" -> javaCommand(effective);
                case "add" -> addCommand(effective);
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

    /** Adiciona autenticação a um projecto JInit existente sem sobrescrever ficheiros do utilizador. */
    private static void addCommand(String[] args) throws Exception {
        if (args.length < 2 || !args[1].equals("authentication")) {
            throw new IllegalArgumentException("Uso: jinit add authentication [pasta] [--yes] [--password-encoder bcrypt|argon2id] [--public-registration true|false]");
        }
        Path project = Path.of(".");
        boolean yes = false;
        String encoder = "bcrypt";
        String identifier = "email";
        boolean publicRegistration = false;
        for (int i = 2; i < args.length; i++) {
            switch (args[i]) {
                case "--yes" -> yes = true;
                case "--password-encoder" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("Falta valor para --password-encoder.");
                    encoder = InputNormalizer.normalizeOption(args[i]);
                }
                case "--login-identifier" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("Falta valor para --login-identifier.");
                    identifier = InputNormalizer.normalizeOption(args[i]);
                }
                case "--public-registration" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("Falta valor para --public-registration.");
                    publicRegistration = parseBoolean(args[i], "--public-registration");
                }
                default -> {
                    if (args[i].startsWith("--")) throw new IllegalArgumentException(msg.get("error.invalidOption", args[i]));
                    project = Path.of(args[i]);
                }
            }
        }
        Path root = project.toAbsolutePath().normalize().toRealPath();
        if (!Files.isDirectory(root)) throw new IllegalStateException("A pasta do projecto não existe.");
        Path manifestFile = root.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifestFile) || Files.isSymbolicLink(manifestFile)) {
            throw new IllegalStateException("Não é um projecto JInit: manifesto ausente ou inválido.");
        }
        String manifestText = Files.readString(manifestFile);
        if (!manifest(manifestText, "generator").equals("jinit")) throw new IllegalStateException("Manifesto não pertence ao jinit.");
        if (manifest(manifestText, "authentication").equals("jwt")) {
            System.out.println("Autenticação já está activa neste projecto; nada a fazer.");
            return;
        }
        String database = manifestOrDefault(manifestText, "database", "none");
        if (database.equals("none")) throw new IllegalStateException(msg.get("error.authRequiresDatabase"));
        String packageName = manifest(manifestText, "packageName");
        if (packageName.isEmpty()) throw new IllegalStateException("Manifesto sem packageName; não é possível inferir o package Java.");
        String architecture = manifestOrDefault(manifestText, "architecture", "layered");
        String profile = manifestOrDefault(manifestText, "securityProfile", "standard");
        boolean rateLimit = Boolean.parseBoolean(manifestOrDefault(manifestText, "rateLimit", "false"));
        int maxRequests = Integer.parseInt(manifestOrDefault(manifestText, "rateLimitMaxRequests", "120"));
        int bcryptStrength = Integer.parseInt(manifestOrDefault(manifestText, "bcryptStrength", "12"));

        ProjectConfig config = new ProjectConfig(
                InputNormalizer.orDefault(manifest(manifestText, "name"), root.getFileName().toString()), packageName,
                manifestOrDefault(manifestText, "javaVersion", "21"), architecture, database, profile,
                rateLimit, maxRequests,
                parseDuration(manifestOrDefault(manifestText, "rateLimitWindow", "1m"), "window"),
                parseDuration(manifestOrDefault(manifestText, "rateLimitBanDuration", "15m"), "ban"),
                Boolean.parseBoolean(manifestOrDefault(manifestText, "rateLimitFailOpen", "false")),
                bcryptStrength, root,
                Boolean.parseBoolean(manifestOrDefault(manifestText, "docker", "false")),
                "jwt", encoder, identifier, publicRegistration,
                Duration.ofMinutes(15), Duration.ofDays(7), true);
        validate(config);

        Path securityConfig = findFile(root.resolve("src/main/java"), "SecurityConfig.java");
        if (securityConfig == null || Files.isSymbolicLink(securityConfig)) {
            throw new IllegalStateException("SecurityConfig.java não foi encontrado ou é um link simbólico.");
        }
        String originalSecurity = Files.readString(securityConfig);
        String updatedSecurity = addPublicAuthMatcher(originalSecurity);
        Path pom = root.resolve("pom.xml");
        if (!Files.isRegularFile(pom) || Files.isSymbolicLink(pom)) throw new IllegalStateException("pom.xml ausente ou inválido.");

        Path staging = Files.createTempDirectory("jinit-add-auth-");
        List<Path> created = new ArrayList<>();
        String originalManifest = manifestText;
        String originalPom = Files.readString(pom);
        try {
            AuthenticationGenerator.apply(config, staging);
            List<Path> files;
            try (var walk = Files.walk(staging)) {
                files = walk.filter(Files::isRegularFile).map(staging::relativize).sorted().toList();
            }
            List<Path> conflicts = new ArrayList<>();
            List<Path> additions = new ArrayList<>();
            for (Path relative : files) {
                Path target = root.resolve(relative).normalize();
                if (!target.startsWith(root)) throw new IllegalStateException("Caminho gerado inválido: " + relative);
                ensureNoSymlinkParents(root, target.getParent());
                if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        && (Files.isSymbolicLink(target) || !Files.isRegularFile(target))) {
                    conflicts.add(relative);
                } else if (Files.exists(target)) {
                    if (!Arrays.equals(Files.readAllBytes(target), Files.readAllBytes(staging.resolve(relative)))) conflicts.add(relative);
                } else additions.add(relative);
            }
            System.out.println("Plano: " + additions.size() + " ficheiro(s) novo(s), " + conflicts.size() + " conflito(s).");
            additions.forEach(path -> System.out.println("  + " + path));
            conflicts.forEach(path -> System.out.println("  ! " + path + " (modificado; não será sobrescrito)"));
            if (!conflicts.isEmpty()) throw new IllegalStateException("Conflitos detectados: nada foi alterado.");
            if (!yes && !new Menu(Console.system(), msg).yesNo("Adicionar autenticação?", false)) {
                System.out.println("Operação cancelada. Nenhum ficheiro foi alterado.");
                return;
            }
            // Mutate the POM only after explicit consent. The catch block restores it on any later failure.
            addMavenDependency(root, "org.springframework.boot", "spring-boot-starter-data-jpa", null);
            if (encoder.equals("argon2id")) addMavenDependency(root, "org.bouncycastle", "bcprov-jdk18on", "1.87");
            for (Path relative : additions) {
                Path target = root.resolve(relative).normalize();
                ensureNoSymlinkParents(root, target.getParent());
                Files.createDirectories(target.getParent());
                Files.copy(staging.resolve(relative), target);
                created.add(target);
            }
            Files.writeString(securityConfig, updatedSecurity);
            String updatedManifest = setJsonField(manifestText, "authentication", "\"jwt\"");
            updatedManifest = setJsonField(updatedManifest, "passwordEncoder", "\"" + encoder + "\"");
            updatedManifest = setJsonField(updatedManifest, "loginIdentifier", "\"" + identifier + "\"");
            updatedManifest = setJsonField(updatedManifest, "publicRegistration", Boolean.toString(publicRegistration));
            Files.writeString(manifestFile, updatedManifest);
            doctor(root);
            System.out.println("Autenticação adicionada: " + created.size() + " ficheiro(s) criado(s). Manifesto actualizado.");
        } catch (Exception ex) {
            for (Path path : created) Files.deleteIfExists(path);
            Files.writeString(manifestFile, originalManifest);
            Files.writeString(pom, originalPom);
            Files.writeString(securityConfig, originalSecurity);
            throw ex;
        } finally {
            deleteTree(staging);
        }
    }

    private static String manifest(String text, String key) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"|\""
                + Pattern.quote(key) + "\"\\s*:\\s*([^,\\s}]+)").matcher(text);
        if (!matcher.find()) return "";
        return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
    }

    private static String manifestOrDefault(String json, String key, String fallback) {
        String value = manifest(json, key);
        return value.isBlank() ? fallback : value;
    }

    /** Replaces a JSON scalar or appends a missing key without relying on a fixed manifest schema. */
    private static String setJsonField(String json, String key, String rawJsonValue) {
        Pattern pattern = Pattern.compile("(\"" + Pattern.quote(key) + "\"\\s*:\\s*)(\"(?:\\\\.|[^\"])*\"|true|false|null|-?\\d+)");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) return matcher.replaceFirst(Matcher.quoteReplacement(matcher.group(1) + rawJsonValue));
        int close = json.lastIndexOf('}');
        if (close < 0) throw new IllegalArgumentException("Manifesto JSON inválido.");
        String before = json.substring(0, close).stripTrailing();
        String comma = before.endsWith("{") ? "" : ",";
        return before + comma + "\n  \"" + key + "\": " + rawJsonValue + "\n" + json.substring(close);
    }

    private static String addPublicAuthMatcher(String source) {
        if (source.contains("/api/auth/**")) return source;
        Pattern pattern = Pattern.compile("\\.requestMatchers\\(([^)]*)\\)\\.permitAll\\(\\)");
        Matcher matcher = pattern.matcher(source);
        if (!matcher.find()) throw new IllegalStateException("Não foi encontrado um matcher permitAll seguro em SecurityConfig.java; actualize manualmente antes de continuar.");
        String replacement = ".requestMatchers(" + matcher.group(1) + ", \"/api/auth/**\").permitAll()";
        return matcher.replaceFirst(Matcher.quoteReplacement(replacement));
    }

    private static void ensureNoSymlinkParents(Path root, Path destinationParent) throws IOException {
        if (destinationParent == null || !destinationParent.normalize().startsWith(root)) {
            throw new IllegalStateException("Directório de destino fora da raiz do projecto.");
        }
        Path current = root;
        Path relative = root.relativize(destinationParent.normalize());
        for (Path part : relative) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IllegalStateException("Link simbólico bloqueado no destino: " + current);
            if (Files.exists(current, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(current)) {
                throw new IllegalStateException("Um componente do destino não é directório: " + current);
            }
        }
    }

    private static Path findFile(Path root, String fileName) throws IOException {
        if (!Files.exists(root)) return null;
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(fileName)).findFirst().orElse(null);
        }
    }

    private static void printVersions() throws Exception {
        InitializrMetadataService.Catalog catalog = new InitializrMetadataService().load();
        InitializrClient.Metadata metadata = catalog.metadata();
        JavaToolchainManager.Detection local = JavaToolchainManager.detect();
        int localMajor = local.compilerMajor();
        System.out.println(msg.get("versions.heading"));
        System.out.println(msg.get("versions.boot"));
        for (String version : InitializrMetadataService.sortedBootVersions(metadata.bootVersions())) {
            List<String> markers = new ArrayList<>();
            if (version.equals(catalog.recommendedBoot())) markers.add(msg.get("versions.recommendedBoot"));
            if (version.equals(metadata.defaultBootVersion())) markers.add(msg.get("versions.initializrRecommended"));
            if (InitializrMetadataService.isSnapshot(version)) markers.add(msg.get("versions.snapshot"));
            System.out.println("  Spring Boot " + version + (markers.isEmpty() ? "" : " — " + String.join("; ", markers)));
        }
        System.out.println(msg.get("versions.java"));
        for (String version : sortVersions(metadata.javaVersions(), false)) {
            List<String> markers = new ArrayList<>();
            if (version.equals(catalog.recommendedJava())) markers.add(msg.get("versions.recommended"));
            if (Integer.parseInt(version) == localMajor) markers.add(msg.get("versions.installed"));
            System.out.println("  Java " + version + (markers.isEmpty() ? "" : " — " + String.join("; ", markers)));
        }
        System.out.println(msg.get("versions.recommendedLine", catalog.recommendedJava(), catalog.recommendedBoot()));
        if (localMajor > 0 && !metadata.javaVersions().contains(Integer.toString(localMajor))) {
            System.out.println(msg.get("warning.localJavaUnsupported", Integer.toString(localMajor)));
        }
        try {
            InitializrMetadataService.requireCompatible(catalog.recommendedBoot(), catalog.recommendedJava());
            System.out.println(msg.get("versions.compatibility", catalog.recommendedBoot(), catalog.recommendedJava()));
        } catch (Exception incompatible) {
            System.out.println(msg.get("versions.incompatible", incompatible.getMessage()));
        }
        if (!catalog.ltsFromNetwork()) System.out.println(msg.get("versions.ltsFallback"));
        System.out.println();
        JavaToolchainManager.printCurrent(msg);
        if (metadata.fromCache()) System.out.println(msg.get("warning.cachedMetadata"));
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

    private static void javaCommand(String[] args) throws IOException {
        if (args.length == 2 && args[1].equals("current")) {
            JavaToolchainManager.printCurrent(msg);
            return;
        }
        if (args.length == 2 && args[1].equals("list")) {
            JavaToolchainManager.listInstalled(msg);
            return;
        }
        if (args.length == 3 && args[1].equals("install")) {
            JavaToolchainManager.install(args[2], msg);
            return;
        }
        if ((args.length == 3 || args.length == 4) && args[1].equals("pin")) {
            JavaToolchainManager.pin(args[2], Path.of(args.length == 4 ? args[3] : "."), msg);
            return;
        }
        throw new IllegalArgumentException(msg.get("toolchain.usage"));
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

    /** Diagnóstico com reparações estritamente limitadas a permissões conhecidas. */
    private static boolean doctorCommand(String[] args) throws Exception {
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
                doctor(root);
            } catch (Exception ex) {
                System.err.println("[ERROR] " + safeMessage(ex));
                healthy = false;
            }
        }
        List<Doctor.Result> results = Doctor.check(root);
        printDiagnostics(results);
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
                printDiagnostics(results);
                healthy = hasNoBlockingErrors(results);
            }
        }
        System.out.println("[doctor] " + msg.get(healthy ? "doctor.healthy" : "doctor.unhealthy"));
        return healthy;
    }

    private static void printDiagnostics(List<Doctor.Result> results) {
        for (Doctor.Result result : results) {
            System.out.println("[" + result.status() + "] " + msg.get(result.messageKey(), result.detail()));
        }
    }

    private static boolean hasNoBlockingErrors(List<Doctor.Result> results) {
        return results.stream().noneMatch(result ->
                result.status() == Doctor.Status.ERROR || result.status() == Doctor.Status.CRITICAL);
    }

    /** Arranque guiado: pré-voo, consentimento para .env/Docker e execução do Maven wrapper. */
    private static int startCommand(String[] args) throws Exception {
        boolean yes = false;
        boolean noDocker = false;
        boolean dryRun = false;
        Path project = Path.of(".");
        boolean pathSeen = false;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--yes", "-y" -> yes = true;
                case "--no-docker" -> noDocker = true;
                case "--dry-run" -> dryRun = true;
                default -> {
                    if (args[i].startsWith("--")) throw new IllegalArgumentException(msg.get("start.usage"));
                    if (pathSeen) throw new IllegalArgumentException(msg.get("start.usage"));
                    project = Path.of(args[i]);
                    pathSeen = true;
                }
            }
        }
        Path root = project.toAbsolutePath().normalize();
        Path manifest = root.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifest, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            System.err.println("[jinit] " + msg.get("start.notProject"));
            return 2;
        }
        String manifestText = Files.readString(manifest);
        boolean dockerRequired = manifestText.matches("(?s).*\"docker\"\s*:\s*true.*")
                && (manifestText.matches("(?s).*\"database\"\s*:\s*\"postgres\".*")
                || manifestText.matches("(?s).*\"redis\"\s*:\s*true.*"));
        boolean envMissing = !Files.isRegularFile(root.resolve(".env"), java.nio.file.LinkOption.NOFOLLOW_LINKS);

        if (dryRun) {
            System.out.println("[start] " + msg.get("start.dryRun"));
            if (envMissing) System.out.println("  " + msg.get("start.envPrompt"));
            if (dockerRequired && !noDocker) System.out.println("  docker compose up -d");
            System.out.println("  ./mvnw spring-boot:run");
            return 0;
        }

        if (envMissing) {
            if (!Files.isRegularFile(root.resolve(".env.example"))) {
                System.err.println("[jinit] " + msg.get("diag.envExampleMissing", ".env.example"));
                return 3;
            }
            if (!Files.isRegularFile(root.resolve("scripts/bootstrap-env.sh"))) {
                System.err.println("[jinit] " + msg.get("start.noBootstrap"));
                return 3;
            }
            boolean accepted = yes || new Menu(Console.system(), msg).yesNo(msg.get("start.envPrompt"), true);
            if (!accepted) {
                System.out.println("[start] " + msg.get("start.cancelled"));
                return 3;
            }
            int created = runProcess(root, List.of("bash", "scripts/bootstrap-env.sh"));
            if (created != 0) {
                System.err.println("[jinit] " + msg.get("start.envFailed", Integer.toString(created)));
                return 3;
            }
            System.out.println("[start] " + msg.get("start.envCreated"));
        }

        List<Doctor.Result> results = Doctor.check(root);
        printDiagnostics(results);
        if (!hasNoBlockingErrors(results) && dockerRequired && !noDocker) {
            if (dockerComposeAvailable()) {
                boolean accepted = yes || new Menu(Console.system(), msg).yesNo(msg.get("start.dockerPrompt"), true);
                if (accepted) {
                    System.out.println("[start] " + msg.get("start.dockerStarting"));
                    int started = runProcess(root, List.of("docker", "compose", "up", "-d"));
                    if (started != 0) {
                        System.err.println("[jinit] " + msg.get("start.dockerFailed", Integer.toString(started)));
                        return 3;
                    }
                    System.out.println("[start] " + msg.get("start.waitingForServices"));
                    boolean ready = waitForRequiredServices(root, Duration.ofSeconds(60));
                    if (!ready) System.out.println("[start] " + msg.get("start.servicesTimeout"));
                    results = Doctor.check(root);
                    printDiagnostics(results);
                }
            } else {
                System.err.println("[jinit] " + msg.get("start.dockerUnavailable"));
            }
        }
        if (!hasNoBlockingErrors(results)) {
            System.err.println("[jinit] " + msg.get("start.servicesUnavailable"));
            return 3;
        }
        if (noDocker && dockerRequired) System.out.println("[start] " + msg.get("start.dockerSkipped"));

        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path wrapper = root.resolve(windows ? "mvnw.cmd" : "mvnw");
        if (!Files.isRegularFile(wrapper)) {
            System.err.println("[jinit] " + msg.get("start.noWrapper"));
            return 3;
        }
        System.out.println("[start] " + msg.get("start.running", root.toString()));
        int exit = runProcess(root, List.of(windows ? "mvnw.cmd" : "./mvnw", "spring-boot:run"));
        System.out.println("[start] " + msg.get("start.exit", Integer.toString(exit)));
        return exit;
    }

    private static boolean waitForRequiredServices(Path root, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            List<Doctor.Result> checks = Doctor.checkServiceReadiness(root);
            boolean ready = checks.stream().noneMatch(result ->
                    result.status() == Doctor.Status.ERROR || result.status() == Doctor.Status.CRITICAL);
            if (ready) return true;
            if (System.nanoTime() >= deadline) return false;
            Thread.sleep(1_000);
        }
    }

    private static boolean dockerComposeAvailable() {
        try {
            Process process = new ProcessBuilder("docker", "compose", "version")
                    .redirectErrorStream(true).start();
            try (InputStream stream = process.getInputStream()) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private static int runProcess(Path directory, List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).directory(directory.toFile()).inheritIO().start();
        return process.waitFor();
    }

    private static void create(Map<String, String> options) throws Exception {
        // Reject invalid non-interactive options locally before depending on network access.
        if (options.containsKey("--non-interactive")) validateNonInteractiveOptions(options);
        System.out.println("[Initializr] " + msg.get("progress.metadata"));
        InitializrClient client = new InitializrClient();
        InitializrMetadataService.Catalog catalog = new InitializrMetadataService(client).load();
        InitializrClient.Metadata metadata = catalog.metadata();
        if (metadata.fromCache()) System.out.println(msg.get("warning.cachedMetadata"));
        ProjectConfig config = options.containsKey("--non-interactive")
                ? configFromOptions(options, metadata.defaultJavaVersion(), catalog.recommendedBoot())
                : interactiveConfig(options, metadata, catalog.recommendedBoot());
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
        InitializrMetadataService.requireCompatible(config.springBootVersion(), config.javaVersion());
        Set<String> dependencyCatalog = client.dependencies(metadata, config.springBootVersion());
        InitializrClient.validate(metadata, config.javaVersion(), config.springBootVersion(), dependenciesFor(config), dependencyCatalog);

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
            ProjectValidator.validateInitializrArchive(staging);
            makeExecutable(staging.resolve("mvnw"));
            System.out.println("[3/4] " + msg.get("step.3"));
            applySecureBaseline(config, staging, dependencies);
            System.out.println("[4/4] " + msg.get("step.4"));
            doctor(staging);
            ProjectValidator.validateGenerated(config, staging);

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
        if (!config.docker() && config.usesRedis()) System.out.println(msg.get("next.redisExternal"));
        if (!config.docker() && config.database().equals("postgres")) System.out.println(msg.get("next.postgresExternal"));
        System.out.println("  set -a && . ./.env && set +a");
        System.out.println("  ./mvnw verify");
        System.out.println("  ./mvnw spring-boot:run");
        System.out.println("\n" + msg.get("note.network"));
    }

    private static ProjectConfig interactiveConfig(Map<String, String> options, InitializrClient.Metadata metadata,
                                                   String recommendedBoot) throws IOException {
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
                : menu.select(msg.get("prompt.authentication"), authentications, 1);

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
                accessTokenTtl = parseDuration(ask(scanner, options, "--access-token-ttl",
                        msg.get("prompt.accessTtl"), "15m"), "--access-token-ttl");
                refreshTokenTtl = parseDuration(ask(scanner, options, "--refresh-token-ttl",
                        msg.get("prompt.refreshTtl"), "7d"), "--refresh-token-ttl");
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

        if (!docker && rateLimit && profile.rateLimitStorage().equals("redis")) {
            if (!menu.yesNo(msg.get("prompt.redis.external"), false)) {
                throw new IllegalStateException(msg.get("error.redisNeedsDockerOrExternal"));
            }
        }
        if (!docker && database.id().equals("postgres")) {
            if (!menu.yesNo(msg.get("prompt.postgres.external"), false)) {
                throw new IllegalStateException(msg.get("error.postgresNeedsDockerOrExternal"));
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
                accessTokenTtl, refreshTokenTtl, true, bootVersion, projectLanguage);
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
        ProjectConfig preflight = configFromOptions(options, options.getOrDefault("--java", "21"),
                options.getOrDefault("--spring-boot", "0.0.0"));
        validate(preflight);
    }

    static ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion) {
        return configFromOptions(options, defaultJavaVersion, "0.0.0");
    }

    static ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion, String defaultBootVersion) {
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
                InputNormalizer.normalizeOption(options.getOrDefault("--authentication", "none")),
                InputNormalizer.normalizeOption(options.getOrDefault("--password-encoder", "bcrypt")),
                InputNormalizer.normalizeOption(options.getOrDefault("--login-identifier", "email")),
                parseBoolean(options.getOrDefault("--public-registration", "false"), "--public-registration"),
                parseDuration(options.getOrDefault("--access-token-ttl", "15m"), "--access-token-ttl"),
                parseDuration(options.getOrDefault("--refresh-token-ttl", "7d"), "--refresh-token-ttl"),
                true, options.getOrDefault("--spring-boot", defaultBootVersion),
                options.getOrDefault("--project-language", msg.language().code()));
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

    static void validate(ProjectConfig c) {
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
        if (c.authenticationEnabled()) dependencies.add("data-jpa");
        return dependencies;
    }

    static Map<String, String> initializrParameters(ProjectConfig c, List<String> dependencies,
                                                     InitializrClient.Metadata metadata) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "maven-project");
        params.put("language", "java");
        params.put("packaging", "jar");
        params.put("javaVersion", c.javaVersion());
        params.put("bootVersion", c.springBootVersion());
        params.put("configurationFileFormat", "yaml");
        params.put("version", "0.0.1-SNAPSHOT");
        params.put("groupId", groupIdFromPackage(c.packageName()));
        params.put("artifactId", slug(c.name()));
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
        write(javaRoot.resolve("common/exception/GlobalExceptionHandler.java"), exceptionHandler(c));
        if (c.architecture().equals("layered")) {
            write(javaRoot.resolve("modules/system/PublicController.java"), publicController(c.packageName()));
            write(javaRoot.resolve("modules/system/PrivateController.java"), privateController(c.packageName()));
            write(javaRoot.resolve("modules/system/dto/ExampleRequest.java"), exampleRequest(c.packageName()));
        }
        ArchitectureGenerator.apply(c, root);
        AuthenticationGenerator.apply(c, root);
        write(testRoot.resolve("config/security/JwtKeyRotationTest.java"), jwtRotationTest(c.packageName()));
        write(testRoot.resolve("architecture/SecurityBaselineStructureTest.java"), securityStructureTest(c.packageName(), rateLimitClassName(c), c.usesRedis(), "\"" + c.architecture() + "\""));

        write(root.resolve("src/main/resources/application.yml"), applicationYml(c, dependencies));
        // Initializr may return application.yaml; this generator owns application.yml, so remove the duplicate source.
        Files.deleteIfExists(root.resolve("src/main/resources/application.yaml"));
        Files.deleteIfExists(root.resolve("src/main/resources/application.properties"));
        write(root.resolve("HELP.md"), generatedHelp(c));
        if (c.database().equals("h2")) write(root.resolve("src/main/resources/application-dev.yml"), applicationDevYml(c));
        write(root.resolve("src/test/resources/application.yml"), applicationTestYml(c));
        if (c.passwordEncoder().equals("argon2id")) addMavenDependency(root,
                "org.bouncycastle", "bcprov-jdk18on", "1.87");
        if (c.docker()) {
            write(root.resolve("src/main/resources/application-docker.yml"), applicationDockerYml(c));
            write(root.resolve("Dockerfile"), dockerfile(c));
            write(root.resolve(".dockerignore"), dockerignore());
            write(root.resolve("docs/DOCKER-GUIDE.md"), dockerGuide(c));
        }
        write(root.resolve(".env.example"), envExample(c));
        write(root.resolve(".gitignore"), gitignore());
        if (c.docker()) write(root.resolve("compose.yaml"), compose(c));
        write(root.resolve("scripts/bootstrap-env.sh"), bootstrapEnv(c));
        write(root.resolve("scripts/rotate-jwt-keys.sh"), rotateKeysScript(c));
        write(root.resolve("scripts/package-project.sh"), packageProjectScript(c));
        write(root.resolve("AGENTS.md"), agentsInstructions(c));
        write(root.resolve("SECURITY.md"), securityPolicy(c));
        write(root.resolve("docs/SECURITY-BASELINE.md"), securityDocs(c));
        write(root.resolve("jinit-manifest.json"), manifest(c, dependencies));
        write(root.resolve("README.md"), generatedReadme(c));
        write(root.resolve("README-JINIT.md"), generatedReadme(c));
        makeExecutable(root.resolve("mvnw"));
        makeExecutable(root.resolve("scripts/bootstrap-env.sh"));
        makeExecutable(root.resolve("scripts/rotate-jwt-keys.sh"));
        makeExecutable(root.resolve("scripts/package-project.sh"));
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
        require(JavaReleaseCatalog.recommend(Set.of("17", "21", "25", "27"), "21", Set.of("17", "21", "25")).equals("25"),
                "highest supported Java LTS recommendation"); checks++;
        expectFailure(() -> JavaToolchainManager.install("25-tem;touch /tmp/jinit-injected", msg),
                "SDKMAN candidate rejects shell injection"); checks++;
        require(!msg.get("summary.versions", "21", "4.2.0").contains("%s"),
                "version summary uses localized MessageFormat placeholders"); checks++;
        ProjectConfig selectedVersions = configFromOptions(Map.of("--java", "21", "--spring-boot", "4.1.3", "--project-language", "en"), "25", "4.2.0");
        require(selectedVersions.javaVersion().equals("21") && selectedVersions.springBootVersion().equals("4.1.3")
                && selectedVersions.projectLanguage().equals("en"), "custom Java, Spring Boot and documentation language selection"); checks++;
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
        String legacyManifest = "{\n  \"generator\": \"jinit\",\n  \"database\": \"h2\"\n}";
        String migratedManifest = setJsonField(legacyManifest, "authentication", "\"jwt\"");
        migratedManifest = setJsonField(migratedManifest, "publicRegistration", "false");
        require(manifest(migratedManifest, "authentication").equals("jwt")
                && manifest(migratedManifest, "publicRegistration").equals("false"), "legacy manifest fields are added structurally"); checks++;
        String oldMatcher = "auth.requestMatchers(\"/actuator/health\", \"/api/public/**\").permitAll()";
        require(addPublicAuthMatcher(oldMatcher).contains("/api/auth/**"), "legacy SecurityConfig gains public auth matcher"); checks++;
        expectFailure(() -> parseFailOpen("sometimes"), "invalid fail mode rejected"); checks++;
        expectFailure(() -> configFromOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit-fail-mode", "sometimes"}), "21"), "invalid non-interactive fail mode rejected"); checks++;
        expectFailure(() -> validateNonInteractiveOptions(parseOptions(new String[]{"create", "--non-interactive", "--rate-limit", "maybe"})), "non-interactive preflight rejects invalid boolean before network"); checks++;
        InitializrClient.Metadata sampleMetadata = InitializrClient.parseMetadata("{\"_links\":{\"dependencies\":{\"href\":\"/dependencies{?bootVersion}\"}},\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"17\"},{\"id\":\"21\"},{\"id\":\"25\"}]},\"bootVersion\":{\"default\":\"4.2.0\",\"values\":[{\"id\":\"4.1.3\"},{\"id\":\"4.2.0\"}]},\"dependencies\":{\"values\":[{\"id\":\"web\"},{\"id\":\"validation\"},{\"id\":\"security\"},{\"id\":\"actuator\"},{\"id\":\"oauth2-resource-server\"},{\"id\":\"data-redis\"}]}}");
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

        ProjectConfig standardExternalRedis = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "h2", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), false,
                "jwt", "bcrypt", "email", true, Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "en");
        require(envExample(standardExternalRedis).contains("REDIS_PASSWORD=\n"), "external Redis password is not generated as a random local secret"); checks++;
        require(!bootstrapEnv(standardExternalRedis).contains("redis_password=\"$(openssl rand"), "external Redis password is not overwritten by bootstrap"); checks++;
        require(!generatedReadme(standardExternalRedis).contains("docker compose up -d")
                && generatedReadme(standardExternalRedis).contains("external Redis server"), "README explains external Redis when Docker is disabled"); checks++;
        require(generatedReadme(standardExternalRedis).startsWith("# demo-api — Spring Boot project"), "English project documentation option"); checks++;
        require(manifest(standardExternalRedis, dependenciesFor(standardExternalRedis)).contains("\"springBootVersion\": \"4.2.0\""), "manifest records Spring Boot version"); checks++;

        Path generatedRoot = Files.createTempDirectory("jinit-generated-self-test-");
        try {
            Files.writeString(generatedRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            Files.writeString(generatedRoot.resolve("mvnw"), "#!/usr/bin/env sh\necho wrapper\n", StandardCharsets.UTF_8);
            ProjectConfig disabled = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "none", "custom",
                    false, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."));
            applySecureBaseline(disabled, generatedRoot, dependenciesFor(disabled));
            doctor(generatedRoot);
            require(Files.isExecutable(generatedRoot.resolve("mvnw")), "Maven wrapper marked executable"); checks++;
            String generatedYaml = Files.readString(generatedRoot.resolve("src/main/resources/application.yml"));
            String generatedEnv = Files.readString(generatedRoot.resolve(".env.example"));
            require(Files.readString(generatedRoot.resolve("README.md")).contains("Spring Boot 4.2.0"), "generated README records Spring Boot version"); checks++;
            require(Files.readString(generatedRoot.resolve("README.md")).contains("projecto Spring Boot"), "Portuguese documentation generated by default"); checks++;
            require(!Files.exists(generatedRoot.resolve("src/main/resources/application.yaml"))
                    && Files.readString(generatedRoot.resolve("HELP.md")).contains("Ajuda rápida"),
                    "localized HELP.md generated and duplicate application.yaml removed"); checks++;
            require(!generatedYaml.contains("    redis:") && !generatedEnv.contains("REDIS_PASSWORD"), "disabled Redis omitted from generated files"); checks++;
            require(!Files.exists(generatedRoot.resolve("compose.yaml")), "no compose file when Docker is disabled"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/bootstrap-env.sh")), "generated bootstrap shell syntax"); checks++;
            require(runBashSyntax(generatedRoot.resolve("scripts/rotate-jwt-keys.sh")), "generated key rotation shell syntax"); checks++;
        } finally { deleteTree(generatedRoot); }

        Path authRoot = Files.createTempDirectory("jinit-generated-auth-self-test-");
        try {
            Files.writeString(authRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
            ProjectConfig authConfig = new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "h2", "standard",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), false,
                    "jwt", "bcrypt", "email", true, Duration.ofMinutes(11), Duration.ofDays(7), true);
            applySecureBaseline(authConfig, authRoot, dependenciesFor(authConfig));
            Path javaRoot = authRoot.resolve("src/main/java/ao/demo/api");
            String authService = Files.readString(javaRoot.resolve("modules/auth/service/AuthService.java"));
            String securityConfig = Files.readString(javaRoot.resolve("config/security/SecurityConfig.java"));
            String bootstrap = Files.readString(javaRoot.resolve("modules/auth/service/AdminBootstrapRunner.java"));
            String authRepository = Files.readString(javaRoot.resolve("modules/auth/repository/RefreshTokenRepository.java"));
            String exceptionHandler = Files.readString(javaRoot.resolve("config/security/AuthExceptionHandler.java"));
            String appYaml = Files.readString(authRoot.resolve("src/main/resources/application.yml"));
            String env = Files.readString(authRoot.resolve(".env.example"));
            require(authService.contains("findByTokenHashForUpdate") && authService.contains("revokeAllForUser"),
                    "refresh rotation is locked and disabled accounts revoke all refresh tokens"); checks++;
            require(authService.contains("token.getUserId().equals(authenticatedUserId)")
                    && authService.contains("findByTokenHashForUpdate(hash)"), "logout can only revoke the authenticated user's refresh token"); checks++;
            require(authRepository.contains("PESSIMISTIC_WRITE") && authRepository.contains("findByFamilyIdForUpdate")
                    && authRepository.contains("findByUserIdForUpdate"), "family and user token revocation uses database locks"); checks++;
            require(exceptionHandler.contains("import org.springframework.dao.DataIntegrityViolationException;")
                    && exceptionHandler.contains("@ExceptionHandler(DataIntegrityViolationException.class)"), "generated conflict handler compiles with required import"); checks++;
            require(exceptionHandler.contains("@Order(Ordered.HIGHEST_PRECEDENCE)"),
                    "authentication errors outrank the generic 500 handler"); checks++;
            String jwtDecoder = Files.readString(javaRoot.resolve("config/security/RotatingJwtDecoder.java"));
            require(jwtDecoder.contains("new BadJwtException") && !jwtDecoder.contains("new JwtException"),
                    "invalid JWTs map to 401 authentication failures"); checks++;
            require(Files.exists(authRoot.resolve("src/test/java/ao/demo/api/config/security/JwtNegativeCasesTest.java")),
                    "JWT negative-case tests are generated"); checks++;
            require(!authService.contains("@local.invalid"), "username-only registration does not fabricate an email address"); checks++;
            require(securityConfig.contains("setAuthoritiesClaimName(\"roles\")")
                    && securityConfig.contains("setAuthorityPrefix(\"\")")
                    && securityConfig.contains("jwtAuthenticationConverter"), "JWT roles mapped to ROLE authorities"); checks++;
            require(bootstrap.contains("ConditionalOnProperty"), "one-time admin bootstrap component generated"); checks++;
            require(appYaml.contains("access-expiration: ${JWT_ACCESS_TTL:PT11M}")
                    && appYaml.contains("JWT_ACCESS_TTL:PT11M") && env.contains("JWT_ACCESS_TTL=PT11M")
                    && env.contains("BOOTSTRAP_ADMIN_ENABLED=false"), "JWT TTL and admin bootstrap env examples are consistent"); checks++;
            String testYaml = applicationTestYml(authConfig);
            require(testYaml.contains("access-token-ttl: PT11M") && testYaml.contains("refresh-expiration: PT168H")
                    && testYaml.contains("identifier: email") && testYaml.contains("fail-on-unknown-properties: true"),
                    "generated test profile inherits the selected authentication and token configuration"); checks++;
            require(Files.readString(authRoot.resolve("docs/AUTHENTICATION.md")).contains("/api/auth/login"),
                    "generated authentication documentation matches generated endpoints"); checks++;
        } finally { deleteTree(authRoot); }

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
            ProjectConfig englishDocker = new ProjectConfig("demo-api", "ao.demo.api", "21", "modular", "h2", "development",
                    true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, Path.of("."), true,
                    "jwt", "bcrypt", "email", true, Duration.ofMinutes(15), Duration.ofDays(7), true, "4.2.0", "en");
            Path englishRoot = Files.createTempDirectory("jinit-generated-en-self-test-");
            try {
                Files.writeString(englishRoot.resolve("pom.xml"), "<project/>", StandardCharsets.UTF_8);
                applySecureBaseline(englishDocker, englishRoot, dependenciesFor(englishDocker));
                require(Files.readString(englishRoot.resolve("docs/DOCKER-GUIDE.md")).contains("Generated files:")
                        && Files.readString(englishRoot.resolve("HELP.md")).contains("Project quick help"),
                        "generated English Docker and quick help documentation"); checks++;
            } finally { deleteTree(englishRoot); }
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
    private static void makeExecutable(Path file) throws IOException {
        if (!Files.isRegularFile(file)) return;
        try {
            var permissions = Files.getPosixFilePermissions(file);
            permissions.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(file, permissions);
        } catch (UnsupportedOperationException ex) {
            if (!file.toFile().setExecutable(true, true) && !Files.isExecutable(file)) {
                throw new IOException("Não foi possível tornar executável: " + file, ex);
            }
        }
        if (!Files.isExecutable(file) && !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            throw new IOException("O ficheiro continua sem permissão de execução: " + file);
        }
    }

    private record ProfileDefaults(long maxRequests, Duration window, Duration banDuration) {}

    // ------------------------ Generated application templates ------------------------

    // Delegates mantidos para preservar o contrato interno usado pelos testes e pelo fluxo de criação.
    private static String securityConfig(String p, String filterClass) { return SecurityTemplates.securityConfig(p, filterClass); }
    private static String jwtProperties(String p) { return SecurityTemplates.jwtProperties(p); }
    private static String jwtKeyRing(String p) { return SecurityTemplates.jwtKeyRing(p); }
    static String jwtDecoder(String p) { return SecurityTemplates.jwtDecoder(p); }
    private static String jwtTokenService(String p) { return SecurityTemplates.jwtTokenService(p); }
    private static String rateLimitClassName(ProjectConfig c) { return SecurityTemplates.rateLimitClassName(c); }
    static String inMemoryRateLimitFilter(String p) { return SecurityTemplates.inMemoryRateLimitFilter(p); }
    private static String rateLimitProperties(String p) { return SecurityTemplates.rateLimitProperties(p); }
    private static String rateLimitFilter(String p) { return SecurityTemplates.rateLimitFilter(p); }
    private static String disabledRateLimitFilter(String p) { return SecurityTemplates.disabledRateLimitFilter(p); }
    static String exceptionHandler(ProjectConfig c) { return SecurityTemplates.exceptionHandler(c); }
    private static String publicController(String p) { return SecurityTemplates.publicController(p); }
    private static String privateController(String p) { return SecurityTemplates.privateController(p); }
    private static String exampleRequest(String p) { return SecurityTemplates.exampleRequest(p); }
    private static String jwtRotationTest(String p) { return SecurityTemplates.jwtRotationTest(p); }
    private static String securityStructureTest(String p, String filterClass, boolean redis, String architectureLiteral) {
        return SecurityTemplates.securityStructureTest(p, filterClass, redis, architectureLiteral);
    }

    private static String applicationDevYml(ProjectConfig c) { return ProjectTemplates.applicationDevYml(c); }
    static String applicationDockerYml(ProjectConfig c) { return ProjectTemplates.applicationDockerYml(c); }
    private static String applicationTestYml(ProjectConfig c) { return ProjectTemplates.applicationTestYml(c); }
    private static String dockerfile(ProjectConfig c) { return ProjectTemplates.dockerfile(c); }
    private static String dockerignore() { return ProjectTemplates.dockerignore(); }
    private static String dockerGuide(ProjectConfig c) { return ProjectTemplates.dockerGuide(c); }
    private static void addMavenDependency(Path root, String group, String artifact, String version) throws IOException {
        ProjectTemplates.addMavenDependency(root, group, artifact, version);
    }
    static String applicationYml(ProjectConfig c, List<String> dependencies) { return ProjectTemplates.applicationYml(c, dependencies); }
    static String envExample(ProjectConfig c) { return ProjectTemplates.envExample(c); }
    static String compose(ProjectConfig c) { return ProjectTemplates.compose(c); }
    private static String gitignore() { return ProjectTemplates.gitignore(); }
    static String bootstrapEnv(ProjectConfig c) { return ProjectTemplates.bootstrapEnv(c); }
    static String packageProjectScript(ProjectConfig c) { return ProjectTemplates.packageProjectScript(c); }
    static String rotateKeysScript(ProjectConfig c) { return ProjectTemplates.rotateKeysScript(c); }
    private static String agentsInstructions(ProjectConfig c) { return ProjectTemplates.agentsInstructions(c); }
    private static String securityPolicy(ProjectConfig c) { return ProjectTemplates.securityPolicy(c); }
    private static String securityDocs(ProjectConfig c) { return ProjectTemplates.securityDocs(c); }
    private static String securityDocsPt(ProjectConfig c, String authenticationSection) {
        return ProjectTemplates.securityDocsPt(c, authenticationSection);
    }
    private static String securityDocsEn(ProjectConfig c, String authenticationSection) {
        return ProjectTemplates.securityDocsEn(c, authenticationSection);
    }
    static String manifest(ProjectConfig c, List<String> deps) { return ProjectTemplates.manifest(c, deps); }
    private static String generatedHelp(ProjectConfig c) { return ProjectTemplates.generatedHelp(c); }
    static String generatedReadme(ProjectConfig c) { return ProjectTemplates.generatedReadme(c); }
    private static String generatedReadmePt(ProjectConfig c) { return ProjectTemplates.generatedReadmePt(c); }
    private static String generatedReadmeEn(ProjectConfig c) { return ProjectTemplates.generatedReadmeEn(c); }



}
