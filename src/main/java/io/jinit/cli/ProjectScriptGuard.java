package io.jinit.cli;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Validates that a project-provided script really lives inside the project
 * tree before execution. Project files are untrusted input: a wrapper or
 * bootstrap script must never escape the project through a symbolic link
 * (or a Windows junction/reparse point) in itself or in any parent folder.
 */
public final class ProjectScriptGuard {
    private ProjectScriptGuard() { }

    /** Thrown when a candidate script resolves outside the project root. */
    public static final class OutsideProjectException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        public OutsideProjectException(String message) { super(message); }
    }

    /** Canonical (real) form of an existing project directory. */
    public static Path canonicalRoot(Path projectRoot) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot");
        Path absolute = projectRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(absolute)) {
            throw new NoSuchFileException(absolute.toString());
        }
        return absolute.toRealPath();
    }

    /**
     * Resolves {@code candidate} and requires the real path to stay inside the
     * real project root. Rejects missing paths, non-regular files, and any
     * symbolic-link component that points outside the project. Returns the
     * validated real path. Call immediately before execution to minimise the
     * time-of-check/time-of-use window.
     */
    public static Path requireInside(Path projectRoot, Path candidate) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot");
        Objects.requireNonNull(candidate, "candidate");
        Path root = canonicalRoot(projectRoot);
        Path lexical = candidate.isAbsolute()
                ? candidate.normalize()
                : root.resolve(candidate).normalize();

        if (lexical.startsWith(root)) {
            Path current = root;
            for (Path part : root.relativize(lexical)) {
                current = current.resolve(part);
                if (Files.isSymbolicLink(current)) {
                    Path resolved = current.toRealPath();
                    if (!resolved.startsWith(root)) {
                        throw new OutsideProjectException(
                                "Symbolic link escapes the project: " + current);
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
        if (!Files.isRegularFile(real)) {
            throw new OutsideProjectException("Script is not a regular file: " + candidate);
        }
        return real;
    }
}
