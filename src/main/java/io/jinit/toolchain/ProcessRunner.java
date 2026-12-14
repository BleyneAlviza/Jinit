package io.jinit.toolchain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Runs child processes with bounded execution and output collection.
 * Timeouts and interruption terminate the complete observable process tree,
 * not only the direct ProcessBuilder child.
 */
public final class ProcessRunner {
    public enum Status {
        SUCCESS, NON_ZERO_EXIT, TIMEOUT, INTERRUPTED, EXECUTION_FAILURE, TERMINATION_FAILED
    }

    public record Result(Status status, int exitCode, String stdout, String stderr,
                         boolean outputTruncated, boolean processTreeTerminated) { }

    public static final int DEFAULT_MAX_BYTES_PER_STREAM = 1024 * 1024;

    private ProcessRunner() { }

    public static Result run(List<String> command, Duration timeout) {
        return run(command, timeout, DEFAULT_MAX_BYTES_PER_STREAM);
    }

    public static Result run(List<String> command, Duration timeout, int maxBytesPerStream) {
        validate(command, timeout);
        if (maxBytesPerStream < 0) {
            throw new IllegalArgumentException("maxBytesPerStream must not be negative");
        }

        Process process;
        try {
            process = NativeProcessIsolation.start(command, null, false, Map.of());
        } catch (IOException ex) {
            return failed(ex);
        }

        BoundedBuffer stdout = new BoundedBuffer(maxBytesPerStream);
        BoundedBuffer stderr = new BoundedBuffer(maxBytesPerStream);
        Thread stdoutDrainer = drainer(process.getInputStream(), stdout, "jinit-process-stdout");
        Thread stderrDrainer = drainer(process.getErrorStream(), stderr, "jinit-process-stderr");
        stdoutDrainer.start();
        stderrDrainer.start();

        Status status;
        int exitCode = -1;
        boolean treeTerminated = true;
        boolean interrupted = false;
        try {
            if (process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                exitCode = process.exitValue();
                status = exitCode == 0 ? Status.SUCCESS : Status.NON_ZERO_EXIT;
            } else {
                treeTerminated = terminateTree(process);
                status = treeTerminated ? Status.TIMEOUT : Status.TERMINATION_FAILED;
            }
        } catch (InterruptedException ex) {
            interrupted = true;
            treeTerminated = terminateTree(process);
            status = treeTerminated ? Status.INTERRUPTED : Status.TERMINATION_FAILED;
        } finally {
            closeQuietly(process);
            joinQuietly(stdoutDrainer, 500);
            joinQuietly(stderrDrainer, 500);
            NativeProcessIsolation.release(process);
            if (interrupted) Thread.currentThread().interrupt();
        }

        if (status == Status.SUCCESS || status == Status.NON_ZERO_EXIT) {
            joinQuietly(stdoutDrainer, 2000);
            joinQuietly(stderrDrainer, 2000);
        }
        return new Result(status, exitCode, stdout.text(), stderr.text(),
                stdout.truncated() || stderr.truncated(), treeTerminated);
    }

    /**
     * Runs a command in a working directory while forwarding output to the
     * console. With a readiness pattern, the timeout applies only until the
     * first matching output line; after readiness, the process remains attached
     * until it exits or the caller interrupts it. Without a pattern, timeout
     * bounds the complete command.
     */
    public static Result runInteractive(Path directory, List<String> command, Duration timeout,
                                        Pattern readinessPattern, Map<String, String> environment) {
        validate(command, timeout);
        if (directory == null) throw new IllegalArgumentException("directory must not be null");

        Process process;
        try {
            process = NativeProcessIsolation.start(command, directory, true, environment);
        } catch (IOException ex) {
            return failed(ex);
        }

        AtomicBoolean ready = new AtomicBoolean(readinessPattern == null);
        Thread stdout = forward(process.getInputStream(), System.out, readinessPattern, ready, "jinit-interactive-stdout");
        Thread stderr = forward(process.getErrorStream(), System.err, readinessPattern, ready, "jinit-interactive-stderr");
        stdout.start();
        stderr.start();

        Status status = Status.SUCCESS;
        int exitCode = -1;
        boolean treeTerminated = true;
        boolean interrupted = false;
        try {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (process.isAlive()) {
                if (readinessPattern != null && ready.get()) {
                    exitCode = process.waitFor();
                    status = exitCode == 0 ? Status.SUCCESS : Status.NON_ZERO_EXIT;
                    break;
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    treeTerminated = terminateTree(process);
                    status = treeTerminated ? Status.TIMEOUT : Status.TERMINATION_FAILED;
                    break;
                }
                process.waitFor(Math.max(1, Math.min(100, TimeUnit.NANOSECONDS.toMillis(remaining))),
                        TimeUnit.MILLISECONDS);
            }
            if (!process.isAlive() && status == Status.SUCCESS) {
                exitCode = process.exitValue();
                status = exitCode == 0 ? Status.SUCCESS : Status.NON_ZERO_EXIT;
            }
        } catch (InterruptedException ex) {
            interrupted = true;
            treeTerminated = terminateTree(process);
            status = treeTerminated ? Status.INTERRUPTED : Status.TERMINATION_FAILED;
        } finally {
            closeQuietly(process);
            joinQuietly(stdout, 1000);
            joinQuietly(stderr, 1000);
            NativeProcessIsolation.release(process);
            if (interrupted) Thread.currentThread().interrupt();
        }
        return new Result(status, exitCode, "", "", false, treeTerminated);
    }

