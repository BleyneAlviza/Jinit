package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the shell scripts that JInit writes into generated projects. */
class GeneratedScriptsTest {
    @TempDir Path temp;

    private ProjectConfig config() {
        return new ProjectConfig("demo-api", "ao.demo.api", "21", "layered", "postgres", "standard",
                true, 120, Duration.ofMinutes(1), Duration.ofMinutes(15), false, 12, temp,
                true, "jwt", "bcrypt", "email", true, Duration.ofMinutes(15), Duration.ofDays(7), true,
                "4.2.0", "en");
    }

    private void install(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    private String run(Path root, String script) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("bash", script).directory(root.toFile()).redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = process.waitFor();
        assertEquals(0, code, output);
        return output;
    }

    private Map<String, String> env(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .filter(line -> line.contains("=") && !line.startsWith("#"))
                .collect(Collectors.toMap(line -> line.substring(0, line.indexOf('=')),
                        line -> line.substring(line.indexOf('=') + 1), (a, b) -> b));
    }

    @Test
    void bootstrapCreatesProtectedSecretsAndIsIdempotent() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Assumptions.assumeTrue(commandAvailable("openssl"), "openssl is required by the generated project");
        ProjectConfig projectConfig = config();
        Path root = temp.resolve("demo");
        Files.createDirectories(root);
        Files.writeString(root.resolve(".env.example"), JInit.envExample(projectConfig));
        String script = JInit.bootstrapEnv(projectConfig);
        assertTrue(script.contains("tr -d '\\n'"), "bootstrap must strip Base64 newlines explicitly");
        install(root, "scripts/bootstrap-env.sh", script);

