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
     * Creates an isolated Maven-wrapper snapshot: the executable script and its
     * .mvn/wrapper configuration are copied into the same private directory.
     * Maven Wrapper resolves maven-wrapper.properties relative to the script,
     * so copying only mvnw breaks a legitimate project start.
     */
    public static Snapshot snapshotMavenWrapperInside(Path projectRoot, Path wrapperScript) throws IOException {
        Snapshot snapshot = snapshotInside(projectRoot, wrapperScript);
        boolean complete = false;
        try {
            Path root = canonicalRoot(projectRoot);
            Path wrapperDirectory = root.resolve(".mvn/wrapper");
            if (Files.isSymbolicLink(wrapperDirectory)
                    || !Files.isDirectory(wrapperDirectory, LinkOption.NOFOLLOW_LINKS)) {
                throw new OutsideProjectException("Maven wrapper configuration directory is missing or unsafe.");
            }

            Path realDirectory = wrapperDirectory.toRealPath();
            if (!realDirectory.startsWith(root)
                    || !Files.isRegularFile(realDirectory.resolve("maven-wrapper.properties"),
                            LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(realDirectory.resolve("maven-wrapper.properties"))) {
                throw new OutsideProjectException("Maven wrapper properties are missing or outside the project.");
            }

            Path targetDirectory = snapshot.directory.resolve(".mvn/wrapper");
            Files.createDirectories(targetDirectory);
            int copiedFiles = 0;
            long copiedBytes = 0;
            try (var paths = Files.walk(realDirectory)) {
                for (Path source : paths.sorted().toList()) {
                    if (source.equals(realDirectory)) continue;
                    if (Files.isSymbolicLink(source)) {
                        throw new OutsideProjectException("Symlinks are not allowed in Maven wrapper configuration.");
                    }
                    Path real = source.toRealPath(LinkOption.NOFOLLOW_LINKS);
                    if (!real.startsWith(root)) {
                        throw new OutsideProjectException("Maven wrapper configuration escapes the project.");
                    }
                    Path relative = realDirectory.relativize(real);
                    Path target = targetDirectory.resolve(relative).normalize();
                    if (!target.startsWith(targetDirectory)) {
                        throw new OutsideProjectException("Maven wrapper configuration path traversal was rejected.");
                    }
                    if (Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
                        Files.createDirectories(target);
                        continue;
                    }
                    if (!Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
                        throw new OutsideProjectException("Unsupported file in Maven wrapper configuration.");
                    }
                    long size = Files.size(real);
                    if (size < 0 || size > 4L * 1024 * 1024 || ++copiedFiles > 32
                            || copiedBytes + size > 8L * 1024 * 1024) {
                        throw new OutsideProjectException("Maven wrapper configuration exceeds snapshot limits.");
                    }
                    copyVerifiedFile(real, target, size);
                    copiedBytes += size;
                }
            }
            complete = true;
            return snapshot;
        } finally {
            if (!complete) snapshot.close();
        }
    }

    private static void copyVerifiedFile(Path source, Path target, long maximumBytes) throws IOException {
        BasicFileAttributes before = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.isSymbolicLink() || before.size() > maximumBytes) {
            throw new OutsideProjectException("Maven wrapper configuration file changed before snapshot.");
        }
        try (SeekableByteChannel input = Files.newByteChannel(source,
                    Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
             SeekableByteChannel output = Files.newByteChannel(target,
                    Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
            ByteBuffer buffer = ByteBuffer.allocate(16 * 1024);
            long copied = 0;
            while (input.read(buffer) >= 0) {
                buffer.flip();
                while (buffer.hasRemaining()) {
                    int written = output.write(buffer);
                    copied += written;
                    if (copied > maximumBytes) {
                        throw new OutsideProjectException("Maven wrapper configuration file grew during snapshot.");
                    }
                }
                buffer.clear();
            }
        }
        BasicFileAttributes after = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!sameSource(before, after) || Files.size(target) != before.size()) {
            throw new OutsideProjectException("Maven wrapper configuration changed during snapshot.");
        }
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
