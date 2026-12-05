package io.jinit.diagnostics;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Diagnósticos de ambiente e projecto. Não confunde serviço opcional indisponível com projecto inválido. */
public final class Doctor {
    public enum Status { OK, WARNING, ERROR, INFO }

    public record Result(Status status, String code, String messageKey, String detail) {}

    private Doctor() {}

    public static List<Result> check(Path project) throws IOException, InterruptedException {
        List<Result> results = new ArrayList<>();
        String javaVersion = System.getProperty("java.version", "");
        results.add(new Result(parseMajor(javaVersion) >= 17 ? Status.OK : Status.ERROR, "JAVA",
                "diag.java", javaVersion));

        results.add(tool("MAVEN", "diag.maven", "mvn", "--version", "mvn"));
        results.add(tool("DOCKER", "diag.docker", "docker", "--version", "docker"));
        results.add(tool("DOCKER_DAEMON", "diag.dockerDaemon", "docker", "info", "docker"));

        Path manifest = project.resolve("jinit-manifest.json");
        if (!Files.isRegularFile(manifest)) {
            results.add(new Result(Status.INFO, "PROJECT", "diag.noProject", project.toString()));
            return results;
        }
        String content = Files.readString(manifest);
        boolean redisRequired = content.matches("(?s).*\"redis\"\\s*:\\s*true.*");
        if (redisRequired) {
            String host = System.getenv().getOrDefault("REDIS_HOST", "127.0.0.1");
            int port = parsePort(System.getenv().getOrDefault("REDIS_PORT", "6379"));
            results.add(redis(host, port));
        } else {
            results.add(new Result(Status.INFO, "REDIS", "diag.redisNotRequired", ""));
        }
        results.add(initializr());
        return results;
    }

    private static Result tool(String code, String key, String command, String argument, String label) {
        try {
            Process process = new ProcessBuilder(command, argument).redirectErrorStream(true).start();
            String output;
            try (var stream = process.getInputStream()) {
                output = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new Result(Status.WARNING, code, key, "timeout");
            }
            boolean ok = process.waitFor() == 0;
            String detail = output.lines().findFirst().orElse(label);
            return new Result(ok ? Status.OK : Status.WARNING, code, key, detail);
        } catch (IOException | InterruptedException ex) {
            return new Result(Status.WARNING, code, key, "indisponível");
        }
    }

    private static Result redis(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 700);
            return new Result(Status.OK, "REDIS", "diag.redisOk", host + ":" + port);
        } catch (IOException ex) {
            return new Result(Status.WARNING, "REDIS", "diag.redisUnavailable", host + ":" + port);
        }
    }

    private static Result initializr() {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://start.spring.io/metadata/client"))
                    .timeout(Duration.ofSeconds(8)).header("Accept", "application/vnd.initializr.v2.3+json")
                    .HEAD().build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return new Result(status / 100 == 2 ? Status.OK : Status.WARNING, "INITIALIZR",
                    "diag.initializr", "HTTP " + status);
        } catch (IOException | InterruptedException ex) {
            return new Result(Status.WARNING, "INITIALIZR", "diag.initializr", "offline");
        }
    }

    private static int parseMajor(String version) {
        String major = version.split("\\.")[0];
        try { return Integer.parseInt(major); } catch (NumberFormatException ignored) { return 0; }
    }

    private static int parsePort(String value) {
        try { return Integer.parseInt(value); } catch (NumberFormatException ignored) { return 6379; }
    }
}