        run(root, "scripts/bootstrap-env.sh");
        Path envFile = root.resolve(".env");
        assertTrue(Files.isRegularFile(envFile));
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(envFile));
        Map<String, String> values = env(envFile);
        assertEquals(64, Base64.getDecoder().decode(values.get("JWT_CURRENT_SECRET")).length);
        assertNotEquals("GERADO_PELO_SCRIPT", values.get("DATABASE_PASSWORD"));
        assertNotEquals("GERADO_PELO_SCRIPT", values.get("REDIS_PASSWORD"));
        assertFalse(values.get("DATABASE_PASSWORD").isBlank());
        assertFalse(values.get("REDIS_PASSWORD").isBlank());

        String first = Files.readString(envFile);
        run(root, "scripts/bootstrap-env.sh");
        assertEquals(first, Files.readString(envFile), "second bootstrap must not rotate secrets");
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(envFile));

        Files.setPosixFilePermissions(envFile, PosixFilePermissions.fromString("rw-r--r--"));
        run(root, "scripts/bootstrap-env.sh");
        assertEquals(first, Files.readString(envFile), "permission repair must not rewrite the file");
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(envFile));
    }

    @Test
    void keyRotationReplacesTheSecretWithoutCorruptingEnv() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Assumptions.assumeTrue(commandAvailable("openssl"), "openssl is required by the generated project");
        ProjectConfig projectConfig = config();
        Path root = temp.resolve("rotation");
        Files.createDirectories(root);
        String oldSecret = Base64.getEncoder().encodeToString(new byte[64]);
        Files.writeString(root.resolve(".env"), "JWT_CURRENT_KID=v1\nJWT_CURRENT_SECRET=" + oldSecret
                + "\nJWT_PREVIOUS_KID=\nJWT_PREVIOUS_SECRET=\n");
        String script = JInit.rotateKeysScript(projectConfig);
        assertTrue(script.contains("tr -d '\\n'"));
        install(root, "scripts/rotate-jwt-keys.sh", script);

        run(root, "scripts/rotate-jwt-keys.sh");
        Map<String, String> values = env(root.resolve(".env"));
        assertNotEquals(oldSecret, values.get("JWT_CURRENT_SECRET"));
        assertEquals(64, Base64.getDecoder().decode(values.get("JWT_CURRENT_SECRET")).length);
        assertEquals(oldSecret, values.get("JWT_PREVIOUS_SECRET"));
        assertEquals("v1", values.get("JWT_PREVIOUS_KID"));
        assertFalse(values.get("JWT_CURRENT_KID").isBlank());
    }

    @Test
    void projectArchiveNeverContainsLocalSecretsOrBuildOutput() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Assumptions.assumeTrue(commandAvailable("zip") && commandAvailable("unzip"));
        ProjectConfig projectConfig = config();
        Path parent = temp.resolve("archives");
        Path root = parent.resolve("demo");
        Files.createDirectories(root.resolve("target"));
        Files.writeString(root.resolve(".env"), "JWT_CURRENT_SECRET=do-not-ship\n");
        Files.writeString(root.resolve(".env.example"), JInit.envExample(projectConfig));
        Files.writeString(root.resolve("README.md"), "# demo\n");
        Files.writeString(root.resolve("target/generated.txt"), "build output\n");
        install(root, "scripts/package-project.sh", JInit.packageProjectScript(projectConfig));

        run(root, "scripts/package-project.sh");
        Path archive = parent.resolve("demo-source.zip");
        assertTrue(Files.isRegularFile(archive));
        Process list = new ProcessBuilder("unzip", "-Z1", archive.toString()).start();
        String entries = new String(list.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, list.waitFor());
        assertFalse(entries.lines().anyMatch(entry -> entry.equals(".env")), entries);
        assertTrue(entries.lines().anyMatch(entry -> entry.equals(".env.example")), entries);
        assertTrue(entries.lines().anyMatch(entry -> entry.equals("README.md")), entries);
        assertFalse(entries.contains("target/"), entries);
    }

    @Test
    void windowsProjectArchiveExcludesDotEnvSecretVariants() throws Exception {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase().contains("win"),
                "PowerShell archive test runs on Windows CI");
        ProjectConfig projectConfig = config();
        Path parent = temp.resolve("windows-archives");
        Path root = parent.resolve("demo");
        Files.createDirectories(root.resolve("scripts"));
        Files.writeString(root.resolve(".env"), "JWT_CURRENT_SECRET=do-not-ship\\n");
        Files.writeString(root.resolve(".env.local"), "API_KEY=local-secret\\n");
        Files.writeString(root.resolve(".env.production"), "DATABASE_PASSWORD=production-secret\\n");
        Files.writeString(root.resolve(".env.example"), "JWT_CURRENT_SECRET=\\n");
        Files.writeString(root.resolve("README.md"), "# demo\\n");
        Files.writeString(root.resolve("scripts/package-project.ps1"), JInit.packageProjectPs1(projectConfig));

        Process process = new ProcessBuilder("pwsh", "-NoLogo", "-NoProfile", "-File",
                "scripts/package-project.ps1").directory(root.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), output);

        Path archive = parent.resolve("demo-source.zip");
        assertTrue(Files.isRegularFile(archive), output);
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Set<String> entries = zip.stream().map(entry -> entry.getName()).collect(Collectors.toSet());
            assertTrue(entries.stream().anyMatch(entry -> entry.endsWith(".env.example")), entries.toString());
            assertFalse(entries.stream().anyMatch(entry -> entry.endsWith("/.env") || entry.equals(".env")
                    || entry.endsWith("/.env.local") || entry.equals(".env.local")
                    || entry.endsWith("/.env.production") || entry.equals(".env.production")), entries.toString());
            assertTrue(entries.stream().anyMatch(entry -> entry.endsWith("README.md")), entries.toString());
        }
    }

    @Test
    void generatedReadmeDoesNotAskForRedundantChmod() {
        ProjectConfig projectConfig = config();
        String readme = JInit.generatedReadme(projectConfig);
        assertFalse(readme.contains("chmod +x"), readme);
        assertTrue(readme.contains("executable on Unix"), readme);
        assertTrue(readme.contains("bootstrap-env.ps1"), readme);
        assertTrue(readme.contains("jinit start ."), readme);
        assertTrue(readme.contains("bootstrap-env.sh"), readme);
    }

    @Test
    void englishProjectUsesEnglishEnvironmentComments() {
        ProjectConfig projectConfig = config();
        String env = JInit.envExample(projectConfig);
        assertTrue(env.startsWith("# Copy to .env with:"), env);
        assertTrue(env.contains("# First startup only"), env);
        assertFalse(env.contains("Copia para .env"), env);
    }

    private static boolean commandAvailable(String command) {
        try {
            return new ProcessBuilder("sh", "-c", "command -v " + command).start().waitFor() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }
}
