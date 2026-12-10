package io.jinit.cli;

import io.jinit.domain.ProjectModuleCatalog.Choice;
import io.jinit.i18n.Messages;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Adaptive multi-select checklist. Numbered input works in plain terminals,
 * SSH sessions and CI consoles without requiring a native terminal library.
 */
public final class CheckboxMenu {
    private final Console console;
    private final Messages messages;

    public CheckboxMenu(Console console, Messages messages) {
        this.console = console;
        this.messages = messages;
    }

    public Set<String> select(String title, List<Choice> choices, Set<String> defaults) throws IOException {
        if (choices == null || choices.isEmpty()) return Set.of();
        Set<String> selected = defaults == null ? Set.of() : new LinkedHashSet<>(defaults);
        while (true) {
            console.println("");
            console.println(title);
            int width = terminalWidth();
            int columns = width >= 118 ? 3 : width >= 76 ? 2 : 1;
            int rows = (choices.size() + columns - 1) / columns;
            int[] itemWidths = new int[columns];
            for (int column = 0; column < columns; column++) {
                for (int row = 0; row < rows; row++) {
                    int index = row * columns + column;
                    if (index < choices.size()) {
                        Choice choice = choices.get(index);
                        itemWidths[column] = Math.max(itemWidths[column], 8 + choice.id().length()
                                + messages.get(choice.titleKey()).length());
                    }
                }
            }
            for (int row = 0; row < rows; row++) {
                StringBuilder line = new StringBuilder();
                for (int column = 0; column < columns; column++) {
                    int index = row * columns + column;
                    if (index >= choices.size()) continue;
                    Choice choice = choices.get(index);
                    String mark = selected.contains(choice.id()) ? "x" : " ";
                    String cell = "[" + mark + "] " + (index + 1) + ". " + messages.get(choice.titleKey())
                            + " (" + choice.id() + ")";
                    line.append(cell);
                    if (column < columns - 1) line.append(" ".repeat(Math.max(2, itemWidths[column] - cell.length() + 2)));
                }
                console.println(line.toString());
            }
            for (int i = 0; i < choices.size(); i++) {
                Choice choice = choices.get(i);
                console.println("    " + (i + 1) + ") " + messages.get(choice.descriptionKey()));
            }
            console.print(messages.get("menu.multiselect.hint") + " ");
            String answer = console.readLine();
            if (answer == null || answer.isBlank()) return Set.copyOf(selected);
            if (answer.strip().equalsIgnoreCase("none")) return Set.of();
            try {
                LinkedHashSet<String> next = new LinkedHashSet<>();
                for (String token : answer.split("[,;\\s]+")) {
                    if (token.isBlank()) continue;
                    int number = Integer.parseInt(token);
                    if (number < 1 || number > choices.size()) throw new NumberFormatException();
                    next.add(choices.get(number - 1).id());
                }
                return Set.copyOf(next);
            } catch (NumberFormatException invalid) {
                console.println(messages.get("menu.invalid"));
            }
        }
    }

    private int terminalWidth() {
        String value = System.getenv("COLUMNS");
        if (value != null) {
            try { return Math.max(50, Integer.parseInt(value)); }
            catch (NumberFormatException ignored) { }
        }
        return 100;
    }
}
