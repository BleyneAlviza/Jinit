package io.jinit.toolchain;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads current Java LTS releases from the official Adoptium API. */
public final class JavaReleaseCatalog {
    private static final URI ENDPOINT = URI.create("https://api.adoptium.net/v3/info/available_releases");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private JavaReleaseCatalog() {}

    public static Set<String> fetchLtsVersions() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json").header("User-Agent", "jinit-toolchain/" + io.jinit.Brand.VERSION).GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
        if (response.statusCode() / 100 != 2) throw new IOException("Adoptium API respondeu HTTP " + response.statusCode());
        Matcher section = Pattern.compile("\\\"available_lts_releases\\\"\\s*:\\s*\\[([^]]*)\\]").matcher(response.body());
        if (!section.find()) throw new IOException("Resposta Adoptium sem available_lts_releases.");
        Matcher numbers = Pattern.compile("\\d+").matcher(section.group(1));
        Set<String> versions = new LinkedHashSet<>();
        while (numbers.find()) versions.add(numbers.group());
        if (versions.isEmpty()) throw new IOException("A API Adoptium não devolveu versões LTS.");
        return Set.copyOf(versions);
    }

    public static String recommend(Set<String> supportedJavaVersions, String initializrDefault, Set<String> ltsVersions) {
        return supportedJavaVersions.stream().filter(ltsVersions::contains)
                .max((left, right) -> Integer.compare(Integer.parseInt(left), Integer.parseInt(right)))
                .orElse(initializrDefault);
    }
}
