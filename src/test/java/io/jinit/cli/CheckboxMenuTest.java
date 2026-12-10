package io.jinit.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.domain.ProjectModuleCatalog.Choice;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CheckboxMenuTest {
    @Test
    void dynamicPackageChoicesDisplayTheirSpringInitializrIds() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Console console = new Console(new ByteArrayInputStream("1\\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        CheckboxMenu menu = new CheckboxMenu(console, new Messages(Language.EN));
        Set<String> chosen = menu.select("Packages", List.of(
                new Choice("mapstruct", "literal:mapstruct", "menu.multiselect.packageDescription")), Set.of());
        assertEquals(Set.of("mapstruct"), chosen);
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("mapstruct"));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Optional dependency"));
    }

    @Test
    void multiSelectAcceptsMultipleChoicesAndDisplaysCheckboxes() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Console console = new Console(new ByteArrayInputStream("1,3\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        CheckboxMenu menu = new CheckboxMenu(console, new Messages(Language.EN));
        Set<String> chosen = menu.select("Select", List.of(
                new Choice("payments", "module.payments.title", "module.payments.desc"),
                new Choice("audit", "module.audit.title", "module.audit.desc"),
                new Choice("webhooks", "module.webhooks.title", "module.webhooks.desc")), Set.of());
        assertEquals(Set.of("payments", "webhooks"), chosen);
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("[ ]"));
    }
}
