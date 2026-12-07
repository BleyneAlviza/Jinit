package io.jinit.infrastructure.initializr;

import io.jinit.toolchain.JavaReleaseCatalog;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One place for metadata, cache state, stable-channel policy and version recommendations. */
public final class InitializrMetadataService {
    public record Catalog(InitializrClient.Metadata metadata, Set<String> ltsVersions,
                          boolean ltsFromNetwork, String recommendedJava, String recommendedBoot) {}

    private final InitializrClient client;

    public InitializrMetadataService() {
        this(new InitializrClient());
    }

    public InitializrMetadataService(InitializrClient client) {
        this.client = client;
    }

    public Catalog load() throws IOException, InterruptedException {
        InitializrClient.Metadata metadata = client.fetch();
        Set<String> lts;
        boolean live = true;
        try {
            lts = JavaReleaseCatalog.fetchLtsVersions();
        } catch (IOException | InterruptedException unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            lts = Set.of("17", "21", "25");
            live = false;
        }
        String recommendedJava = JavaReleaseCatalog.recommend(metadata.javaVersions(), metadata.defaultJavaVersion(), lts);
        String recommendedBoot = recommendedBoot(metadata.bootVersions(), metadata.defaultBootVersion());
        return new Catalog(metadata, lts, live, recommendedJava, recommendedBoot);
    }

    /** Stable releases are used for the default; snapshots remain selectable but are never recommended. */
    public static String recommendedBoot(Set<String> versions, String initializrDefault) {
        if (isStable(initializrDefault)) return initializrDefault;
        return versions.stream().filter(InitializrMetadataService::isStable)
                .max(InitializrMetadataService::compareVersions)
                .orElse(initializrDefault);
    }

    public static List<String> sortedBootVersions(Set<String> versions) {
        return versions.stream().sorted((a, b) -> compareVersions(b, a)).toList();
    }

    public static boolean isStable(String version) {
        return version != null && version.matches("\\d+\\.\\d+\\.\\d+");
    }

    public static boolean isSnapshot(String version) {
        return version != null && version.toUpperCase(java.util.Locale.ROOT).contains("SNAPSHOT");
    }

    public static List<String> stableBootVersions(Set<String> versions) {
        return versions.stream().filter(InitializrMetadataService::isStable)
                .sorted((a, b) -> compareVersions(b, a)).toList();
    }

    public static void requireCompatible(String bootVersion, String javaVersion) throws IOException {
        int bootMajor = major(bootVersion);
        int javaMajor = major(javaVersion);
        // Spring Boot 3.x and 4.x require Java 17 or newer.
        // Keep this policy explicit and covered by tests instead of accepting Java 8 for Boot 3.
        if (bootMajor >= 3 && javaMajor < 17) {
            throw new IOException("Spring Boot " + bootVersion + " exige Java 17 ou superior; seleccionaste Java " + javaVersion + ".");
        }
        if (bootMajor == 2 && javaMajor < 8) {
            throw new IOException("Spring Boot " + bootVersion + " exige Java 8 ou superior.");
        }
    }

    private static int compareVersions(String left, String right) {
        String[] a = left.split("[.-]");
        String[] b = right.split("[.-]");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            String av = i < a.length ? a[i] : "0";
            String bv = i < b.length ? b[i] : "0";
            int comparison;
            try { comparison = Integer.compare(Integer.parseInt(av), Integer.parseInt(bv)); }
            catch (NumberFormatException ex) { comparison = av.compareToIgnoreCase(bv); }
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    private static int major(String version) {
        try { return Integer.parseInt(version.split("\\.")[0]); }
        catch (RuntimeException ex) { return 0; }
    }
}
