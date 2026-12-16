package io.jinit.toolchain;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Pins generated Maven wrappers to a stable Maven distribution on Maven Central. */
public final class MavenWrapperNormalizer {
    static final String DISTRIBUTION_URL =
            "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.10.3/apache-maven-3.10.3-bin.zip";

    private MavenWrapperNormalizer() { }

    public static void normalize(Path projectRoot) throws IOException {
        if (projectRoot == null) throw new IllegalArgumentException("Project root is required.");

        Path root = projectRoot.toAbsolutePath().normalize();
        Path mavenDirectory = root.resolve(".mvn");
        Path wrapperDirectory = mavenDirectory.resolve("wrapper");
        Path properties = wrapperDirectory.resolve("maven-wrapper.properties");

        if (Files.isSymbolicLink(root)
                || Files.isSymbolicLink(mavenDirectory)
                || Files.isSymbolicLink(wrapperDirectory)
                || Files.isSymbolicLink(properties)) {
            throw new IOException("Maven wrapper paths must not be symbolic links.");
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(mavenDirectory, LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(wrapperDirectory, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(properties, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generated Maven wrapper properties are missing or invalid.");
        }

        String original = Files.readString(properties, StandardCharsets.UTF_8);
        String[] lines = original.split("\\R", -1);
        int distributionUrlLines = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.stripLeading();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;

            int equals = line.indexOf('=');
            int colon = line.indexOf(':');
            int separator = equals < 0 ? colon : colon < 0 ? equals : Math.min(equals, colon);
            if (separator < 0 || !line.substring(0, separator).trim().equals("distributionUrl")) continue;

            lines[i] = "distributionUrl=" + DISTRIBUTION_URL;
            distributionUrlLines++;
        }
        if (distributionUrlLines != 1) {
            throw new IOException("Expected exactly one distributionUrl in generated Maven wrapper properties.");
        }

        String lineEnding = original.contains("\r\n") ? "\r\n" : "\n";
        Files.writeString(properties, String.join(lineEnding, lines), StandardCharsets.UTF_8);
    }
}
