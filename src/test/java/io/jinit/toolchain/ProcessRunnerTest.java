package io.jinit.toolchain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessRunnerTest {
    @TempDir Path temp;
    private Path childClasses;

    @BeforeEach
    void compileChild() throws Exception {
        Path source = temp.resolve("Child.java");
        Files.writeString(source, """
                public class Child {
                    public static void main(String[] args) throws Exception {
                        String mode = args.length > 0 ? args[0] : "ok";
                        switch (mode) {
                            case "ok" -> System.out.println("hello-from-child");
                            case "fail" -> { System.err.println("child-failure"); System.exit(3); }
                            case "hang" -> Thread.sleep(60_000);
                            case "spawn-child" -> spawnChild(args[1]);
                            case "flood-stdout" -> flood(true, false);
                            case "flood-stderr" -> flood(false, true);
                            case "flood-both" -> flood(true, true);
                            default -> System.out.println("unknown-mode");
                        }
                        System.out.flush();
                        System.err.flush();
                    }
                    private static void spawnChild(String pidFile) throws Exception {
                        String exe = System.getProperty("os.name", "").toLowerCase().contains("win")
                                ? "java.exe" : "java";
                        java.nio.file.Path javaExecutable = java.nio.file.Path.of(System.getProperty("java.home"), "bin", exe);
                        Process child = new ProcessBuilder(javaExecutable.toString(), "-cp",
                                System.getProperty("java.class.path"), "Child", "hang").start();
                        java.nio.file.Files.writeString(java.nio.file.Path.of(pidFile),
                                Long.toString(child.pid()));
                        Thread.sleep(60_000);
                    }

                    private static void flood(boolean stdout, boolean stderr) {
                        String line = "x".repeat(1024);
                        for (int i = 0; i < 4096; i++) {
                            if (stdout) System.out.println(line);
                            if (stderr) System.err.println(line);
                        }
                    }
                }
                """);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "tests must run on a JDK");
        int rc = compiler.run(null, null, null, "-d", temp.toString(), source.toString());
        assertEquals(0, rc, "child helper must compile");
        childClasses = temp;
    }

    private List<String> child(String mode) {
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", exe);
        return List.of(java.toString(), "-cp", childClasses.toString(), "Child", mode);
    }

    @Test
    void successfulCommandReportsSuccessAndOutput() {
        ProcessRunner.Result result = ProcessRunner.run(child("ok"), Duration.ofSeconds(10));
        assertEquals(ProcessRunner.Status.SUCCESS, result.status());
        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().contains("hello-from-child"), result.stdout());
    }

    @Test
    void nonZeroExitIsReportedWithStderr() {
        ProcessRunner.Result result = ProcessRunner.run(child("fail"), Duration.ofSeconds(10));
        assertEquals(ProcessRunner.Status.NON_ZERO_EXIT, result.status());
        assertEquals(3, result.exitCode());
        assertTrue(result.stderr().contains("child-failure"), result.stderr());
    }

    @Test
    void hangingCommandTimesOutWithinBoundedPeriod() {
        long started = System.nanoTime();
        ProcessRunner.Result result = ProcessRunner.run(child("hang"), Duration.ofSeconds(1));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertEquals(ProcessRunner.Status.TIMEOUT, result.status());
        assertTrue(result.processTreeTerminated());
        assertEquals(-1, result.exitCode());
        assertTrue(elapsedMillis < 15_000, "timeout must bound the whole operation, took " + elapsedMillis + "ms");
    }

    @Test
    void timeoutTerminatesDescendantProcesses() throws Exception {
        Path pidFile = temp.resolve("descendant.pid");
        List<String> command = new java.util.ArrayList<>(child("spawn-child"));
        command.add(pidFile.toString());

        ProcessRunner.Result result = ProcessRunner.run(command, Duration.ofSeconds(2));
        assertEquals(ProcessRunner.Status.TIMEOUT, result.status());
        assertTrue(result.processTreeTerminated(), "all captured descendants must be confirmed terminated");
        long pid = Long.parseLong(Files.readString(pidFile).strip());
        ProcessHandle descendant = ProcessHandle.of(pid).orElseThrow();
        assertFalse(descendant.isAlive(), "spawned child process must not survive its parent timeout");
    }

    @Test
    void continuousStdoutIsCapped() {
        ProcessRunner.Result result = ProcessRunner.run(child("flood-stdout"), Duration.ofSeconds(20), 64 * 1024);
        assertEquals(ProcessRunner.Status.SUCCESS, result.status());
        assertTrue(result.outputTruncated());
        assertTrue(result.stdout().length() <= 64 * 1024, "stdout length " + result.stdout().length());
    }

    @Test
    void continuousStderrIsCapped() {
        ProcessRunner.Result result = ProcessRunner.run(child("flood-stderr"), Duration.ofSeconds(20), 64 * 1024);
        assertEquals(ProcessRunner.Status.SUCCESS, result.status());
        assertTrue(result.outputTruncated());
        assertTrue(result.stderr().length() <= 64 * 1024, "stderr length " + result.stderr().length());
    }

    @Test
    void floodingBothStreamsCompletesWithoutDeadlock() {
        ProcessRunner.Result result = ProcessRunner.run(child("flood-both"), Duration.ofSeconds(20), 32 * 1024);
        assertEquals(ProcessRunner.Status.SUCCESS, result.status());
        assertTrue(result.outputTruncated());
        assertTrue(result.stdout().length() <= 32 * 1024);
        assertTrue(result.stderr().length() <= 32 * 1024);
    }

    @Test
    void missingBinaryIsExecutionFailure() {
        ProcessRunner.Result result = ProcessRunner.run(
                List.of("jinit-nonexistent-binary-for-test"), Duration.ofSeconds(5));
        assertEquals(ProcessRunner.Status.EXECUTION_FAILURE, result.status());
        assertEquals(-1, result.exitCode());
    }

    @Test
    void interruptionTerminatesChildAndRestoresInterruptFlag() throws Exception {
        AtomicReference<ProcessRunner.Result> outcome = new AtomicReference<>();
        AtomicBoolean interruptPreserved = new AtomicBoolean(false);
        CountDownLatch started = new CountDownLatch(1);
        Thread worker = new Thread(() -> {
            started.countDown();
            outcome.set(ProcessRunner.run(child("hang"), Duration.ofSeconds(60)));
            interruptPreserved.set(Thread.currentThread().isInterrupted());
        }, "process-runner-interrupt-test");
        worker.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        Thread.sleep(500);
        worker.interrupt();
        worker.join(15_000);
        assertFalse(worker.isAlive(), "interrupted run must return promptly");
        assertNotNull(outcome.get());
        assertEquals(ProcessRunner.Status.INTERRUPTED, outcome.get().status());
        assertTrue(outcome.get().processTreeTerminated());
        assertTrue(interruptPreserved.get(), "interrupt flag must be restored for the caller");
    }

    @Test
    void toolchainDetectionStillReadsVersionProbes() {
        JavaToolchainManager.Detection detection = JavaToolchainManager.detect();
        assertFalse(detection.javaVersion().isBlank(), "java -version probe must return output");
        assertFalse(detection.javaVersion().equals("não encontrado"), detection.javaVersion());
    }
}
