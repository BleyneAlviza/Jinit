package io.jinit.toolchain;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Adds operating-system process containment to ProcessRunner.
 *
 * Linux commands are launched in a fresh POSIX session/process group using
 * util-linux setsid. Windows commands are created suspended, assigned to a
 * Windows Job Object configured with JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE, and
 * only then resumed. Unsupported operating systems retain ProcessHandle's
 * best-effort fallback in ProcessRunner.
 */
final class NativeProcessIsolation {
    private enum Kind { POSIX_GROUP, WINDOWS_JOB, FALLBACK }

    private record LaunchInfo(Kind kind, Path helperScript, String signalExecutable) { }

    private static final Map<Long, LaunchInfo> LAUNCHES = new ConcurrentHashMap<>();

    private NativeProcessIsolation() { }

    static Process start(List<String> command, Path directory, boolean inheritInput,
                         Map<String, String> environment) throws IOException {
        requireExecutable(command, environment);
        if (isWindows()) return startWindows(command, directory, inheritInput, environment);
        if (isLinux()) return startLinux(command, directory, inheritInput, environment);

        ProcessBuilder builder = builder(command, directory, inheritInput, environment);
        Process process = builder.start();
        LAUNCHES.put(process.pid(), new LaunchInfo(Kind.FALLBACK, null, null));
        return process;
    }

    /** Preserve ProcessBuilder's launch-time missing-executable semantics before wrapping the command. */
    private static void requireExecutable(List<String> command, Map<String, String> environment) throws IOException {
        if (command == null || command.isEmpty() || command.get(0) == null || command.get(0).isBlank()) {
            throw new IOException("command executable is missing");
        }
        String executable = command.get(0);
        Path supplied = Path.of(executable);
        boolean explicitPath = supplied.isAbsolute()
                || executable.contains("/") || executable.contains("\\");
        if (explicitPath) {
            if (!Files.isRegularFile(supplied) || (!isWindows() && !Files.isExecutable(supplied))) {
                throw new IOException("Cannot run program " + executable + ": executable not found");
            }
            return;
        }

        String path = environment == null ? null : environment.get("PATH");
        if (path == null || path.isBlank()) path = System.getenv("PATH");
        String extensions = isWindows() ? System.getenv("PATHEXT") : "";
        List<String> candidates = new ArrayList<>();
        candidates.add(executable);
        if (isWindows() && !executable.contains(".")) {
            if (extensions == null || extensions.isBlank()) extensions = ".COM;.EXE;.BAT;.CMD";
            for (String extension : extensions.split(";")) candidates.add(executable + extension);
        }
        if (path != null) {
            for (String entry : path.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
                if (entry.isBlank()) continue;
                for (String candidateName : candidates) {
                    Path candidate = Path.of(entry).resolve(candidateName);
                    if (Files.isRegularFile(candidate) && (isWindows() || Files.isExecutable(candidate))) return;
                }
            }
        }
        throw new IOException("Cannot run program " + executable + ": executable not found on PATH");
    }

    private static Process startLinux(List<String> command, Path directory, boolean inheritInput,
                                      Map<String, String> environment) throws IOException {
        String setsid = findExecutable("setsid");
        String kill = findExecutable("kill");
        if (setsid == null || kill == null) {
            throw new IOException("Linux process isolation requires the setsid and kill utilities");
        }
        List<String> isolated = new ArrayList<>();
        isolated.add(setsid);
        isolated.add("--wait");
        isolated.add("--");
        isolated.addAll(command);
        Process process = builder(isolated, directory, inheritInput, environment).start();
        LAUNCHES.put(process.pid(), new LaunchInfo(Kind.POSIX_GROUP, null, kill));
        return process;
    }

