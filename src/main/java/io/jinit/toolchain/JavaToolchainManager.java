package io.jinit.toolchain;

import io.jinit.i18n.Messages;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Safe, user-scoped Java version management through SDKMAN when installed. */
public final class JavaToolchainManager {
    private static final Pattern SDK_CANDIDATE = Pattern.compile("[A-Za-z0-9._+\\-]{2,80}");
    private JavaToolchainManager() {}

    public record Detection(String javaVersion, String javacVersion, String javaHome, String javaCommand) {
        public boolean hasCompiler() { return !javacVersion.equals("não encontrado"); }
        public int compilerMajor() { return major(javacVersion); }
    }

    public static Detection detect() {
        String java = firstLine(run(List.of("java", "-version")));
        String javac = firstLine(run(List.of("javac", "-version")));
        String javaHome = System.getenv().getOrDefault("JAVA_HOME", "não definido");
        String javaCommand = commandPath("java");
        return new Detection(java.isBlank() ? "não encontrado" : java,
                javac.isBlank() ? "não encontrado" : javac, javaHome, javaCommand);
    }

    public static void printCurrent(Messages messages) {
        Detection d = detect();
        System.out.println(messages.get("toolchain.runtime", d.javaVersion()));
        System.out.println(messages.get("toolchain.compiler", d.javacVersion()));
        System.out.println(messages.get("toolchain.home", d.javaHome()));
        System.out.println(messages.get("toolchain.command", d.javaCommand()));
        if (!d.hasCompiler()) System.out.println(messages.get("toolchain.noCompiler"));
    }

    public static void listInstalled(Messages messages) {
        printCurrent(messages);
        List<Path> roots = new ArrayList<>();
        String home = System.getProperty("user.home", "");
        roots.add(Path.of(home, ".sdkman", "candidates", "java"));
        roots.add(Path.of("/usr/lib/jvm"));
        roots.add(Path.of("/opt/java"));
        roots.add(Path.of(home, ".local", "share", "jinit", "jdks"));
        roots.add(Path.of("/Library/Java/JavaVirtualMachines"));
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (var children = Files.list(root)) {
                List<String> names = children.filter(Files::isDirectory).map(p -> p.getFileName().toString())
                        .sorted(Comparator.naturalOrder()).toList();
                if (!names.isEmpty()) System.out.println(messages.get("toolchain.installedAt", root, String.join(", ", names)));
            } catch (IOException ignored) { }
        }
        if (sdkmanInit() != null) {
            System.out.println("\n" + messages.get("toolchain.sdkRemote"));
            int result = runSdk("sdk list java", true, messages);
            if (result != 0) System.out.println(messages.get("toolchain.catalogUnavailable"));
        } else {
            System.out.println("\n" + messages.get("toolchain.noSdk"));
            System.out.println("https://sdkman.io/install/");
        }
    }

    public static void install(String candidate, Messages messages) throws IOException {
        validateCandidate(candidate, messages);
        if (sdkmanInit() == null) throw new IllegalStateException(messages.get("toolchain.installRequiresSdkman", candidate));
        int exit = runSdk("sdk install java " + candidate, true, messages);
        if (exit != 0) throw new IllegalStateException(messages.get("toolchain.installFailed", exit));
    }

    public static void pin(String candidate, Path project, Messages messages) throws IOException {
        validateCandidate(candidate, messages);
        Path root = project.toAbsolutePath().normalize().toRealPath();
        if (!Files.isDirectory(root)) throw new IllegalArgumentException(messages.get("toolchain.projectMissing"));
        Path installedCandidate = Path.of(System.getProperty("user.home", "."), ".sdkman", "candidates", "java", candidate);
        if (!Files.isDirectory(installedCandidate)) {
            throw new IllegalStateException(messages.get("toolchain.candidateNotInstalled", candidate));
        }
        Path sdkmanrc = root.resolve(".sdkmanrc");
        if (Files.isSymbolicLink(sdkmanrc)) {
            throw new IllegalStateException(messages.get("toolchain.pinSymlink"));
        }
        if (Files.exists(sdkmanrc)) {
            String existing = Files.readString(sdkmanrc, StandardCharsets.UTF_8).strip();
            if (!existing.equals("java=" + candidate)) {
                throw new IllegalStateException(messages.get("toolchain.pinExists", sdkmanrc));
            }
        }
        Files.writeString(sdkmanrc, "java=" + candidate + System.lineSeparator(), StandardCharsets.UTF_8);
        System.out.println(messages.get("toolchain.pinned", sdkmanrc));
        System.out.println(messages.get("toolchain.pinnedHint"));
    }

    private static Path sdkmanInit() {
        Path init = Path.of(System.getProperty("user.home", "."), ".sdkman", "bin", "sdkman-init.sh");
        return Files.isRegularFile(init) ? init : null;
    }

    private static int runSdk(String command, boolean inheritIo, Messages messages) {
        if (sdkmanInit() == null) return 127;
        try {
            ProcessBuilder builder = new ProcessBuilder("bash", "-c", "source \"$SDKMAN_DIR/bin/sdkman-init.sh\" && " + command);
            String userHome = System.getProperty("user.home", ".");
            builder.environment().put("HOME", userHome);
            builder.environment().put("SDKMAN_DIR", Path.of(userHome, ".sdkman").toString());
            if (inheritIo) builder.inheritIO();
            Process process = builder.start();
            if (!process.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroy();
                try {
                    if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
                    }
                } catch (InterruptedException ex) {
                    process.destroyForcibly();
                    throw ex;
                }
                return 124;
            }
            return process.exitValue();
        } catch (IOException ex) {
            System.err.println(messages.get("toolchain.cannotLaunch", ex.getMessage()));
            return 127;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 130;
        }
    }

    private static void validateCandidate(String candidate, Messages messages) {
        if (candidate == null || !SDK_CANDIDATE.matcher(candidate).matches()) {
            throw new IllegalArgumentException(messages.get("toolchain.invalidCandidate"));
        }
    }

    private static String run(List<String> command) {
        try {
            ProcessRunner.Result result = ProcessRunner.run(command,
                    java.time.Duration.ofSeconds(5), 256 * 1024);
            if (result.status() == ProcessRunner.Status.TIMEOUT
                    || result.status() == ProcessRunner.Status.INTERRUPTED
                    || result.status() == ProcessRunner.Status.EXECUTION_FAILURE) {
                return "";
            }
            return (result.stdout() + result.stderr()).strip();
        } catch (Exception ex) { return ""; }
    }

    private static String commandPath(String command) {
        String lookup = System.getProperty("os.name", "").toLowerCase().contains("win") ? "where" : "which";
        String result = firstLine(run(List.of(lookup, command)));
        return result.isBlank() ? "não encontrado" : result;
    }

    private static String firstLine(String text) { return text.lines().findFirst().orElse(""); }

    private static int major(String value) {
        Matcher matcher = Pattern.compile("(?:javac |version \")?(\\d+)").matcher(value == null ? "" : value);
        if (!matcher.find()) return 0;
        try { return Integer.parseInt(matcher.group(1)); } catch (NumberFormatException ex) { return 0; }
    }
}
