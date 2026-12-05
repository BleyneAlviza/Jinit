package io.jinit.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UserPreferencesTest {
    @TempDir Path home;

    @Test
    void persistsAndReadsLanguagePreference() throws Exception {
        UserPreferences preferences = new UserPreferences(home.resolve("config").resolve("jinit"));
        assertNull(preferences.savedLanguage());
        preferences.saveLanguage(Language.EN);
        assertEquals(Language.EN, new UserPreferences(preferences.file().getParent()).savedLanguage());
        preferences.saveLanguage(Language.PT);
        assertEquals(Language.PT, new UserPreferences(preferences.file().getParent()).savedLanguage());
    }

    @Test
    void preferenceFileContainsNoSecrets() throws Exception {
        UserPreferences preferences = new UserPreferences(home);
        preferences.saveLanguage(Language.PT);
        String content = Files.readString(preferences.file());
        for (String line : content.lines().toList()) {
            assertTrue(line.isBlank() || line.startsWith("#") || line.startsWith("language="),
                    "Apenas a preferência de idioma deve ser guardada: " + line);
        }
    }
}
