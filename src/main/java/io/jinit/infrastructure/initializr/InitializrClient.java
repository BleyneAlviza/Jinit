package io.jinit.infrastructure.initializr;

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
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Cliente dos endpoints oficiais de https://start.spring.io, com cache e limites de segurança. */
public final class InitializrClient {
    public static final String MEDIA_TYPE = "application/vnd.initializr.v2.3+json";
    public static final String USER_AGENT = io.jinit.Brand.COMMAND + "/" + io.jinit.Brand.VERSION;
    private static final int MAX_DOWNLOAD_BYTES = 50 * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 5 * 1024 * 1024;
    private static final long MAX_EXTRACTED_BYTES = 250L * 1024 * 1024;
    private static final long MAX_ENTRY_BYTES = 50L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 10_000;

    public record Metadata(Set<String> javaVersions, Set<String> dependencyIds, Set<String> bootVersions,
                           String defaultJavaVersion, String defaultBootVersion, boolean fromCache) {}

    private final URI root;
    private final Path cacheFile;
    private final Duration cacheTtl;
    private final HttpClient http;

    public InitializrClient() {
        this(URI.create("https://start.spring.io"), defaultCacheFile(), Duration.ofHours(1));
    }

    public InitializrClient(URI root, Path cacheFile, Duration cacheTtl) {
        this.root = root.toString().endsWith("/") ? root : URI.create(root + "/");
        this.cacheFile = cacheFile;
        this.cacheTtl = cacheTtl;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** Obtém metadados da API oficial; usa o catálogo em cache apenas se o serviço estiver indisponível. */
    public Metadata fetch() throws IOException, InterruptedException {
        try {
            String json = get(root.resolve("metadata/client"), MEDIA_TYPE, Duration.ofSeconds(30), MAX_METADATA_BYTES);
            Metadata metadata = parseMetadata(json);
            saveCache(metadata);
            return metadata;
        } catch (IOException | InterruptedException failure) {
            Metadata cached = loadCache();
            if (cached != null) return new Metadata(cached.javaVersions(), cached.dependencyIds(), cached.bootVersions(),
                    cached.defaultJavaVersion(), cached.defaultBootVersion(), true);
            throw new IOException("Não foi possível consultar os metadados do Spring Initializr e não existe cache válido.", failure);
        }
    }

    /** Catálogo de dependências válido para a versão Spring Boot seleccionada. */
    public Set<String> dependencies(Metadata metadata) throws IOException, InterruptedException {
        String boot = metadata.defaultBootVersion();
        try {
            URI uri = URI.create(root.resolve("dependencies") + "?bootVersion=" + encode(boot));
            String json = get(uri, MEDIA_TYPE, Duration.ofSeconds(30), MAX_METADATA_BYTES);
            Set<String> ids = parseDependencies(json);
            if (!ids.isEmpty()) return Set.copyOf(ids);
        } catch (IOException | InterruptedException ignored) {
            // fallback controlado para o catálogo dos metadados gerais
        }
        return metadata.dependencyIds();
    }

    public static void validate(Metadata metadata, String javaVersion, List<String> dependencies, Set<String> catalog) throws IOException {
        if (!metadata.javaVersions().contains(javaVersion)) {
            throw new IOException("Java " + javaVersion + " não está disponível no Spring Initializr. Versões: "
                    + String.join(", ", metadata.javaVersions()));
        }
        List<String> missing = dependencies.stream().filter(dependency -> !catalog.contains(dependency)).toList();
        if (!missing.isEmpty()) throw new IOException("Dependências indisponíveis para Spring Boot "
                + metadata.defaultBootVersion() + ": " + String.join(", ", missing));
    }

    /** Descarrega um ZIP completo com todos os parâmetros suportados pela API oficial. */
    public byte[] download(Map<String, String> parameters) throws IOException, InterruptedException {
        Map<String, String> params = new LinkedHashMap<>(parameters);
        params.putIfAbsent("bootVersion", "4.2.0");
        params.putIfAbsent("configurationFileFormat", "yaml");
        params.putIfAbsent("version", "0.0.1-SNAPSHOT");
        params.putIfAbsent("language", "java");
        params.putIfAbsent("packaging", "jar");
        params.putIfAbsent("type", "maven-project");
        StringBuilder query = new StringBuilder();
        params.forEach((key, value) -> {
            if (query.length() > 0) query.append('&');
            query.append(encode(key)).append('=').append(encode(value == null ? "" : value));
        });
        URI uri = URI.create(root.resolve("starter.zip") + "?" + query);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(90))
                .header("User-Agent", USER_AGENT).header("Accept", "application/zip").GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            long length = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (length > MAX_DOWNLOAD_BYTES) throw new IOException("O ZIP excede o limite de 50 MiB.");
            byte[] bytes = readLimited(body, MAX_DOWNLOAD_BYTES);
            if (response.statusCode() / 100 != 2) {
                throw new IOException("Spring Initializr respondeu HTTP " + response.statusCode() + ": "
                        + trim(new String(bytes, StandardCharsets.UTF_8), 300));
            }
            if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K')
                throw new IOException("A resposta não é um ZIP válido.");
            return bytes;
        }
    }

    private String get(URI uri, String accept, Duration timeout, int maxBytes) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("User-Agent", USER_AGENT).header("Accept", accept).GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            long length = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (length > maxBytes) throw new IOException("Metadados demasiado grandes.");
            byte[] bytes = readLimited(body, maxBytes);
            if (response.statusCode() / 100 != 2)
                throw new IOException("HTTP " + response.statusCode() + " em " + uri);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    public static Metadata parseMetadata(String json) throws IOException {
        String javaSection = jsonSection(json, "javaVersion");
        String dependencySection = jsonSection(json, "dependencies");
        String bootSection = jsonSectionOrEmpty(json, "bootVersion");
        Set<String> javaVersions = jsonIds(javaSection);
        Set<String> dependencies = jsonIds(dependencySection);
        Set<String> bootVersions = jsonIds(bootSection);
        if (javaVersions.isEmpty() || dependencies.isEmpty())
            throw new IOException("Metadados sem versões Java ou dependências reconhecíveis.");
        String defaultJava = jsonString(javaSection, "default");
        if (defaultJava == null || !javaVersions.contains(defaultJava)) defaultJava = highest(javaVersions);
        String defaultBoot = jsonString(bootSection, "default");
        if (defaultBoot == null || defaultBoot.isBlank()) defaultBoot = "4.2.0";
        return new Metadata(Set.copyOf(javaVersions), Set.copyOf(dependencies),
                bootVersions.isEmpty() ? Set.of(defaultBoot) : Set.copyOf(bootVersions),
                defaultJava, defaultBoot, false);
    }

    static Set<String> parseDependencies(String json) throws IOException {
        return jsonIds(jsonSectionOrEmpty(json, "dependencies"));
    }

    private static String jsonSectionOrEmpty(String json, String key) {
        try { return jsonSection(json, key); } catch (IOException ignored) { return ""; }
    }

    private static String jsonSection(String json, String key) throws IOException {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:").matcher(json);
        while (matcher.find()) {
            int start = matcher.end();
            while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
            if (start >= json.length() || (json.charAt(start) != '{' && json.charAt(start) != '[')) continue;
            int objects = 0; int arrays = 0; boolean inString = false; boolean escaped = false;
            for (int i = start; i < json.length(); i++) {
                char ch = json.charAt(i);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (ch == '\\') escaped = true;
                    else if (ch == '"') inString = false;
                    continue;
                }
                if (ch == '"') { inString = true; continue; }
                if (ch == '{') objects++;
                else if (ch == '}') objects--;
                else if (ch == '[') arrays++;
                else if (ch == ']') arrays--;
                if (objects == 0 && arrays == 0) {
                    String section = json.substring(start, i + 1);
                    if (!jsonIds(section).isEmpty() || jsonString(section, "default") != null) return section;
                    break;
                }
            }
        }
        throw new IOException("Metadados sem o campo " + key + " reconhecível.");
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

    private static String highest(Set<String> versions) {
        return versions.stream().max((a, b) -> {
            try { return Integer.compare(Integer.parseInt(a), Integer.parseInt(b)); }
            catch (NumberFormatException ignored) { return a.compareTo(b); }
        }).orElse("21");
    }

    private void saveCache(Metadata metadata) throws IOException {
        if (cacheFile == null) return;
        Files.createDirectories(cacheFile.getParent());
        Path temp = Files.createTempFile(cacheFile.getParent(), "jinit-cache-", ".tmp");
        try {
            StringBuilder json = new StringBuilder("{\n  \"javaVersions\": ").append(array(metadata.javaVersions()))
                    .append(",\n  \"dependencyIds\": ").append(array(metadata.dependencyIds()))
                    .append(",\n  \"bootVersions\": ").append(array(metadata.bootVersions()))
                    .append(",\n  \"defaultJavaVersion\": \"").append(metadata.defaultJavaVersion()).append("\"")
                    .append(",\n  \"defaultBootVersion\": \"").append(metadata.defaultBootVersion()).append("\"")
                    .append(",\n  \"savedAt\": ").append(Instant.now().toEpochMilli()).append("\n}\n");
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            try { Files.move(temp, cacheFile, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temp, cacheFile, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private Metadata loadCache() {
        if (cacheFile == null || !Files.isRegularFile(cacheFile)) return null;
        try {
            String json = Files.readString(cacheFile, StandardCharsets.UTF_8);
            Matcher time = Pattern.compile("\"savedAt\"\\s*:\\s*(\\d+)").matcher(json);
            if (!time.find()) return null;
            long savedAt = Long.parseLong(time.group(1));
            if (Instant.now().toEpochMilli() - savedAt > cacheTtl.toMillis()) return null;
            Set<String> javaVersions = jsonArray(json, "javaVersions");
            Set<String> dependencies = jsonArray(json, "dependencyIds");
            Set<String> bootVersions = jsonArray(json, "bootVersions");
            String defaultJava = jsonString(json, "defaultJavaVersion");
            String defaultBoot = jsonString(json, "defaultBootVersion");
            if (javaVersions.isEmpty() || dependencies.isEmpty() || defaultJava == null || defaultBoot == null) return null;
            return new Metadata(javaVersions, dependencies, bootVersions, defaultJava, defaultBoot, true);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static Set<String> jsonArray(String json, String key) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
        Set<String> values = new LinkedHashSet<>();
        if (matcher.find()) {
            Matcher items = Pattern.compile("\"([^\"]+)\"").matcher(matcher.group(1));
            while (items.find()) values.add(items.group(1));
        }
        return values;
    }

    private static String array(Set<String> values) {
        return "[" + String.join(", ", values.stream().map(value -> "\"" + value + "\"").toList()) + "]";
    }

    private static Path defaultCacheFile() {
        String home = System.getProperty("user.home", ".");
        String xdg = System.getenv("XDG_CACHE_HOME");
        return Path.of(xdg == null || xdg.isBlank() ? Path.of(home, ".cache").toString() : xdg, "jinit", "initializr.json");
    }

    /** Extracção segura: limites de entradas, tamanho total e protecção contra ZIP Slip. */
    public static void extractSafely(byte[] archive, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ZIP_ENTRIES) throw new IOException("O ZIP excede 10.000 entradas.");
                String name = entry.getName();
                if (name == null || name.isBlank() || name.startsWith("/") || name.startsWith("\\"))
                    throw new IOException("Entrada ZIP inválida: " + name);
                Path output = root.resolve(name).normalize();
                if (!output.startsWith(root)) throw new IOException("ZIP Slip detectado: " + name);
                if (entry.isDirectory()) { Files.createDirectories(output); continue; }
                if (entry.getSize() > MAX_ENTRY_BYTES) throw new IOException("Entrada ZIP demasiado grande.");
                Files.createDirectories(output.getParent());
                long written = 0;
                try (var stream = Files.newOutputStream(output, java.nio.file.StandardOpenOption.CREATE_NEW,
                        java.nio.file.StandardOpenOption.WRITE)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        written += read; total += read;
                        if (written > MAX_ENTRY_BYTES || total > MAX_EXTRACTED_BYTES) throw new IOException("ZIP demasiado grande.");
                        stream.write(buffer, 0, read);
                    }
                }
                zip.closeEntry();
            }
        }
    }

    public static byte[] readLimited(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) throw new IOException("Resposta excede o limite de " + maxBytes + " bytes.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }

    private static String trim(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }
}
