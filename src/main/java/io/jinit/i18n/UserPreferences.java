package io.jinit.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Preferências do utilizador guardadas por utilizador, sem credenciais nem segredos. */
public final class UserPreferences {
    private final Path directory;

    public UserPreferences() { this(defaultDirectory()); }

    public UserPreferences(Path directory) { this.directory = directory; }

    public Path file() { return directory.resolve("preferences.properties"); }

    public Language savedLanguage() {
        Path file = file();
        if (!Files.isRegularFile(file)) return null;
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException ignored) {
            return null;
        }
        return Language.fromCode(properties.getProperty("language"));
    }

    public void saveLanguage(Language language) throws IOException {
        if (language == null) throw new IllegalArgumentException("Idioma inválido.");
        Files.createDirectories(directory);
        Properties properties = new Properties();
        properties.setProperty("language", language.code());
        try (var output = Files.newOutputStream(file())) {
            properties.store(output, "jinit user preferences - no secrets");
        }
    }

    private static Path defaultDirectory() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        String home = System.getProperty("user.home", ".");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return Path.of(appData == null || appData.isBlank() ? home : appData, "jinit");
        }
        if (os.contains("mac")) return Path.of(home, "Library", "Application Support", "jinit");
        String xdg = System.getenv("XDG_CONFIG_HOME");
        return Path.of(xdg == null || xdg.isBlank() ? Path.of(home, ".config").toString() : xdg, "jinit");
    }
}