    private static Process startWindows(List<String> command, Path directory, boolean inheritInput,
                                        Map<String, String> environment) throws IOException {
        Path helper = Files.createTempFile("jinit-job-object-", ".ps1");
        try {
            Files.writeString(helper, windowsHelperScript(), StandardCharsets.UTF_8);
            try {
                Files.setPosixFilePermissions(helper, Set.of(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Windows ACLs inherit from the user's private temporary directory.
            }
            String commandLine = command.stream()
                    .map(NativeProcessIsolation::quoteWindowsArgument)
                    .reduce((left, right) -> left + " " + right)
                    .orElseThrow();
            String encoded = Base64.getEncoder().encodeToString(
                    commandLine.getBytes(StandardCharsets.UTF_16LE));
            List<String> helperCommand = List.of(
                    "powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-File", helper.toString(), encoded);
            Process process = builder(helperCommand, directory, inheritInput, environment).start();
            LAUNCHES.put(process.pid(), new LaunchInfo(Kind.WINDOWS_JOB, helper, null));
            return process;
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(helper);
            throw failure;
        }
    }

    private static ProcessBuilder builder(List<String> command, Path directory, boolean inheritInput,
                                          Map<String, String> environment) {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (directory != null) builder.directory(directory.toFile());
        if (inheritInput) builder.redirectInput(ProcessBuilder.Redirect.INHERIT);
        if (environment != null) builder.environment().putAll(environment);
        return builder;
    }

    static boolean isIsolated(Process process) {
        LaunchInfo info = LAUNCHES.get(process.pid());
        return info != null && info.kind() != Kind.FALLBACK;
    }

    static boolean terminate(Process process) {
        LaunchInfo info = LAUNCHES.get(process.pid());
        if (info == null) return false;
        try {
            return switch (info.kind()) {
                case POSIX_GROUP -> terminatePosixGroup(process, info.signalExecutable());
                case WINDOWS_JOB -> terminateWindowsJob(process);
                case FALLBACK -> false;
            };
        } catch (Exception failure) {
            return false;
        }
    }

    private static boolean terminatePosixGroup(Process process, String kill) throws InterruptedException {
        long groupId = process.pid();
        signalGroup(kill, "TERM", groupId);
        if (waitForGroupToDisappear(process, kill, groupId, Duration.ofMillis(500))) return true;
        signalGroup(kill, "KILL", groupId);
        return waitForGroupToDisappear(process, kill, groupId, Duration.ofSeconds(5));
    }

    private static void signalGroup(String kill, String signal, long groupId) {
        try {
            Process signalProcess = new ProcessBuilder(kill, "-" + signal, "--", "-" + groupId)
                    .redirectErrorStream(true).start();
            if (!signalProcess.waitFor(2, TimeUnit.SECONDS)) signalProcess.destroyForcibly();
        } catch (IOException ignored) {
            // The caller confirms whether the process group disappeared.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean waitForGroupToDisappear(Process process, String kill, long groupId,
                                                    Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (!groupExists(kill, groupId)) {
                process.waitFor(100, TimeUnit.MILLISECONDS);
                return !groupExists(kill, groupId);
            }
            process.waitFor(25, TimeUnit.MILLISECONDS);
        }
        return !groupExists(kill, groupId);
    }

    private static boolean groupExists(String kill, long groupId) {
        try {
            Process probe = new ProcessBuilder(kill, "-0", "--", "-" + groupId)
                    .redirectErrorStream(true).start();
            return probe.waitFor(1, TimeUnit.SECONDS) ? probe.exitValue() == 0 : true;
        } catch (IOException failure) {
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private static boolean terminateWindowsJob(Process helper) throws InterruptedException {
        // The PowerShell host owns the Job Object handle. Killing the host closes
        // that handle; KILL_ON_JOB_CLOSE then terminates every assigned process,
        // including descendants that ProcessHandle could not enumerate.
        helper.destroyForcibly();
        return helper.waitFor(5, TimeUnit.SECONDS);
    }

    static void release(Process process) {
        LaunchInfo info = LAUNCHES.remove(process.pid());
        if (info != null && info.helperScript() != null) {
            try {
                Files.deleteIfExists(info.helperScript());
            } catch (IOException ignored) {
                info.helperScript().toFile().deleteOnExit();
            }
        }
    }

    private static String findExecutable(String name) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String entry : path.split(java.io.File.pathSeparator)) {
            if (entry.isBlank()) continue;
            Path candidate = Path.of(entry).resolve(name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate.toAbsolutePath().toString();
            }
        }
        return null;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
    }

    private static String quoteWindowsArgument(String value) {
        if (!value.isEmpty() && value.chars().noneMatch(c -> Character.isWhitespace(c) || c == '"')) {
            return value;
        }
        StringBuilder quoted = new StringBuilder("\"");
        int slashes = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                slashes++;
            } else if (c == '"') {
                quoted.append("\\".repeat(slashes * 2 + 1)).append('"');
                slashes = 0;
            } else {
                quoted.append("\\".repeat(slashes)).append(c);
                slashes = 0;
            }
        }
        quoted.append("\\".repeat(slashes * 2)).append('"');
        return quoted.toString();
    }

