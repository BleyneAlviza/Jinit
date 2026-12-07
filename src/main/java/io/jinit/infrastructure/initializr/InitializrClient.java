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
import java.util.HashSet;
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
    private final Duration metadataTimeout;
    private final Duration downloadTimeout;

    public InitializrClient() {
        this(URI.create("https://start.spring.io"), defaultCacheFile(), Duration.ofHours(1));
    }

    public InitializrClient(URI root, Path cacheFile, Duration cacheTtl) {
        this(root, cacheFile, cacheTtl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build());
    }

    /** Injection point for deterministic HTTP and timeout tests. */
    public InitializrClient(URI root, Path cacheFile, Duration cacheTtl, HttpClient http) {
        this(root, cacheFile, cacheTtl, http, Duration.ofSeconds(30), Duration.ofSeconds(90));
    }

    public InitializrClient(URI root, Path cacheFile, Duration cacheTtl, HttpClient http,
                            Duration metadataTimeout, Duration downloadTimeout) {
        this.root = root.toString().endsWith("/") ? root : URI.create(root + "/");
        this.cacheFile = cacheFile;
        this.cacheTtl = cacheTtl;
        this.http = http;
        this.metadataTimeout = metadataTimeout;
        this.downloadTimeout = downloadTimeout;
    }

    /** Obtém metadados da API oficial; usa o catálogo em cache apenas se o serviço estiver indisponível. */
    public Metadata fetch() throws IOException, InterruptedException {
        try {
            String json = get(root.resolve("metadata/client"), MEDIA_TYPE, metadataTimeout, MAX_METADATA_BYTES);
            Metadata metadata = parseMetadata(json);
            try {
                saveCache(metadata);
            } catch (IOException ignored) {
                // A read-only or full cache directory must not prevent a valid generation.
            }
            return metadata;
        } catch (IOException | InterruptedException failure) {
            if (failure instanceof InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            }
            Metadata cached = loadCache();
            if (cached != null) return new Metadata(cached.javaVersions(), cached.dependencyIds(), cached.bootVersions(),
                    cached.defaultJavaVersion(), cached.defaultBootVersion(), true);
            throw new IOException("Não foi possível consultar os metadados do Spring Initializr e não existe cache válido: "
                    + failure.getMessage(), failure);
        }
    }

    /** Catálogo de dependências válido para a versão Spring Boot seleccionada. */
    public Set<String> dependencies(Metadata metadata) throws IOException, InterruptedException {
        return dependencies(metadata, metadata.defaultBootVersion());
    }

    public Set<String> dependencies(Metadata metadata, String bootVersion) throws IOException, InterruptedException {
        if (!metadata.bootVersions().contains(bootVersion)) {
            throw new IOException("Spring Boot " + bootVersion + " não está disponível no Spring Initializr.");
        }
        String boot = bootVersion;
        try {
            URI uri = URI.create(root.resolve("dependencies") + "?bootVersion=" + encode(boot));
            String json = get(uri, MEDIA_TYPE, metadataTimeout, MAX_METADATA_BYTES);
            Set<String> ids = parseDependencies(json);
            if (!ids.isEmpty()) return Set.copyOf(ids);
        } catch (IOException | InterruptedException failure) {
            if (!bootVersion.equals(metadata.defaultBootVersion())) {
                if (failure instanceof InterruptedException interrupted) throw interrupted;
                throw new IOException("Não foi possível validar as dependências para Spring Boot " + bootVersion + ".", failure);
            }
            // Para a versão predefinida, o catálogo geral vem do mesmo metadata/client.
        }
        return metadata.dependencyIds();
    }

    public static void validate(Metadata metadata, String javaVersion, List<String> dependencies, Set<String> catalog) throws IOException {
        validate(metadata, javaVersion, metadata.defaultBootVersion(), dependencies, catalog);
    }

    public static void validate(Metadata metadata, String javaVersion, String bootVersion,
                                List<String> dependencies, Set<String> catalog) throws IOException {
        if (!metadata.javaVersions().contains(javaVersion)) {
            throw new IOException("Java " + javaVersion + " não está disponível no Spring Initializr. Versões: "
                    + String.join(", ", metadata.javaVersions()));
        }
        if (!metadata.bootVersions().contains(bootVersion)) {
            throw new IOException("Spring Boot " + bootVersion + " não está disponível. Versões: "
                    + String.join(", ", metadata.bootVersions()));
        }
        List<String> missing = dependencies.stream().filter(dependency -> !catalog.contains(dependency)).toList();
        if (!missing.isEmpty()) throw new IOException("Dependências indisponíveis para Spring Boot "
                + bootVersion + ": " + String.join(", ", missing));
    }

    /** Descarrega um ZIP completo com todos os parâmetros suportados pela API oficial. */
    public byte[] download(Map<String, String> parameters) throws IOException, InterruptedException {
        Map<String, String> params = new LinkedHashMap<>(parameters);
        if (!params.containsKey("bootVersion") || params.get("bootVersion").isBlank()) {
            throw new IOException("A versão Spring Boot deve ser obtida dos metadados do Initializr.");
        }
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
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(downloadTimeout)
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
                throw new IOException("HTTP " + response.statusCode() + " em " + uri + ": "
                        + trim(new String(bytes, StandardCharsets.UTF_8), 300));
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
        if (defaultBoot == null || defaultBoot.isBlank()) {
            throw new IOException("Metadados sem uma versão Spring Boot predefinida.");
        }
        if (bootVersions.isEmpty()) bootVersions = Set.of(defaultBoot);
        if (!bootVersions.contains(defaultBoot)) throw new IOException("A versão Spring Boot predefinida não consta do catálogo.");
        return new Metadata(Set.copyOf(javaVersions), Set.copyOf(dependencies), Set.copyOf(bootVersions),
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

    /**
     * Validates the ZIP central directory before extraction. This catches duplicate entries,
     * symbolic links, absolute paths, traversal and declared size violations that the streaming
     * extractor alone cannot see.
     */
    public static void validateArchive(byte[] archive) throws IOException {
        if (archive == null || archive.length < 22) throw new IOException("A resposta não é um ZIP válido.");
        int eocd = findEndOfCentralDirectory(archive);
        if (eocd < 0) throw new IOException("O ZIP não contém um directório central válido.");
        int entries = readU16(archive, eocd + 10);
        long centralSize = readU32(archive, eocd + 12);
        long centralOffset = readU32(archive, eocd + 16);
        if (entries < 1) throw new IOException("O ZIP está vazio.");
        if (entries > MAX_ZIP_ENTRIES) throw new IOException("O ZIP excede 10.000 entradas.");
        if (centralOffset == 0xFFFFFFFFL || centralSize == 0xFFFFFFFFL || centralOffset + centralSize > archive.length) {
            throw new IOException("O ZIP usa ZIP64 ou tem um directório central inválido.");
        }
        int position = (int) centralOffset;
        Set<String> names = new HashSet<>();
        long total = 0;
        for (int i = 0; i < entries; i++) {
            if (position + 46 > archive.length || readU32(archive, position) != 0x02014b50L) {
                throw new IOException("O directório central do ZIP está corrompido.");
            }
            int versionMadeBy = readU16(archive, position + 4);
            long compressed = readU32(archive, position + 20);
            long uncompressed = readU32(archive, position + 24);
            int nameLength = readU16(archive, position + 28);
            int extraLength = readU16(archive, position + 30);
            int commentLength = readU16(archive, position + 32);
            long externalAttributes = readU32(archive, position + 38);
            long localOffset = readU32(archive, position + 42);
            int next = position + 46 + nameLength + extraLength + commentLength;
            if (nameLength < 1 || next > archive.length) throw new IOException("Entrada ZIP truncada.");
            String name = new String(archive, position + 46, nameLength, StandardCharsets.UTF_8);
            validateEntryName(name);
            if (compressed == 0xFFFFFFFFL || uncompressed == 0xFFFFFFFFL || localOffset == 0xFFFFFFFFL) {
                throw new IOException("O ZIP usa ZIP64, que não é suportado.");
            }
            int hostSystem = (versionMadeBy >>> 8) & 0xFF;
            int unixMode = (int) ((externalAttributes >>> 16) & 0xFFFF);
            if (hostSystem == 3 && (unixMode & 0170000) == 0120000) {
                throw new IOException("O ZIP contém um link simbólico: " + name);
            }
            if (!name.endsWith("/") && !names.add(name)) {
                throw new IOException("O ZIP contém uma entrada duplicada: " + name);
            }
            if (uncompressed > MAX_ENTRY_BYTES) throw new IOException("Entrada ZIP demasiado grande: " + name);
            total += uncompressed;
            if (total > MAX_EXTRACTED_BYTES) throw new IOException("O ZIP excede o limite de extracção.");
            position = next;
        }
        if (position > centralOffset + centralSize) throw new IOException("O directório central do ZIP é inconsistente.");
    }

    /** Extracção segura: valida o directório central e impõe limites durante a escrita. */
    public static void extractSafely(byte[] archive, Path target) throws IOException {
        validateArchive(archive);
        Path root = target.toAbsolutePath().normalize();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ZIP_ENTRIES) throw new IOException("O ZIP excede 10.000 entradas.");
                String name = entry.getName();
                validateEntryName(name);
                Path output = root.resolve(name).normalize();
                if (!output.startsWith(root)) throw new IOException("ZIP Slip detectado: " + name);
                if (entry.isDirectory()) { Files.createDirectories(output); continue; }
                Path parent = output.getParent();
                if (parent == null) throw new IOException("Entrada ZIP inválida: " + name);
                Files.createDirectories(parent);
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
        if (entries == 0) throw new IOException("O ZIP está vazio.");
    }

    private static void validateEntryName(String name) throws IOException {
        if (name == null || name.isBlank() || name.indexOf('\0') >= 0 || name.indexOf('\\') >= 0
                || name.startsWith("/") || name.startsWith("\\") || name.matches("^[A-Za-z]:.*")) {
            throw new IOException("Entrada ZIP inválida: " + name);
        }
        for (String part : name.split("/")) {
            if (part.equals("..")) throw new IOException("ZIP Slip detectado: " + name);
        }
    }

    private static int findEndOfCentralDirectory(byte[] archive) {
        int minimum = Math.max(0, archive.length - 65_557);
        for (int i = archive.length - 22; i >= minimum; i--) {
            if (readU32(archive, i) == 0x06054b50L) {
                int commentLength = readU16(archive, i + 20);
                if (i + 22 + commentLength <= archive.length) return i;
            }
        }
        return -1;
    }

    private static int readU16(byte[] bytes, int offset) {
        if (offset < 0 || offset + 2 > bytes.length) return -1;
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }

    private static long readU32(byte[] bytes, int offset) {
        if (offset < 0 || offset + 4 > bytes.length) return -1L;
        return (bytes[offset] & 0xFFL) | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16) | ((bytes[offset + 3] & 0xFFL) << 24);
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
