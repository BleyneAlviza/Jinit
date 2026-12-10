package io.jinit.cli;

import io.jinit.diagnostics.Doctor;
import io.jinit.i18n.Messages;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Guided startup: pre-flight checks, consent for .env/Docker, then the Maven wrapper. */
public final class StartCommand {
    private StartCommand() { }

    /** Arranque guiado: pré-voo, consentimento para .env/Docker e execução do Maven wrapper. */
    public static int run(String[] args, Messages msg) throws Exception {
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
        Path root;
        try {
            root = ProjectScriptGuard.canonicalRoot(project);
        } catch (IOException ex) {
            System.err.println("[jinit] " + msg.get("start.notProject"));
            return 2;
        }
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
            try {
                ProjectScriptGuard.requireInside(root, bootstrap);
            } catch (IOException ex) {
                System.err.println("[jinit] " + msg.get("start.pathOutsideProject", bootstrap.getFileName().toString()));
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
        DoctorCommand.printDiagnostics(results, msg);
        if (!DoctorCommand.hasNoBlockingErrors(results) && dockerRequired && !noDocker) {
            if (dockerComposeAvailable()) {
                boolean accepted = yes || new Menu(Console.system(), msg).yesNo(msg.get("start.dockerPrompt"), true);
                if (accepted) {
                    Path composeFile = Files.exists(root.resolve("compose.yaml"))
                            ? root.resolve("compose.yaml") : root.resolve("compose.yml");
                    if (Files.exists(composeFile)) {
                        try {
                            ProjectScriptGuard.requireInside(root, composeFile);
                        } catch (IOException ex) {
                            System.err.println("[jinit] " + msg.get("start.pathOutsideProject", composeFile.getFileName().toString()));
                            return 3;
                        }
                    }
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
                    DoctorCommand.printDiagnostics(results, msg);
                }
            } else {
                System.err.println("[jinit] " + msg.get("start.dockerUnavailable"));
            }
        }
        if (!DoctorCommand.hasNoBlockingErrors(results)) {
            System.err.println("[jinit] " + msg.get("start.servicesUnavailable"));
            return 3;
        }
        if (noDocker && dockerRequired) System.out.println("[start] " + msg.get("start.dockerSkipped"));

        Path wrapper = root.resolve(windows ? "mvnw.cmd" : "mvnw");
        if (!Files.isRegularFile(wrapper)) {
            System.err.println("[jinit] " + msg.get("start.noWrapper"));
            return 3;
        }
        try {
            ProjectScriptGuard.requireInside(root, wrapper);
        } catch (IOException ex) {
            System.err.println("[jinit] " + msg.get("start.pathOutsideProject", wrapper.getFileName().toString()));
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

}
