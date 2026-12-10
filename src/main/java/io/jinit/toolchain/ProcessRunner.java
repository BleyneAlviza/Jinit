package io.jinit.toolchain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs a child process with a timeout that bounds the whole operation,
 * including output collection. Both output streams are drained concurrently
 * into capped buffers so a verbose child cannot deadlock on a full pipe or
 * exhaust memory.
 */
public final class ProcessRunner {
    public enum Status { SUCCESS, NON_ZERO_EXIT, TIMEOUT, INTERRUPTED, EXECUTION_FAILURE }

    public record Result(Status status, int exitCode, String stdout, String stderr, boolean outputTruncated) { }

    public static final int DEFAULT_MAX_BYTES_PER_STREAM = 1024 * 1024;

    private ProcessRunner() { }

    public static Result run(List<String> command, Duration timeout) {
        return run(command, timeout, DEFAULT_MAX_BYTES_PER_STREAM);
    }

    public static Result run(List<String> command, Duration timeout, int maxBytesPerStream) {
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (maxBytesPerStream < 0) {
            throw new IllegalArgumentException("maxBytesPerStream must not be negative");
        }

        Process process;
        try {
            process = new ProcessBuilder(command).start();
        } catch (IOException ex) {
            return new Result(Status.EXECUTION_FAILURE, -1, "", ex.getMessage() == null ? "" : ex.getMessage(), false);
        }

        BoundedBuffer stdout = new BoundedBuffer(maxBytesPerStream);
        BoundedBuffer stderr = new BoundedBuffer(maxBytesPerStream);
        Thread stdoutDrainer = drainer(process.getInputStream(), stdout, "jinit-process-stdout");
        Thread stderrDrainer = drainer(process.getErrorStream(), stderr, "jinit-process-stderr");
        stdoutDrainer.start();
        stderrDrainer.start();

        Status status;
        int exitCode = -1;
        boolean interrupted = false;
        try {
            if (process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                exitCode = process.exitValue();
                status = exitCode == 0 ? Status.SUCCESS : Status.NON_ZERO_EXIT;
            } else {
                terminate(process);
                status = Status.TIMEOUT;
            }
        } catch (InterruptedException ex) {
            interrupted = true;
            terminateForcibly(process);
            status = Status.INTERRUPTED;
        } finally {
            closeQuietly(process);
            joinQuietly(stdoutDrainer, 500);
            joinQuietly(stderrDrainer, 500);
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (status == Status.SUCCESS || status == Status.NON_ZERO_EXIT) {
            // Streams reach EOF when the process exits; give drainers a bounded chance to finish.
            joinQuietly(stdoutDrainer, 2000);
            joinQuietly(stderrDrainer, 2000);
            if (interrupted) Thread.currentThread().interrupt();
        }
        return new Result(status, exitCode,
                stdout.text(), stderr.text(), stdout.truncated() || stderr.truncated());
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

    private static void terminate(Process process) {
        process.destroy();
        try {
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                terminateForcibly(process);
            }
        } catch (InterruptedException ex) {
            terminateForcibly(process);
            Thread.currentThread().interrupt();
        }
    }

    private static void terminateForcibly(Process process) {
        process.destroyForcibly();
        boolean interrupted = false;
        while (true) {
            try {
                process.waitFor(5, TimeUnit.SECONDS);
                break;
            } catch (InterruptedException ex) {
                interrupted = true;
                process.destroyForcibly();
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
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
