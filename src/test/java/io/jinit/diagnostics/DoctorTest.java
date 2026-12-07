package io.jinit.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DoctorTest {
    @TempDir Path temp;

    @Test
    void safeFixesRepairScriptsAndEnvWithoutTouchingOtherFiles() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Files.writeString(temp.resolve("jinit-manifest.json"), "{}");
        Path wrapper = temp.resolve("mvnw");
        Files.writeString(wrapper, "#!/usr/bin/env sh\n");
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rw-r--r--"));
        Path env = temp.resolve(".env");
        Files.writeString(env, "JWT_CURRENT_SECRET=value\n");
        Files.setPosixFilePermissions(env, PosixFilePermissions.fromString("rw-r--r--"));
        Path unrelated = temp.resolve("notes.txt");
        Files.writeString(unrelated, "keep\n");
        Files.setPosixFilePermissions(unrelated, PosixFilePermissions.fromString("rw-r--r--"));

        List<Doctor.Fix> fixes = Doctor.safeFixes(temp);
        assertEquals(2, fixes.size(), fixes.toString());
        assertTrue(fixes.stream().anyMatch(fix -> fix.messageKey().equals("doctor.fix.env")));
        Doctor.applyFixes(temp, fixes);

        assertTrue(Files.isExecutable(wrapper));
        assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(env));
        assertEquals(PosixFilePermissions.fromString("rw-r--r--"), Files.getPosixFilePermissions(unrelated));
        assertTrue(Doctor.safeFixes(temp).isEmpty(), "safe fixes must be idempotent");
    }

    @Test
    void applyFixesRefusesPathsOutsideTheProject() throws Exception {
        Path outside = temp.getParent().resolve("jinit-doctor-outside-" + java.util.UUID.randomUUID() + ".sh");
        Files.writeString(outside, "#!/usr/bin/env sh\n");
        try {
            Doctor.Fix hostile = new Doctor.Fix(outside, "doctor.fix.executable");
            assertThrows(IOException.class, () -> Doctor.applyFixes(temp, List.of(hostile)));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void projectTargetIsComparedWithCompilerRatherThanJinitRuntime() throws Exception {
        Assumptions.assumeTrue(System.getenv("PATH") != null);
        Files.writeString(temp.resolve("jinit-manifest.json"), "{\\"javaVersion\\":\\"99\\"}");
        List<Doctor.Result> results = Doctor.check(temp);
        Doctor.Result target = results.stream()
                .filter(result -> result.code().equals("JAVA_TARGET"))
                .findFirst().orElseThrow();
        assertEquals(Doctor.Status.ERROR, target.status());
        assertTrue(target.detail().contains("compiler="), target.detail());
        assertFalse(target.detail().contains("runtime="), target.detail());
    }

    @Test
    void diagnosticsDoNotPromiseToRepairUnknownProjects() {
        assertTrue(Doctor.safeFixes(temp).isEmpty());
        List<Doctor.Result> results = Doctor.check(temp);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(result -> result.code().equals("PROJECT")));
    }
}
