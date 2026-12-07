package io.jinit.infrastructure.initializr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InitializrClientTest {
    private static final String METADATA = """
            {"javaVersion":{"default":"21","values":[{"id":"17"},{"id":"21"},{"id":"25"}]},
             "bootVersion":{"default":"4.2.0","values":[{"id":"4.1.3"},{"id":"4.2.0"}]},
             "dependencies":{"values":[{"id":"web"},{"id":"security"},{"id":"data-redis"}]}}
            """;

    @TempDir Path temp;

    private byte[] zip(String entry, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return bytes.toByteArray();
    }

    private String lastUserAgent = "";
    private String lastQuery = "";

    @Test
    void discoversMetadataDependenciesAndDownloadsThroughLocalServer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/metadata/client", exchange -> sendJson(exchange, METADATA));
        String dependenciesJson = "{\"dependencies\":{\"values\":[{\"id\":\"web\"},{\"id\":\"security\"},{\"id\":\"data-redis\"}]}}";
        server.createContext("/dependencies", exchange -> sendJson(exchange, dependenciesJson));
        byte[] archive = zip("pom.xml", "<project/>");
        server.createContext("/starter.zip", exchange -> {
            lastUserAgent = exchange.getRequestHeaders().getFirst("User-Agent");
            lastQuery = exchange.getRequestURI().getRawQuery();
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            InitializrClient client = new InitializrClient(root, temp.resolve("cache.json"), Duration.ofHours(1));
            InitializrClient.Metadata metadata = client.fetch();
            assertEquals("21", metadata.defaultJavaVersion());
            assertEquals("4.2.0", metadata.defaultBootVersion());
            assertFalse(metadata.fromCache());
            assertEquals(Set.of("web", "security", "data-redis"), client.dependencies(metadata));
            byte[] downloaded = client.download(Map.of("bootVersion", "4.2.0", "dependencies", "web,security"));
            assertEquals(archive.length, downloaded.length);
            assertTrue(lastQuery.contains("bootVersion=4.2.0"), lastQuery);
            assertTrue(lastQuery.contains("configurationFileFormat=yaml"), lastQuery);
            assertTrue(lastQuery.contains("dependencies=web%2Csecurity"), lastQuery);
            assertTrue(lastUserAgent.startsWith("jinit/"));
            assertTrue(Files.isRegularFile(temp.resolve("cache.json")));
        } finally {
            server.stop(0);
        }
    }

    private static void sendJson(HttpExchange exchange, String json) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void usesCachedCatalogWhenServiceIsOffline() throws Exception {
        Path cache = temp.resolve("cache.json");
        Files.writeString(cache, """
                {"javaVersions":["21"],"dependencyIds":["web"],"bootVersions":["4.2.0"],
                 "defaultJavaVersion":"21","defaultBootVersion":"4.2.0","savedAt":%d}
                """.formatted(System.currentTimeMillis()));
        URI offline = URI.create("http://127.0.0.1:1");
        InitializrClient client = new InitializrClient(offline, cache, Duration.ofHours(1));
        InitializrClient.Metadata metadata = client.fetch();
        assertTrue(metadata.fromCache());
        assertEquals(Set.of("web"), metadata.dependencyIds());
    }

    @Test
    void rejectsExpiredCacheAndInvalidMetadata() throws Exception {
        Path cache = temp.resolve("cache.json");
        Files.writeString(cache, """
                {"javaVersions":["21"],"dependencyIds":["web"],"defaultJavaVersion":"21",
                 "defaultBootVersion":"4.2.0","savedAt":1}
                """);
        InitializrClient client = new InitializrClient(URI.create("http://127.0.0.1:1"), cache, Duration.ofMinutes(1));
        assertThrows(IOException.class, client::fetch);
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata("{}"));
    }

    @Test
    void zipExtractionRejectsTraversalAndAcceptsValidEntries() throws Exception {
        Path root = Files.createTempDirectory(temp, "extract-");
        InitializrClient.extractSafely(zip("safe.txt", "ok"), root);
        assertEquals("ok", Files.readString(root.resolve("safe.txt")));
        assertThrows(IOException.class, () -> InitializrClient.extractSafely(zip("../escape.txt", "bad"), root));
    }

    @Test
    void dependencyCatalogIsBootVersionAware() throws Exception {
        InitializrClient.Metadata metadata = InitializrClient.parseMetadata(METADATA);
        assertThrows(IOException.class, () -> InitializrClient.validate(metadata, "21", List.of("missing"), metadata.dependencyIds()));
        assertThrows(IOException.class, () -> InitializrClient.validate(metadata, "8", List.of("web"), metadata.dependencyIds()));
    }

    @Test
    void rejectsHttpErrorStatusesForMetadata() throws Exception {
        for (int status : List.of(400, 401, 403, 404, 429, 500, 502, 503)) {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/metadata/client", exchange -> {
                byte[] body = ("status-" + status).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            try {
                URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
                InitializrClient client = new InitializrClient(root, temp.resolve("cache-" + status + ".json"),
                        Duration.ofHours(1));
                IOException error = assertThrows(IOException.class, client::fetch);
                assertTrue(error.getMessage().contains("HTTP " + status), error.getMessage());
            } finally {
                server.stop(0);
            }
        }
    }

    @Test
    void rejectsHttpErrorsAndNonZipBodiesWhenDownloading() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/starter.zip", exchange -> {
            if ("/starter.zip".equals(exchange.getRequestURI().getPath())
                    && exchange.getRequestURI().getQuery() != null
                    && exchange.getRequestURI().getQuery().contains("case=error")) {
                byte[] body = "initializr exploded".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(500, body.length);
                exchange.getResponseBody().write(body);
            } else if (exchange.getRequestURI().getQuery().contains("case=html")) {
                byte[] body = "<html>not a zip</html>".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(200, 0);
            }
            exchange.close();
        });
        server.start();
        try {
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            InitializrClient client = new InitializrClient(root, temp.resolve("download-cache.json"), Duration.ofHours(1));
            IOException error = assertThrows(IOException.class,
                    () -> client.download(Map.of("bootVersion", "4.2.0", "case", "error")));
            assertTrue(error.getMessage().contains("HTTP 500"), error.getMessage());
            IOException html = assertThrows(IOException.class,
                    () -> client.download(Map.of("bootVersion", "4.2.0", "case", "html")));
            assertTrue(html.getMessage().contains("ZIP"), html.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsTimeoutsAndConnectionRefusalsWithoutPartialState() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/metadata/client", exchange -> {
            try {
                Thread.sleep(2_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            sendJson(exchange, METADATA);
        });
        server.start();
        try {
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            InitializrClient slow = new InitializrClient(root, temp.resolve("timeout-cache.json"), Duration.ofHours(1),
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                    Duration.ofMillis(150), Duration.ofSeconds(2));
            IOException timeout = assertThrows(IOException.class, slow::fetch);
            assertTrue(timeout.getCause() instanceof HttpTimeoutException
                    || timeout.getMessage().toLowerCase().contains("timed out"), timeout.toString());
        } finally {
            server.stop(0);
        }

        InitializrClient refused = new InitializrClient(URI.create("http://127.0.0.1:1"),
                temp.resolve("refused-cache.json"), Duration.ofHours(1));
        assertThrows(IOException.class, refused::fetch);
    }

    @Test
    void toleratesCacheWriteFailuresWhenMetadataIsValid() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/metadata/client", exchange -> sendJson(exchange, METADATA));
        server.start();
        try {
            Path blocker = temp.resolve("not-a-directory");
            Files.writeString(blocker, "block");
            URI root = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            InitializrClient client = new InitializrClient(root, blocker.resolve("cache.json"), Duration.ofHours(1));
            InitializrClient.Metadata metadata = client.fetch();
            assertEquals("21", metadata.defaultJavaVersion());
            assertFalse(metadata.fromCache());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedOrIncompleteMetadataIsRejected() throws Exception {
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata(""));
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata("{}"));
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata(
                "{\"javaVersion\":{\"values\":[]},\"dependencies\":{\"values\":[]}}"));
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata(
                "{\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"21\"}]},\"dependencies\":{\"values\":[{\"id\":\"web\"}]}}"));
        assertEquals("21", InitializrClient.parseMetadata(
                "{\"javaVersion\":{\"default\":\"99\",\"values\":[{\"id\":\"21\"}]},"
                        + "\"bootVersion\":{\"default\":\"4.2.0\",\"values\":[{\"id\":\"4.2.0\"}]},"
                        + "\"dependencies\":{\"values\":[{\"id\":\"web\"}]}}").defaultJavaVersion());
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata(
                "{\"javaVersion\":{\"default\":\"21\",\"values\":[{\"id\":\"21\"}]},"
                        + "\"bootVersion\":{\"default\":\"9.9.9\",\"values\":[{\"id\":\"4.2.0\"}]},"
                        + "\"dependencies\":{\"values\":[{\"id\":\"web\"}]}}"));
        assertThrows(IOException.class, () -> InitializrClient.parseMetadata("{\"javaVersion\":"));
    }

    @Test
    void rejectsEmptyTruncatedAndOversizedArchivesBeforeExtraction() throws Exception {
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(new byte[0]));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(new byte[30]));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(emptyZip()));
        byte[] valid = centralZip(entry("safe.txt", 1));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                Arrays.copyOf(valid, valid.length - 8)));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                centralZip(entry("too-big.bin", 50L * 1024 * 1024 + 1))));
    }

    @Test
    void rejectsDuplicateSymlinkAndZip64Entries() throws Exception {
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                centralZip(entry("same.txt", 1), entry("same.txt", 1))));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                centralZip(new CentralEntry("link", 0, 0x0314, 0xA0000000L))));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                withDeclaredEntries(centralZip(entry("safe.txt", 1)), 0xFFFF)));
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(
                withCentralOffset(centralZip(entry("safe.txt", 1)), 0xFFFFFFFFL)));
    }

    @Test
    void rejectsTooManyEntriesAndUnsafeNames() throws Exception {
        CentralEntry[] many = new CentralEntry[10_001];
        for (int i = 0; i < many.length; i++) many[i] = entry("f" + i, 0);
        assertThrows(IOException.class, () -> InitializrClient.validateArchive(centralZip(many)));
        for (String name : List.of("../escape", "/absolute", "C:evil", "back\\slash", "dot/../escape")) {
            assertThrows(IOException.class, () -> InitializrClient.validateArchive(centralZip(entry(name, 1))), name);
        }
        assertThrows(IOException.class, () -> InitializrClient.extractSafely(zip("../outside.txt", "x"),
                Files.createTempDirectory(temp, "outside-")));
        assertThrows(IOException.class, () -> InitializrClient.extractSafely(zip("/absolute.txt", "x"),
                Files.createTempDirectory(temp, "absolute-")));
        assertThrows(IOException.class, () -> InitializrClient.extractSafely(zip("dir\\file.txt", "x"),
                Files.createTempDirectory(temp, "backslash-")));
    }

    @Test
    void extractsNestedFilesAndDirectoriesWithoutPartialRoots() throws Exception {
        Path root = Files.createTempDirectory(temp, "nested-");
        byte[] archive = zipEntries(new String[]{"pom.xml", "<project/>", "src/main/java/App.java", "class App {}"});
        InitializrClient.extractSafely(archive, root);
        assertEquals("<project/>", Files.readString(root.resolve("pom.xml")));
        assertEquals("class App {}", Files.readString(root.resolve("src/main/java/App.java")));
    }

    private record CentralEntry(String name, long uncompressedSize, int versionMadeBy, long externalAttributes) {}

    private static CentralEntry entry(String name, long size) {
        return new CentralEntry(name, size, 0x0314, 0x81A40000L);
    }

    private byte[] emptyZip() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream ignored = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) { }
        return bytes.toByteArray();
    }

    private byte[] zipEntries(String[] pairs) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (int i = 0; i < pairs.length; i += 2) {
                out.putNextEntry(new ZipEntry(pairs[i]));
                out.write(pairs[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] centralZip(CentralEntry... entries) throws IOException {
        ByteArrayOutputStream directoryBytes = new ByteArrayOutputStream();
        DataOutputStream directory = new DataOutputStream(directoryBytes);
        for (CentralEntry entry : entries) {
            byte[] name = entry.name().getBytes(StandardCharsets.UTF_8);
            le32(directory, 0x02014b50L);
            le16(directory, entry.versionMadeBy());
            le16(directory, 20);
            le16(directory, 0);
            le16(directory, 0);
            le16(directory, 0);
            le16(directory, 0);
            le32(directory, 0L);
            le32(directory, 0L);
            le32(directory, entry.uncompressedSize());
            le16(directory, name.length);
            le16(directory, 0);
            le16(directory, 0);
            le16(directory, 0);
            le16(directory, 0);
            le32(directory, entry.externalAttributes());
            le32(directory, 0L);
            directory.write(name);
        }
        byte[] central = directoryBytes.toByteArray();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(central);
        DataOutputStream end = new DataOutputStream(bytes);
        le32(end, 0x06054b50L);
        le16(end, 0);
        le16(end, 0);
        le16(end, entries.length);
        le16(end, entries.length);
        le32(end, central.length);
        le32(end, 0L);
        le16(end, 0);
        end.flush();
        return bytes.toByteArray();
    }

    private static byte[] withDeclaredEntries(byte[] archive, int entries) {
        byte[] copy = archive.clone();
        int eocd = copy.length - 22;
        copy[eocd + 8] = (byte) (entries & 0xFF);
        copy[eocd + 9] = (byte) ((entries >>> 8) & 0xFF);
        copy[eocd + 10] = (byte) (entries & 0xFF);
        copy[eocd + 11] = (byte) ((entries >>> 8) & 0xFF);
        return copy;
    }

    private static byte[] withCentralOffset(byte[] archive, long offset) {
        byte[] copy = archive.clone();
        int eocd = copy.length - 22;
        le32(copy, eocd + 16, offset);
        return copy;
    }

    private static void le16(DataOutputStream out, int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void le32(DataOutputStream out, long value) throws IOException {
        out.write((int) (value & 0xFF));
        out.write((int) ((value >>> 8) & 0xFF));
        out.write((int) ((value >>> 16) & 0xFF));
        out.write((int) ((value >>> 24) & 0xFF));
    }

    private static void le32(byte[] bytes, int offset, long value) {
        bytes[offset] = (byte) (value & 0xFF);
        bytes[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        bytes[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        bytes[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }
}
