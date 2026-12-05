package io.jinit.infrastructure.initializr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
            byte[] downloaded = client.download(Map.of("dependencies", "web,security"));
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
}
