package io.jinit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

/** Guards the delivery contract that cannot be asserted by a normal unit test. */
class PackagingContractTest {
    @Test
    void packageScriptBuildsTwoVerifiedArchivesWithoutChecksumFiles() throws Exception {
        String script = Files.readString(Path.of("scripts/package.sh"), StandardCharsets.UTF_8);
        assertTrue(script.contains("dist/jinit-$VERSION-linux.tar.gz"), script);
        assertTrue(script.contains("dist/jinit-$VERSION-source.zip"), script);
        assertTrue(script.contains("bin scripts src docs"), "source archive must include bin and scripts");
        assertTrue(script.contains("tar -xzf"), "app image extraction must be tested");
        assertTrue(script.contains("unzip -q"), "source archive extraction must be tested");
        assertTrue(script.contains("[[ -x \"$APP_CHECK/jinit/bin/jinit\" ]]"), "app launcher must stay executable");
        assertTrue(script.contains("[[ -x \"$SOURCE_CHECK/bin/jinit\""), "source launchers must stay executable");
        assertTrue(script.contains("grep -qE '(^|/)\\.env$'"), "archives must be checked for .env");
        assertFalse(script.matches("(?s).*sha256sum[^\\n]*>\\s*[\"']?dist/SHA256SUMS.*"),
                "the delivery must not create a separate checksum file");
        assertFalse(script.contains("jpackage --name jinit --app-version \"$APP_VERSION\" --input build/package-input --main-jar jinit.jar \\\n  --dest build/package --type deb"),
                "package script must not create a third deliverable");
    }

    @Test
    void sourceScriptsAreExecutableInTheWorkingTree() {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX executable bits are not available on this platform");
        for (String relative : new String[]{"bin/jinit", "scripts/build.sh", "scripts/test.sh", "scripts/package.sh",
                "scripts/install.sh", "scripts/uninstall.sh", "jinit"}) {
            Path path = Path.of(relative);
            assertTrue(Files.isRegularFile(path), relative);
            assertTrue(Files.isExecutable(path), relative + " must be executable");
        }
    }
}
