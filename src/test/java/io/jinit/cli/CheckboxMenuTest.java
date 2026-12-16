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
        Console console = new Console(new ByteArrayInputStream("1\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        CheckboxMenu menu = new CheckboxMenu(console, new Messages(Language.EN));
        Set<String> chosen = menu.select("Packages", List.of(
                new Choice("mapstruct", "literal:mapstruct", "menu.multiselect.packageDescription")), Set.of());
        assertEquals(Set.of("mapstruct"), chosen);
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("mapstruct"));
    }

    @Test
    void searchFiltersIdsCaseInsensitively() {
        CheckboxMenu menu = new CheckboxMenu(new Console(
                new ByteArrayInputStream(new byte[0]), System.out), new Messages(Language.EN));
        List<Choice> choices = List.of(
                new Choice("mapstruct", "literal:MapStruct", "menu.multiselect.packageDescription"),
                new Choice("lombok", "literal:Lombok", "menu.multiselect.packageDescription"));
        assertEquals(List.of(choices.get(0)), menu.filterChoices(choices, "MAPSTRUCT"));
    }

    @Test
    void numberedMenuKeepsSelectionsAcrossPagesAndSearch() throws Exception {
        List<Choice> choices = java.util.stream.IntStream.rangeClosed(1, 30)
                .mapToObj(index -> new Choice("module-" + index, "literal:Module " + index,
                        "menu.multiselect.packageDescription"))
                .toList();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Console console = new Console(
                new ByteArrayInputStream("1\nn\n13\n/module-25\n1\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        CheckboxMenu menu = new CheckboxMenu(console, new Messages(Language.EN));
        Set<String> selected = menu.select("Modules", choices, Set.of());
        assertEquals(Set.of("module-1", "module-13", "module-25"), selected);
        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("Exibindo 13-24 de 30"), rendered);
        assertTrue(rendered.contains("Pesquisa: module-25"), rendered);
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
    @Test
    void searchWithNoResultsKeepsEarlierSelections() throws Exception {
        List<Choice> choices = List.of(
                new Choice("module-1", "literal:Module 1", "menu.multiselect.packageDescription"),
                new Choice("module-2", "literal:Module 2", "menu.multiselect.packageDescription"),
                new Choice("module-3", "literal:Module 3", "menu.multiselect.packageDescription"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Console console = new Console(new ByteArrayInputStream(
                "2\\n/no-match\\n/\\n\\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        CheckboxMenu menu = new CheckboxMenu(console, new Messages(Language.EN));
        Set<String> selected = menu.select("Modules", choices, Set.of());
        assertEquals(Set.of("module-2"), selected);
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("No results match this search."));
    }
}
