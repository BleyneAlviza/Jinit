package io.jinit.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DoctorTest {
    @TempDir Path temp;

    @Test
    void safeFixesRepairScriptsAndEnvWithoutTouchingOtherFiles() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Files.writeString(temp.resolve("jinit-manifest.json"), "{}");
        Path wrapper = temp.resolve("mvnw");
        Files.writeString(wrapper, "#!/usr/bin/env sh\n");
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rw-r--r--"));
        Path env = temp.resolve(".env");
        Files.writeString(env, "JWT_CURRENT_SECRET=value\n");
        Files.setPosixFilePermissions(env, PosixFilePermissions.fromString("rw-r--r--"));
        Path unrelated = temp.resolve("notes.txt");
        Files.writeString(unrelated, "keep\n");
        Files.setPosixFilePermissions(unrelated, PosixFilePermissions.fromString("rw-r--r--"));

        List<Doctor.Fix> fixes = Doctor.safeFixes(temp);
        assertEquals(2, fixes.size(), fixes.toString());
        assertTrue(fixes.stream().anyMatch(fix -> fix.messageKey().equals("doctor.fix.env")));
        Doctor.applyFixes(temp, fixes);

        assertTrue(Files.isExecutable(wrapper));
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(env));
        assertEquals(PosixFilePermissions.fromString("rw-r--r--"), Files.getPosixFilePermissions(unrelated));
        assertTrue(Doctor.safeFixes(temp).isEmpty(), "safe fixes must be idempotent");
    }

    @Test
    void applyFixesRefusesPathsOutsideTheProject() throws Exception {
        Path outside = temp.getParent().resolve("jinit-doctor-outside-" + java.util.UUID.randomUUID() + ".sh");
        Files.writeString(outside, "#!/usr/bin/env sh\n");
        try {
            Doctor.Fix hostile = new Doctor.Fix(outside, "doctor.fix.executable");
            assertThrows(IOException.class, () -> Doctor.applyFixes(temp, List.of(hostile)));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void projectTargetIsComparedWithCompilerRatherThanJinitRuntime() throws Exception {
        Assumptions.assumeTrue(System.getenv("PATH") != null);
        Files.writeString(temp.resolve("jinit-manifest.json"), "{\"javaVersion\":\"99\"}");
        List<Doctor.Result> results = Doctor.check(temp);
        Doctor.Result target = results.stream()
                .filter(result -> result.code().equals("JAVA_TARGET"))
                .findFirst().orElseThrow();
        assertEquals(Doctor.Status.ERROR, target.status());
        assertTrue(target.detail().contains("compiler="), target.detail());
        assertFalse(target.detail().contains("runtime="), target.detail());
    }

    @Test
    void redisReadinessRequiresARealPongResponse() throws Exception {
        try (java.net.ServerSocket redis = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getLoopbackAddress())) {
            Files.writeString(temp.resolve("jinit-manifest.json"),
                    "{\"redis\":true,\"database\":\"none\"}");
            Files.writeString(temp.resolve(".env"),
                    "REDIS_HOST=192.0.2.123\nREDIS_PORT=1\nREDIS_USERNAME=\nREDIS_PASSWORD=\n");

            java.util.concurrent.CompletableFuture<Void> responder =
                    java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try (java.net.Socket client = redis.accept()) {
                            java.io.InputStream input = client.getInputStream();
                            int crlfCount = 0;
                            int previous = -1;
                            while (crlfCount < 3) {
                                int current = input.read();
                                if (current < 0) throw new IOException("Redis request ended early.");
                                if (previous == '\r' && current == '\n') crlfCount++;
                                previous = current;
                            }
                            client.getOutputStream().write("+PONG\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            client.getOutputStream().flush();
                        } catch (IOException ex) {
                            throw new java.util.concurrent.CompletionException(ex);
                        }
                    });

            List<Doctor.Result> results = Doctor.checkServiceReadiness(temp, key -> switch (key) {
                case "REDIS_HOST" -> "127.0.0.1";
                case "REDIS_PORT" -> Integer.toString(redis.getLocalPort());
                default -> "";
            });
            Doctor.Result redisResult = results.stream()
                    .filter(result -> result.code().equals("REDIS"))
                    .findFirst().orElseThrow();

            assertEquals(Doctor.Status.PASS, redisResult.status());
            assertEquals("diag.redisPong", redisResult.messageKey());
            responder.get(3, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Test
    void databaseReadinessIgnoresHostsFromProjectEnv() throws Exception {
        try (java.net.ServerSocket database = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getLoopbackAddress())) {
            String manifest = "{\\"redis\\":false,\\"database\\":\\"postgres\\",\\"docker\\":false}";
            Files.writeString(temp.resolve(".env"),
                    "DATABASE_URL=jdbc:postgresql://192.0.2.124:5432/untrusted\n"
                    + "DATABASE_HOST=192.0.2.124\nDATABASE_PORT=1\n");
            Doctor.Result result = Doctor.database(temp, manifest, key -> switch (key) {
                case "DATABASE_HOST" -> "127.0.0.1";
                case "DATABASE_PORT" -> Integer.toString(database.getLocalPort());
                case "DATABASE_URL" -> "";
                default -> "";
            });
            assertEquals(Doctor.Status.PASS, result.status());
            assertTrue(result.detail().contains("127.0.0.1:" + database.getLocalPort()), result.detail());
            assertFalse(result.detail().contains("192.0.2.124"), result.detail());
            try (java.net.Socket accepted = database.accept()) {
                assertTrue(accepted.isConnected());
            }
        }
    }

    @Test
    void java17CompilerIsAcceptedForJava17GeneratedProject() {
        List<Doctor.Result> results = Doctor.javaCompilerChecks(17, "javac 17.0.12", 17);

        Doctor.Result javac = results.stream().filter(result -> result.code().equals("JAVAC"))
                .findFirst().orElseThrow();
        Doctor.Result target = results.stream().filter(result -> result.code().equals("JAVA_TARGET"))
                .findFirst().orElseThrow();

        assertEquals(Doctor.Status.PASS, javac.status());
        assertEquals(Doctor.Status.PASS, target.status());
        assertFalse(results.stream().anyMatch(result -> result.status() == Doctor.Status.ERROR));
    }

    @Test
    void compilerBelowGeneratedProjectTargetIsRejected() {
        List<Doctor.Result> results = Doctor.javaCompilerChecks(17, "javac 17.0.12", 21);
        Doctor.Result target = results.stream().filter(result -> result.code().equals("JAVA_TARGET"))
                .findFirst().orElseThrow();

        assertEquals(Doctor.Status.ERROR, target.status());
        assertTrue(target.detail().contains("project=21"));
        assertTrue(target.detail().contains("compiler=17"));
    }

    @Test
    void missingCompilerOnlyBlocksProjectsThatDeclareJavaTarget() {
        List<Doctor.Result> withoutProject = Doctor.javaCompilerChecks(0, "", 0);
        List<Doctor.Result> withProject = Doctor.javaCompilerChecks(0, "", 17);

        assertEquals(Doctor.Status.WARNING, withoutProject.get(0).status());
        assertFalse(withoutProject.stream().anyMatch(result -> result.status() == Doctor.Status.ERROR));
        assertTrue(withProject.stream().anyMatch(result ->
                result.code().equals("JAVA_TARGET") && result.status() == Doctor.Status.ERROR));
    }

    @Test
    void diagnosticsDoNotPromiseToRepairUnknownProjects() {
        assertTrue(Doctor.safeFixes(temp).isEmpty());
        List<Doctor.Result> results = Doctor.check(temp);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(result -> result.code().equals("PROJECT")));
    }
}