    private static void validate(List<String> command, Duration timeout) {
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    private static Result failed(IOException ex) {
        return new Result(Status.EXECUTION_FAILURE, -1, "",
                ex.getMessage() == null ? "" : ex.getMessage(), false, true);
    }

    private static Thread drainer(InputStream input, BoundedBuffer buffer, String name) {
        Thread thread = new Thread(() -> {
            byte[] chunk = new byte[8192];
            try {
                int read;
                while ((read = input.read(chunk)) >= 0) {
                    if (read > 0) buffer.append(chunk, read);
                }
            } catch (IOException ignored) {
                // Stream closed during termination; whatever was captured stands.
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    private static Thread forward(InputStream input, OutputStream target, Pattern readyPattern,
                                  AtomicBoolean ready, String name) {
        Thread thread = new Thread(() -> {
            byte[] chunk = new byte[8192];
            StringBuilder line = new StringBuilder();
            try {
                int read;
                while ((read = input.read(chunk)) >= 0) {
                    if (read == 0) continue;
                    target.write(chunk, 0, read);
                    target.flush();
                    if (readyPattern != null && !ready.get()) {
                        String decoded = new String(chunk, 0, read, StandardCharsets.UTF_8);
                        for (int i = 0; i < decoded.length(); i++) {
                            char c = decoded.charAt(i);
                            if (c == '\n') {
                                if (readyPattern.matcher(line).find()) ready.set(true);
                                line.setLength(0);
                            } else if (line.length() < 16384 && c != '\r') {
                                line.append(c);
                            }
                        }
                    }
                }
                if (readyPattern != null && !ready.get() && readyPattern.matcher(line).find()) {
                    ready.set(true);
                }
            } catch (IOException ignored) {
                // Output pipe may close when the command is terminated.
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Best-effort cross-platform tree termination using ProcessHandle. Children
     * are signalled before the root so the root cannot immediately orphan them.
     * We retain handles after re-parenting and confirm their exit before return.
     */
    private static boolean terminateTree(Process process) {
        if (NativeProcessIsolation.isIsolated(process)) {
            return NativeProcessIsolation.terminate(process);
        }
        ProcessHandle root = process.toHandle();
        Map<Long, ProcessHandle> handles = new LinkedHashMap<>();
        discoverDescendants(root, handles);
        destroyChildren(handles, false);
        root.destroy();

        waitTree(root, handles, 500, false);
        discoverDescendants(root, handles);
        destroyChildren(handles, true);
        if (root.isAlive()) root.destroyForcibly();

        boolean stopped = waitTree(root, handles, 5000, true);
        discoverDescendants(root, handles);
        destroyChildren(handles, true);
        if (root.isAlive()) root.destroyForcibly();
        return stopped && !root.isAlive() && handles.values().stream().noneMatch(ProcessHandle::isAlive);
    }

    private static void discoverDescendants(ProcessHandle root, Map<Long, ProcessHandle> handles) {
        try (var descendants = root.descendants()) {
            descendants.forEach(handle -> handles.putIfAbsent(handle.pid(), handle));
        }
    }

    private static void destroyChildren(Map<Long, ProcessHandle> handles, boolean forcibly) {
        List<ProcessHandle> children = new ArrayList<>(handles.values());
        for (int i = children.size() - 1; i >= 0; i--) {
            ProcessHandle child = children.get(i);
            if (!child.isAlive()) continue;
            if (forcibly) child.destroyForcibly();
            else child.destroy();
        }
    }

    private static boolean waitTree(ProcessHandle root, Map<Long, ProcessHandle> handles,
                                    long millis, boolean forceNewDescendants) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        boolean interrupted = false;
        while (System.nanoTime() < deadline) {
            if (root.isAlive()) discoverDescendants(root, handles);
            if (forceNewDescendants) destroyChildren(handles, true);
            if (!root.isAlive() && handles.values().stream().noneMatch(ProcessHandle::isAlive)) {
                if (interrupted) Thread.currentThread().interrupt();
                return true;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        return !root.isAlive() && handles.values().stream().noneMatch(ProcessHandle::isAlive);
    }

    private static void closeQuietly(Process process) {
        try { process.getInputStream().close(); } catch (IOException ignored) { }
        try { process.getErrorStream().close(); } catch (IOException ignored) { }
        try { process.getOutputStream().close(); } catch (IOException ignored) { }
    }

    private static void joinQuietly(Thread thread, long millis) {
        boolean interrupted = false;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (true) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) break;
            try {
                thread.join(remaining);
                break;
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private static final class BoundedBuffer {
        private final int maxBytes;
        private final ByteArrayOutputStream captured = new ByteArrayOutputStream();
        private final AtomicBoolean truncated = new AtomicBoolean(false);

        private BoundedBuffer(int maxBytes) { this.maxBytes = maxBytes; }

        synchronized void append(byte[] chunk, int length) {
            int room = maxBytes - captured.size();
            if (room <= 0) {
                truncated.set(true);
                return;
            }
            int kept = Math.min(room, length);
            captured.write(chunk, 0, kept);
            if (kept < length) truncated.set(true);
        }

        synchronized String text() {
            return captured.toString(StandardCharsets.UTF_8);
        }

        boolean truncated() { return truncated.get(); }
    }
}