    private static String windowsHelperScript() {
        return """
                $ErrorActionPreference = 'Stop'
                $source = @'
                using System;
                using System.Runtime.InteropServices;
                using System.Text;

                namespace JInitNative {
                    public static class JobLauncher {
                        const uint CREATE_SUSPENDED = 0x00000004;
                        const uint STARTF_USESTDHANDLES = 0x00000100;
                        const uint JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000;
                        const uint INFINITE = 0xFFFFFFFF;

                        [StructLayout(LayoutKind.Sequential)]
                        struct STARTUPINFO {
                            public int cb;
                            public string lpReserved;
                            public string lpDesktop;
                            public string lpTitle;
                            public uint dwX, dwY, dwXSize, dwYSize;
                            public uint dwXCountChars, dwYCountChars, dwFillAttribute, dwFlags;
                            public short wShowWindow, cbReserved2;
                            public IntPtr lpReserved2, hStdInput, hStdOutput, hStdError;
                        }

                        [StructLayout(LayoutKind.Sequential)]
                        struct PROCESS_INFORMATION {
                            public IntPtr hProcess, hThread;
                            public uint dwProcessId, dwThreadId;
                        }

                        [StructLayout(LayoutKind.Sequential)]
                        struct IO_COUNTERS {
                            public ulong ReadOperationCount, WriteOperationCount, OtherOperationCount;
                            public ulong ReadTransferCount, WriteTransferCount, OtherTransferCount;
                        }

                        [StructLayout(LayoutKind.Sequential)]
                        struct BASIC_LIMIT_INFORMATION {
                            public long PerProcessUserTimeLimit, PerJobUserTimeLimit;
                            public uint LimitFlags;
                            public UIntPtr MinimumWorkingSetSize, MaximumWorkingSetSize;
                            public uint ActiveProcessLimit;
                            public UIntPtr Affinity;
                            public uint PriorityClass, SchedulingClass;
                        }

                        [StructLayout(LayoutKind.Sequential)]
                        struct EXTENDED_LIMIT_INFORMATION {
                            public BASIC_LIMIT_INFORMATION BasicLimitInformation;
                            public IO_COUNTERS IoInfo;
                            public UIntPtr ProcessMemoryLimit, JobMemoryLimit;
                            public UIntPtr PeakProcessMemoryUsed, PeakJobMemoryUsed;
                        }

                        [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
                        static extern IntPtr CreateJobObject(IntPtr attributes, string name);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern bool SetInformationJobObject(IntPtr job, int infoClass,
                            ref EXTENDED_LIMIT_INFORMATION info, uint length);
                        [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
                        static extern bool CreateProcess(string applicationName, StringBuilder commandLine,
                            IntPtr processAttributes, IntPtr threadAttributes, bool inheritHandles,
                            uint creationFlags, IntPtr environment, string currentDirectory,
                            ref STARTUPINFO startupInfo, out PROCESS_INFORMATION processInformation);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern uint ResumeThread(IntPtr thread);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern uint WaitForSingleObject(IntPtr handle, uint milliseconds);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern bool GetExitCodeProcess(IntPtr process, out uint exitCode);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern bool TerminateProcess(IntPtr process, uint exitCode);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern bool CloseHandle(IntPtr handle);
                        [DllImport("kernel32.dll", SetLastError=true)]
                        static extern IntPtr GetStdHandle(int standardHandle);

                        public static int Run(string commandLine) {
                            IntPtr job = CreateJobObject(IntPtr.Zero, null);
                            if (job == IntPtr.Zero) return 126;
                            PROCESS_INFORMATION process = new PROCESS_INFORMATION();
                            try {
                                EXTENDED_LIMIT_INFORMATION limits = new EXTENDED_LIMIT_INFORMATION();
                                limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
                                if (!SetInformationJobObject(job, 9, ref limits,
                                    (uint)Marshal.SizeOf(typeof(EXTENDED_LIMIT_INFORMATION)))) return 126;

                                STARTUPINFO startup = new STARTUPINFO();
                                startup.cb = Marshal.SizeOf(typeof(STARTUPINFO));
                                startup.dwFlags = STARTF_USESTDHANDLES;
                                startup.hStdInput = GetStdHandle(-10);
                                startup.hStdOutput = GetStdHandle(-11);
                                startup.hStdError = GetStdHandle(-12);

                                if (!CreateProcess(null, new StringBuilder(commandLine), IntPtr.Zero,
                                    IntPtr.Zero, true, CREATE_SUSPENDED, IntPtr.Zero,
                                    Environment.CurrentDirectory, ref startup, out process)) return 126;

                                if (!AssignProcessToJobObject(job, process.hProcess)) {
                                    TerminateProcess(process.hProcess, 126);
                                    return 126;
                                }
                                if (ResumeThread(process.hThread) == 0xFFFFFFFF) {
                                    TerminateProcess(process.hProcess, 126);
                                    return 126;
                                }

                                WaitForSingleObject(process.hProcess, INFINITE);
                                uint exitCode;
                                if (!GetExitCodeProcess(process.hProcess, out exitCode)) exitCode = 126;
                                // A Job Object is signalled only after every assigned
                                // descendant has exited, not merely the root command.
                                // Closing the Job Object handle in finally applies KILL_ON_JOB_CLOSE to remaining descendants.
                                return unchecked((int)exitCode);
                            } finally {
                                if (process.hThread != IntPtr.Zero) CloseHandle(process.hThread);
                                if (process.hProcess != IntPtr.Zero) CloseHandle(process.hProcess);
                                CloseHandle(job);
                            }
                        }
                    }
                }
                '@
                try {
                    Add-Type -TypeDefinition $source -Language CSharp
                    $line = [Text.Encoding]::Unicode.GetString([Convert]::FromBase64String($args[0]))
                    exit [JInitNative.JobLauncher]::Run($line)
                } catch {
                    [Console]::Error.WriteLine('JInit could not establish a Windows Job Object for the child process.')
                    exit 126
                }
                """;
    }
}
