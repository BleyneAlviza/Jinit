package io.jinit.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.jinit.i18n.Language;
import io.jinit.i18n.Messages;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class MenuTest {
    private record Harness(Menu menu, ByteArrayOutputStream output) {}

    private Harness harness(String input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Console console = new Console(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
        return new Harness(new Menu(console, new Messages(Language.PT)), output);
    }

    private List<Menu.Option<String>> options() {
        return List.of(new Menu.Option<>(1, "Sim", "Primeira", "yes"), new Menu.Option<>(2, "Não", "Segunda", "no"));
    }

    @Test
    void numericSelection() throws Exception {
        assertEquals("no", harness("2\n").menu().select("Título", options(), 1));
    }

    @Test
    void emptyInputAcceptsDefault() throws Exception {
        assertEquals("yes", harness("\n").menu().select("Título", options(), 1));
    }

    @Test
    void invalidInputShowsChoicesAndReprompts() throws Exception {
        Harness h = harness("9\nabc\n2\n");
        assertEquals("no", h.menu().select("Título", options(), 1));
        String text = h.output().toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("1. Sim — Primeira"));
        assertTrue(text.contains("2. Não — Segunda"));
        assertTrue(text.contains("Introduza um número entre 1 e 2."));
    }

    @Test
    void yesNoMenuUsesDefault() throws Exception {
        assertTrue(harness("\n").menu().yesNo("Pergunta", true));
        assertEquals(false, harness("\n").menu().yesNo("Pergunta", false));
    }
}
