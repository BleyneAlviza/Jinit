package io.jinit.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectScriptGuardTest {
    @TempDir Path temp;
    private Path project;
    private Path outside;

    @BeforeEach
    void setUp() throws Exception {
        project = Files.createDirectories(temp.resolve("project"));
        outside = Files.createDirectories(temp.resolve("outside"));
    }

    private static void symlink(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException ex) {
            Assumptions.abort("symlinks unavailable on this platform: " + ex);
        }
    }

    @Test
    void regularScriptInsideProjectPasses() throws Exception {
        Path mvnw = Files.writeString(project.resolve("mvnw"), "#!/bin/sh\n");
        Path real = ProjectScriptGuard.requireInside(project, mvnw);
        assertEquals(mvnw.toRealPath(), real);
        assertTrue(real.startsWith(project.toRealPath()));
    }

    @Test
    void relativeCandidateInsideProjectPasses() throws Exception {
        Files.writeString(project.resolve("mvnw"), "#!/bin/sh\n");
        Path real = ProjectScriptGuard.requireInside(project, Path.of("mvnw"));
        assertEquals(project.resolve("mvnw").toRealPath(), real);
    }

    @Test
    void scriptSymlinkToOutsideIsRejected() throws Exception {
        Path evil = Files.writeString(outside.resolve("mvnw"), "#!/bin/sh\nevil\n");
        symlink(project.resolve("mvnw"), evil);
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, project.resolve("mvnw")));
    }

    @Test
    void parentDirectorySymlinkToOutsideIsRejected() throws Exception {
        Path evilDir = Files.createDirectories(outside.resolve("scripts"));
        Files.writeString(evilDir.resolve("bootstrap-env.sh"), "#!/bin/sh\nevil\n");
        symlink(project.resolve("scripts"), evilDir);
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, project.resolve("scripts/bootstrap-env.sh")));
    }

    @Test
    void symlinkStayingInsideProjectPasses() throws Exception {
        Path realScript = Files.writeString(project.resolve("real-mvnw"), "#!/bin/sh\n");
        symlink(project.resolve("mvnw"), realScript);
        Path real = ProjectScriptGuard.requireInside(project, project.resolve("mvnw"));
        assertEquals(realScript.toRealPath(), real);
    }

    @Test
    void snapshotIsIndependentFromLaterProjectFileChanges() throws Exception {
        Path script = Files.writeString(project.resolve("mvnw"), "#!/bin/sh\necho original\n");
        try (ProjectScriptGuard.Snapshot snapshot = ProjectScriptGuard.snapshotInside(project, script)) {
            assertTrue(snapshot.path().startsWith(Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath()));
            assertEquals("#!/bin/sh\necho original\n", Files.readString(snapshot.path()));
            Files.writeString(script, "#!/bin/sh\necho replaced\n");
            assertEquals("#!/bin/sh\necho original\n", Files.readString(snapshot.path()),
                    "execution snapshot must not follow later source changes");
            assertTrue(Files.exists(snapshot.path()));
        }
    }

    @Test
    void mavenWrapperSnapshotIncludesConfigurationBesidePrivateScript() throws Exception {
        Path wrapper = Files.writeString(project.resolve("mvnw"), "#!/bin/sh\\n");
        Path wrapperConfig = Files.createDirectories(project.resolve(".mvn/wrapper"));
        Files.writeString(wrapperConfig.resolve("maven-wrapper.properties"), "distributionUrl=https://example.invalid/maven.zip\\n");
        Files.writeString(wrapperConfig.resolve("maven-wrapper.jar"), "wrapper-jar-fixture");

        try (ProjectScriptGuard.Snapshot snapshot =
                     ProjectScriptGuard.snapshotMavenWrapperInside(project, wrapper)) {
            assertTrue(Files.isRegularFile(snapshot.path()));
            assertTrue(Files.isRegularFile(snapshot.path().getParent().resolve(".mvn/wrapper/maven-wrapper.properties")));
            assertEquals("wrapper-jar-fixture",
                    Files.readString(snapshot.path().getParent().resolve(".mvn/wrapper/maven-wrapper.jar")));
            Files.writeString(wrapperConfig.resolve("maven-wrapper.properties"), "changed");
            assertTrue(Files.readString(snapshot.path().getParent()
                    .resolve(".mvn/wrapper/maven-wrapper.properties")).contains("distributionUrl="));
        }
    }

    @Test
    void mavenWrapperSnapshotRejectsSymlinkedConfiguration() throws Exception {
        Path wrapper = Files.writeString(project.resolve("mvnw"), "#!/bin/sh\\n");
        Path external = Files.writeString(outside.resolve("maven-wrapper.properties"), "untrusted");
        Path wrapperConfig = Files.createDirectories(project.resolve(".mvn/wrapper"));
        symlink(wrapperConfig.resolve("maven-wrapper.properties"), external);
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.snapshotMavenWrapperInside(project, wrapper));
    }

    @Test
    void snapshotRejectsSymlinkToOutsideProject() throws Exception {
        Path evil = Files.writeString(outside.resolve("mvnw"), "#!/bin/sh\nevil\n");
        symlink(project.resolve("mvnw"), evil);
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.snapshotInside(project, project.resolve("mvnw")));
    }

    @Test
    void missingScriptIsRejected() {
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, project.resolve("mvnw")));
    }

    @Test
    void dotDotTraversalToOutsideIsRejected() throws Exception {
        Files.writeString(outside.resolve("mvnw"), "#!/bin/sh\nevil\n");
        Path traversal = project.resolve("../outside/mvnw");
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, traversal));
    }

    @Test
    void absolutePathOutsideProjectIsRejected() throws Exception {
        Path evil = Files.writeString(outside.resolve("mvnw"), "#!/bin/sh\nevil\n");
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, evil));
    }

    @Test
    void directoryCandidateIsRejected() throws Exception {
        assertThrows(ProjectScriptGuard.OutsideProjectException.class,
                () -> ProjectScriptGuard.requireInside(project, project));
    }
}
