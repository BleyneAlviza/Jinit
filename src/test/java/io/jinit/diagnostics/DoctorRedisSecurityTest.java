package io.jinit.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DoctorRedisSecurityTest {
    private static final String SECRET = "distinctive-fake-secret-9f27d1c4";
    private static final String MANIFEST = "{\"redis\":true,\"database\":\"none\",\"docker\":false}";

    @TempDir Path temp;

    /** Minimal fake Redis: records every RESP command, replies from a script. */
    private static final class FakeRedis implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        final List<List<String>> commands = new ArrayList<>();
        final CompletableFuture<Void> done = new CompletableFuture<>();
        private final Function<List<String>, String> script;

        FakeRedis(Function<List<String>, String> script) throws IOException {
            this.script = script;
            Thread thread = new Thread(() -> {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(5_000);
                    InputStream in = new BufferedInputStream(client.getInputStream());
                    List<String> command;
                    while ((command = readCommand(in)) != null) {
                        commands.add(command);
                        String reply = this.script.apply(command);
                        if (reply != null) {
                            client.getOutputStream().write((reply + "\r\n").getBytes(StandardCharsets.UTF_8));
                            client.getOutputStream().flush();
                        }
                    }
                } catch (IOException ex) {
                    done.completeExceptionally(ex);
                    return;
                }
                done.complete(null);
            }, "fake-redis");
            thread.setDaemon(true);
            thread.start();
        }

        int port() { return server.getLocalPort(); }

        String capturedText() {
            StringBuilder all = new StringBuilder();
            for (List<String> command : commands) all.append(String.join(" ", command)).append('\n');
            return all.toString();
        }

        @Override public void close() throws IOException { server.close(); }

        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            int previous = -1;
            int current;
            while ((current = in.read()) >= 0) {
                if (previous == '\r' && current == '\n') {
                    byte[] bytes = line.toByteArray();
                    return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.UTF_8);
                }
                line.write(current);
                previous = current;
            }
            return line.size() == 0 ? null : line.toString(StandardCharsets.UTF_8);
        }

        private static List<String> readCommand(InputStream in) throws IOException {
            String first = readLine(in);
            if (first == null) return null;
            if (!first.startsWith("*")) return List.of(first);
            int count = Integer.parseInt(first.substring(1));
            List<String> args = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                String header = readLine(in);
                String value = readLine(in);
                args.add(value == null ? "" : value);
            }
            return args;
        }
    }

    private Function<String, String> envOf(Map<String, String> values) {
        return key -> values.getOrDefault(key, "");
    }

    private Function<String, String> trustedRedisEnv(int port, Map<String, String> extra) {
        Map<String, String> values = new HashMap<>();
        values.put("REDIS_HOST", "127.0.0.1");
        values.put("REDIS_PORT", Integer.toString(port));
        values.putAll(extra);
        return envOf(values);
    }

    private void writeProject(String envContent) throws IOException {
        Files.writeString(temp.resolve("jinit-manifest.json"), MANIFEST);
        Files.writeString(temp.resolve(".env"), envContent);
    }

    private String envPointingAt(int port, String extra) {
        return "REDIS_HOST=127.0.0.1\nREDIS_PORT=" + port + "\n" + extra;
    }

    private static void assertSecretAbsent(Doctor.Result result) {
        assertFalse(result.detail().contains(SECRET), "secret leaked into detail: " + result.detail());
        assertFalse(result.messageKey().contains(SECRET));
        assertFalse(result.code().contains(SECRET));
    }

    @Test
    void projectEnvPasswordIsNeverSentAndAuthSkipIsExplicit() throws Exception {
        try (FakeRedis redis = new FakeRedis(cmd -> cmd.get(0).equals("PING") ? "+PONG" : "-ERR unexpected")) {
            writeProject("REDIS_HOST=192.0.2.77\nREDIS_PORT=1\nREDIS_PASSWORD=" + SECRET + "\nREDIS_USERNAME=app\n");
            Doctor.Result result = Doctor.redis(temp, MANIFEST, trustedRedisEnv(redis.port(), Map.of()));
            redis.done.get(5, TimeUnit.SECONDS);
            assertEquals(Doctor.Status.WARNING, result.status());
            assertEquals("diag.redisAuthSkipped", result.messageKey());
            assertSecretAbsent(result);
            assertFalse(redis.capturedText().contains(SECRET), "project .env password must never be transmitted");
            assertTrue(result.detail().contains("127.0.0.1:" + redis.port()),
                    "doctor must use the trusted endpoint, not the .env endpoint: " + result.detail());
            assertTrue(redis.commands.stream().noneMatch(c -> c.get(0).equalsIgnoreCase("AUTH")),
                    "no AUTH may be sent from project .env credentials: " + redis.capturedText());
        }
    }

    @Test
    void environmentPasswordIsUsedForAuthAndPongPasses() throws Exception {
        try (FakeRedis redis = new FakeRedis(cmd -> switch (cmd.get(0).toUpperCase()) {
            case "AUTH" -> "+OK";
            case "PING" -> "+PONG";
            default -> "-ERR unexpected";
        })) {
            writeProject(envPointingAt(redis.port(), ""));
            Doctor.Result result = Doctor.redis(temp, MANIFEST,
                    trustedRedisEnv(redis.port(), Map.of("REDIS_USERNAME", "app", "REDIS_PASSWORD", SECRET)));
            redis.done.get(5, TimeUnit.SECONDS);
            assertEquals(Doctor.Status.PASS, result.status());
            assertEquals("diag.redisPong", result.messageKey());
            assertSecretAbsent(result);
            assertTrue(redis.capturedText().contains(SECRET),
                    "trusted environment password should be used in AUTH over the socket");
        }
    }

    @Test
    void authFailureIsDistinctAndSecretFree() throws Exception {
        try (FakeRedis redis = new FakeRedis(cmd -> "-ERR invalid password")) {
            writeProject(envPointingAt(redis.port(), ""));
            Doctor.Result result = Doctor.redis(temp, MANIFEST,
                    trustedRedisEnv(redis.port(), Map.of("REDIS_PASSWORD", SECRET)));
            assertEquals(Doctor.Status.ERROR, result.status());
            assertEquals("diag.redisAuthFailed", result.messageKey());
            assertSecretAbsent(result);
        }
    }

    @Test
    void missingCredentialsStillPassUnauthenticatedPing() throws Exception {
        try (FakeRedis redis = new FakeRedis(cmd -> "+PONG")) {
            writeProject(envPointingAt(redis.port(), "REDIS_PASSWORD=\n"));
            Doctor.Result result = Doctor.redis(temp, MANIFEST, trustedRedisEnv(redis.port(), Map.of()));
            assertEquals(Doctor.Status.PASS, result.status());
            assertEquals("diag.redisPong", result.messageKey());
            assertSecretAbsent(result);
        }
    }

    @Test
    void maliciousEnvContentIsTreatedAsLiteralData() throws Exception {
        Path marker = temp.resolve("pwned");
        try (FakeRedis redis = new FakeRedis(cmd -> "+PONG")) {
            String hostile = "REDIS_PASSWORD=$(touch " + marker + ")\n"
                    + "REDIS_PASSWORD=`touch " + marker + "`\n"
                    + "REDIS_HOST=192.0.2.88\nREDIS_PORT=1\n";
            writeProject(hostile);
            Doctor.Result result = Doctor.redis(temp, MANIFEST, trustedRedisEnv(redis.port(), Map.of()));
            assertFalse(Files.exists(marker), ".env content must never be executed");
            assertFalse(result.detail().contains("touch"), result.detail());
            assertFalse(redis.capturedText().contains("touch"), redis.capturedText());
        }
    }

    @Test
    void unreachableRedisReportsAddressWithoutSecrets() throws Exception {
        int port;
        try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = probe.getLocalPort();
        }
        writeProject("REDIS_HOST=192.0.2.99\nREDIS_PORT=1\nREDIS_PASSWORD=" + SECRET + "\n");
        Doctor.Result result = Doctor.redis(temp, MANIFEST,
                trustedRedisEnv(port, Map.of("REDIS_PASSWORD", SECRET)));
        assertEquals(Doctor.Status.ERROR, result.status());
        assertEquals("diag.redisUnavailableExternal", result.messageKey());
        assertSecretAbsent(result);
        assertTrue(result.detail().contains("127.0.0.1:" + port), result.detail());
    }
}
