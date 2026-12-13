package io.jinit.cli;

import java.io.IOException;
import java.io.Serial;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.FileTime;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Validates and snapshots project scripts before execution. Commands run from
 * a private temporary copy, so replacing the original path after validation
 * cannot redirect ProcessBuilder to a different executable.
 */
public final class ProjectScriptGuard {
    private ProjectScriptGuard() { }

    public static final class OutsideProjectException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;
        public OutsideProjectException(String message) { super(message); }
    }

    public static final class Snapshot implements AutoCloseable {
        private final Path directory;
        private final Path path;

        private Snapshot(Path directory, Path path) {
            this.directory = directory;
            this.path = path;
        }

        public Path path() { return path; }

        @Override public void close() throws IOException {
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
            try (var paths = Files.walk(directory)) {
                for (Path item : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(item);
                }
            }
        }
    }

    public static Path canonicalRoot(Path projectRoot) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot");
        Path absolute = projectRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(absolute)) throw new NoSuchFileException(absolute.toString());
        return absolute.toRealPath();
    }

    public static Path requireInside(Path projectRoot, Path candidate) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot");
        Objects.requireNonNull(candidate, "candidate");
        Path root = canonicalRoot(projectRoot);
        Path lexical = candidate.isAbsolute() ? candidate.normalize() : root.resolve(candidate).normalize();

        if (lexical.startsWith(root)) {
            Path current = root;
            for (Path part : root.relativize(lexical)) {
                current = current.resolve(part);
                if (Files.isSymbolicLink(current)) {
                    Path resolved = current.toRealPath();
                    if (!resolved.startsWith(root)) {
                        throw new OutsideProjectException("Symbolic link escapes the project: " + current);
                    }
                }
            }
        }

        Path real;
        try {
            real = lexical.toRealPath();
        } catch (NoSuchFileException ex) {
            throw new OutsideProjectException("Script not found inside the project: " + candidate);
        }
        if (real.equals(root) || !real.startsWith(root)) {
            throw new OutsideProjectException("Script resolves outside the project: " + candidate);
        }
        if (!Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
            throw new OutsideProjectException("Script is not a regular file: " + candidate);
        }
        return real;
    }

    /**
     * Copies a validated regular file into a user-private temporary directory.
     * NOFOLLOW_LINKS protects the final component during open; file identity,
     * size and modification time are checked again after the copy. Execution
     * uses only the private snapshot, not the project-controlled source path.
     */
    public static Snapshot snapshotInside(Path projectRoot, Path candidate) throws IOException {
        Path real = requireInside(projectRoot, candidate);
        BasicFileAttributes before = Files.readAttributes(real, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.isSymbolicLink()) {
            throw new OutsideProjectException("Script changed type before snapshot: " + candidate);
        }

        Path directory = createPrivateTempDirectory();
        Path snapshot = directory.resolve(real.getFileName().toString());
        boolean complete = false;
        try {
            try (SeekableByteChannel input = Files.newByteChannel(real,
                         Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
                 SeekableByteChannel output = Files.newByteChannel(snapshot,
                         Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
                ByteBuffer buffer = ByteBuffer.allocate(16 * 1024);
                while (input.read(buffer) >= 0) {
                    buffer.flip();
                    while (buffer.hasRemaining()) output.write(buffer);
                    buffer.clear();
                }
            }

            BasicFileAttributes after = Files.readAttributes(real, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!sameSource(before, after) || Files.size(snapshot) != before.size()) {
                throw new OutsideProjectException("Script changed while the execution snapshot was being created.");
            }
            copyExecutablePermission(real, snapshot);
            complete = true;
            return new Snapshot(directory, snapshot);
        } finally {
            if (!complete) {
                try (var paths = Files.walk(directory)) {
                    for (Path item : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                        Files.deleteIfExists(item);
                    }
                }
            }
        }
    }

    private static Path createPrivateTempDirectory() throws IOException {
        try {
            return Files.createTempDirectory("jinit-start-",
                    PosixFilePermissions.asFileAttribute(EnumSet.of(
                            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                            PosixFilePermission.OWNER_EXECUTE)));
        } catch (UnsupportedOperationException ex) {
            return Files.createTempDirectory("jinit-start-");
        }
    }

    private static boolean sameSource(BasicFileAttributes before, BasicFileAttributes after) {
        Object firstKey = before.fileKey();
        Object secondKey = after.fileKey();
        return before.isRegularFile() && after.isRegularFile()
                && (firstKey == null || secondKey == null || firstKey.equals(secondKey))
                && before.size() == after.size()
                && before.lastModifiedTime().equals(after.lastModifiedTime());
    }

    private static void copyExecutablePermission(Path source, Path target) {
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(source, LinkOption.NOFOLLOW_LINKS);
            if (permissions.contains(PosixFilePermission.OWNER_EXECUTE)) {
                permissions.add(PosixFilePermission.OWNER_EXECUTE);
                Files.setPosixFilePermissions(target, permissions);
            }
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows invokes .cmd/.ps1 files through their interpreter.
        }
    }
}
