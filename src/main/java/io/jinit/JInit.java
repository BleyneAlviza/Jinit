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
import io.jinit.generator.ProjectModuleGenerator;
import io.jinit.generator.GeneratedSourceLocalizer;
import io.jinit.generator.ScaffoldComponentGenerator;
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

    static String manifest(String text, String key) {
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
    static String setJsonField(String json, String key, String rawJsonValue) {
        Pattern pattern = Pattern.compile("(\"" + Pattern.quote(key) + "\"\\s*:\\s*)(\"(?:\\\\.|[^\"])*\"|true|false|null|-?\\d+)");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) return matcher.replaceFirst(Matcher.quoteReplacement(matcher.group(1) + rawJsonValue));
        int close = json.lastIndexOf('}');
        if (close < 0) throw new IllegalArgumentException("Manifesto JSON inválido.");
        String before = json.substring(0, close).stripTrailing();
        String comma = before.endsWith("{") ? "" : ",";
        return before + comma + "\n  \"" + key + "\": " + rawJsonValue + "\n" + json.substring(close);
    }

    static String addPublicAuthMatcher(String source) {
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
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        boolean dockerRequired = manifestText.matches("(?s).*\"docker\"\\s*:\\s*true.*")
                && (manifestText.matches("(?s).*\"database\"\\s*:\\s*\"(postgres|mysql)\".*")
                || manifestText.matches("(?s).*\"redis\"\\s*:\\s*true.*"));
        boolean envMissing = !Files.isRegularFile(root.resolve(".env"), java.nio.file.LinkOption.NOFOLLOW_LINKS);

        if (dryRun) {
            System.out.println("[start] " + msg.get("start.dryRun"));
            if (envMissing) System.out.println("  " + msg.get("start.envPrompt"));
            if (dockerRequired && !noDocker) System.out.println("  docker compose up -d");
            System.out.println(windows ? "  jinit start ." : "  ./mvnw spring-boot:run");
            return 0;
        }

        if (envMissing) {
            if (!Files.isRegularFile(root.resolve(".env.example"))) {
                System.err.println("[jinit] " + msg.get("diag.envExampleMissing", ".env.example"));
                return 3;
            }
            Path bootstrap = root.resolve(windows ? "scripts/bootstrap-env.ps1" : "scripts/bootstrap-env.sh");
            if (!Files.isRegularFile(bootstrap)) {
                System.err.println("[jinit] " + msg.get("start.noBootstrap"));
                return 3;
            }
            boolean accepted = yes || new Menu(Console.system(), msg).yesNo(msg.get("start.envPrompt"), true);
            if (!accepted) {
                System.out.println("[start] " + msg.get("start.cancelled"));
                return 3;
            }
            int created = windows
                    ? runProcess(root, List.of("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "scripts/bootstrap-env.ps1"))
                    : runProcess(root, List.of("bash", "scripts/bootstrap-env.sh"));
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
                    int started = runProjectProcess(root, List.of("docker", "compose", "up", "-d"));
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

        Path wrapper = root.resolve(windows ? "mvnw.cmd" : "mvnw");
        if (!Files.isRegularFile(wrapper)) {
            System.err.println("[jinit] " + msg.get("start.noWrapper"));
            return 3;
        }
        System.out.println("[start] " + msg.get("start.running", root.toString()));
        int exit = windows
                ? runProjectProcess(root, List.of("cmd.exe", "/c", "mvnw.cmd", "spring-boot:run"))
                : runProjectProcess(root, List.of("./mvnw", "spring-boot:run"));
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

    /** Loads generated .env values into a child process without printing secrets or mutating the parent shell. */
    private static int runProjectProcess(Path directory, List<String> command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).inheritIO();
        Path envFile = directory.resolve(".env");
        if (Files.isRegularFile(envFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            Map<String, String> environment = builder.environment();
            for (String line : Files.readAllLines(envFile, StandardCharsets.UTF_8)) {
                String entry = line.strip();
                if (entry.isEmpty() || entry.startsWith("#")) continue;
                int separator = entry.indexOf('=');
                if (separator <= 0) continue;
                String key = entry.substring(0, separator).strip();
                String value = entry.substring(separator + 1).strip();
                if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")))) {
                    value = value.substring(1, value.length() - 1);
                }
                if (key.matches("[A-Za-z_][A-Za-z0-9_]*")) environment.putIfAbsent(key, value);
            }
        }
        return builder.start().waitFor();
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
        boolean windowsHost = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        System.out.println(windowsHost ? "  .\\scripts\\bootstrap-env.ps1" : "  ./scripts/bootstrap-env.sh");
        if (config.docker() && (config.usesRedis() || List.of("postgres", "mysql").contains(config.database()))) System.out.println("  docker compose up -d");
        if (!config.docker() && config.usesRedis()) System.out.println(msg.get("next.redisExternal"));
        if (!config.docker() && List.of("postgres", "mysql").contains(config.database())) {
            String key = config.database().equals("mysql") ? "next.mysqlExternal" : "next.postgresExternal";
            System.out.println(msg.get(key));
        }
        if (windowsHost) {
            System.out.println("  jinit start .");
        } else {
            System.out.println("  set -a && . ./.env && set +a");
            System.out.println("  ./mvnw verify");
            System.out.println("  ./mvnw spring-boot:run");
        }
        System.out.println("\n" + msg.get("note.network"));
    }

    private static ProjectConfigBuilder configBuilder() { return new ProjectConfigBuilder(msg); }

    private static ProjectConfig interactiveConfig(Map<String, String> options, InitializrClient.Metadata metadata,
                                                    String recommendedBoot) throws IOException, InterruptedException {
        return configBuilder().interactiveConfig(options, metadata, recommendedBoot);
    }
    static void validateNonInteractiveOptions(Map<String, String> options) {
        configBuilder().validateNonInteractiveOptions(options);
    }
    static ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion) {
        return configBuilder().configFromOptions(options, defaultJavaVersion);
    }
    static ProjectConfig configFromOptions(Map<String, String> options, String defaultJavaVersion, String defaultBootVersion) {
        return configBuilder().configFromOptions(options, defaultJavaVersion, defaultBootVersion);
    }
    static void validate(ProjectConfig c) { configBuilder().validate(c); }
    static String groupIdFromPackage(String packageName) { return configBuilder().groupIdFromPackage(packageName); }
    static List<String> dependenciesFor(ProjectConfig c) { return configBuilder().dependenciesFor(c); }
    static Map<String, String> initializrParameters(ProjectConfig c, List<String> dependencies,
                                                     InitializrClient.Metadata metadata) {
        return configBuilder().initializrParameters(c, dependencies, metadata);
    }
    static Map<String, String> parseOptions(String[] args) { return configBuilder().parseOptions(args); }
    private static boolean parseBoolean(String value, String option) { return configBuilder().parseBoolean(value, option); }
    private static Duration parseDuration(String value, String option) { return configBuilder().parseDuration(value, option); }

    static void applySecureBaseline(ProjectConfig c, Path root, List<String> dependencies) throws IOException {
        String pkgPath = c.packageName().replace('.', '/');
        Path javaRoot = root.resolve("src/main/java").resolve(pkgPath);
        Path testRoot = root.resolve("src/test/java").resolve(pkgPath);
        Files.createDirectories(javaRoot.resolve("config/security"));
        Files.createDirectories(javaRoot.resolve("common/exception"));
        Files.createDirectories(javaRoot.resolve("modules/system/dto"));
        Files.createDirectories(testRoot.resolve("config/security"));
        Files.createDirectories(testRoot.resolve("architecture"));

        String securityConfiguration = securityConfig(c.packageName(), rateLimitClassName(c));
        if (c.selectedModules().contains("webhooks")) {
            String publicMatchers = ".requestMatchers(\"/actuator/health\", \"/api/public/**\", \"/api/auth/**\").permitAll()";
            String webhookMatchers = ".requestMatchers(\"/actuator/health\", \"/api/public/**\", \"/api/auth/**\", \"/api/webhooks/**\").permitAll()";
            if (!securityConfiguration.contains(publicMatchers)) {
                throw new IOException("Não foi possível permitir webhooks sem alterar a cadeia de segurança esperada.");
            }
            securityConfiguration = securityConfiguration.replace(publicMatchers, webhookMatchers);
        }
        write(javaRoot.resolve("config/security/SecurityConfig.java"), securityConfiguration);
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
        ScaffoldComponentGenerator.apply(c, root);
        ProjectModuleGenerator.apply(c, root);
        AuthenticationGenerator.apply(c, root);
        GeneratedSourceLocalizer.apply(c, root);
        write(testRoot.resolve("config/security/JwtKeyRotationTest.java"), jwtRotationTest(c.packageName()));
        write(testRoot.resolve("architecture/SecurityBaselineStructureTest.java"), securityStructureTest(c.packageName(), rateLimitClassName(c), c.usesRedis(), "\"" + c.architecture() + "\""));

        Path mainResources = root.resolve("src/main/resources");
        if (c.docker()) {
            write(mainResources.resolve("application.yml"), applicationYml(c, dependencies));
            Files.deleteIfExists(mainResources.resolve("application.properties"));
        } else {
            write(mainResources.resolve("application.properties"), ProjectTemplates.applicationProperties(c));
            Files.deleteIfExists(mainResources.resolve("application.yml"));
        }
        Files.deleteIfExists(mainResources.resolve("application.yaml"));
        Files.deleteIfExists(mainResources.resolve("application-dev.yml"));
        Files.deleteIfExists(mainResources.resolve("application-dev.properties"));
        write(root.resolve("HELP.md"), generatedHelp(c));
        if (c.database().equals("h2")) {
            if (c.docker()) write(mainResources.resolve("application-dev.yml"), applicationDevYml(c));
            else write(mainResources.resolve("application-dev.properties"), ProjectTemplates.applicationDevProperties(c));
        }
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
        write(root.resolve("scripts/bootstrap-env.ps1"), bootstrapEnvPs1(c));
        write(root.resolve("scripts/rotate-jwt-keys.sh"), rotateKeysScript(c));
        write(root.resolve("scripts/rotate-jwt-keys.ps1"), rotateKeysPs1(c));
        write(root.resolve("scripts/package-project.sh"), packageProjectScript(c));
        write(root.resolve("scripts/package-project.ps1"), packageProjectPs1(c));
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

    private static void selfTest() throws Exception { SelfTestRunner.run(msg); }

    private static boolean isHelp(String value) { return value.equals("--help") || value.equals("-h") || value.equals("help"); }

    private static void printHelp() {
        System.out.println(msg.get("help.text"));
    }

    static String enc(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    static String slug(String value) {
        String out = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return out.isBlank() ? "project" : out;
    }
    private static String trim(String value, int max) { return value.length() <= max ? value : value.substring(0, max) + "..."; }
    private static String safeMessage(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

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
    static String applicationTestYml(ProjectConfig c) { return ProjectTemplates.applicationTestYml(c); }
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
    static String bootstrapEnvPs1(ProjectConfig c) { return ProjectTemplates.bootstrapEnvPs1(c); }
    static String rotateKeysPs1(ProjectConfig c) { return ProjectTemplates.rotateKeysPs1(c); }
    static String packageProjectPs1(ProjectConfig c) { return ProjectTemplates.packageProjectPs1(c); }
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
