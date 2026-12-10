package io.jinit.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LocalizationTest {
    private static ResourceBundle bundle(Language language) {
        return ResourceBundle.getBundle("io.jinit.i18n.messages", language.locale(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    @Test
    void bothLanguagesContainTheSameKeys() {
        Set<String> pt = bundle(Language.PT).keySet();
        Set<String> en = bundle(Language.EN).keySet();
        assertEquals(pt, en, "PT and EN bundles must contain exactly the same keys");
        for (String key : Messages.requiredKeys()) {
            assertTrue(pt.contains(key), "Missing required key: " + key);
        }
    }

    @Test
    void translatesUserVisibleStrings() {
        assertEquals("Português", new Messages(Language.PT).get("menu.language.pt").substring(3));
        assertEquals("Yes", new Messages(Language.EN).get("menu.yes"));
        assertEquals("Sim", new Messages(Language.PT).get("menu.yes"));
    }

    @Test
    void missingTranslationHasPredictableFallback() {
        Messages english = new Messages(Language.EN);
        assertEquals("[?:does.not.exist]", english.get("does.not.exist"));
        assertTrue(english.get("package.styleWarning", "ao.empresa.lumi").contains("Single-segment"));
    }

    @Test
    void apostrophesDoNotBreakMessageFormatArguments() {
        for (Language language : Language.values()) {
            String message = new Messages(language).get("diag.javaTargetCompatible", "project=25");
            assertTrue(message.contains("project=25"), message);
            assertFalse(message.contains("{0}"), message);
            assertFalse(message.contains("''"), message);
        }
    }

    @Test
    void formatsArgumentsWithoutShowingRawKeys() {
        String message = new Messages(Language.PT).get("config.saved", "pt");
        assertTrue(message.contains("pt"));
        assertFalse(message.contains("{0}"));
        List.of("pt", "en").forEach(code ->
                assertEquals(code, Language.fromCode(" " + code.toUpperCase() + " ").code()));
    }
}
