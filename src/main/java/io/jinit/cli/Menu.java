package io.jinit.cli;

import io.jinit.i18n.Messages;
import io.jinit.validation.InputNormalizer;
import java.io.IOException;
import java.util.List;

/** Menu numerado com descrições, escolha por omissão e validação iterativa (sem recursão). */
public final class Menu {
    public record Option<T>(int number, String title, String description, T value) {}

    private final Console console;
    private final Messages messages;

    public Menu(Console console, Messages messages) {
        this.console = console;
        this.messages = messages;
    }

    public <T> T select(String title, List<Option<T>> options, int defaultNumber) throws IOException {
        if (options == null || options.isEmpty()) throw new IllegalArgumentException("Um menu precisa de pelo menos uma opção.");
        Option<T> fallback = options.stream().filter(option -> option.number() == defaultNumber).findFirst()
                .orElse(options.get(0));
        while (true) {
            console.println("");
            console.println(title);
            for (Option<T> option : options) {
                String line = option.number() + ". " + option.title();
                if (option.description() != null && !option.description().isBlank()) line += " — " + option.description();
                console.println(line);
            }
            console.print(messages.get("menu.choose") + " [" + fallback.number() + "]: ");
            String answer = InputNormalizer.normalize(console.readLine());
            if (answer.isEmpty()) return fallback.value();
            try {
                int selected = Integer.parseInt(answer);
                Option<T> match = options.stream().filter(option -> option.number() == selected).findFirst().orElse(null);
                if (match != null) return match.value();
            } catch (NumberFormatException ignored) {
                // mensagem abaixo
            }
            console.println(messages.get("menu.invalidNumber", options.get(0).number(), options.get(options.size() - 1).number()));
        }
    }

    public boolean yesNo(String title, boolean defaultYes) throws IOException {
        List<Option<Boolean>> options = List.of(
                new Option<>(1, messages.get("menu.yes"), "", true),
                new Option<>(2, messages.get("menu.no"), "", false));
        return select(title, options, defaultYes ? 1 : 2);
    }
}
