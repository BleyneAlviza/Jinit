package io.jinit.cli;

import io.jinit.domain.ProjectModuleCatalog.Choice;
import io.jinit.i18n.Messages;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Adaptive multi-select checklist.
 * Real terminals support arrow navigation, Space to toggle and Enter to confirm.
 * Non-TTY/CI sessions retain a numbered-input fallback for reliable automation.
 */
public final class CheckboxMenu {
    private static final int PAGE_SIZE = 12;
    private static final String WINDOWS_SCRIPT = """
            param([string]$OptionsPath, [string]$ResultPath, [string]$Title, [string]$Hint, [string]$NoResults, [string]$SearchPrompt)
            $ErrorActionPreference = "Stop"
            function Fit-Line([string]$Text, [int]$MaxWidth) {
                if ($null -eq $Text) { return "" }
                if ($Text.Length -le $MaxWidth) { return $Text }
                if ($MaxWidth -lt 2) { return $Text.Substring(0, [Math]::Max(0, $MaxWidth)) }
                return $Text.Substring(0, $MaxWidth - 1) + "…"
            }
            $lineWidth = [Math]::Max(32, [Console]::WindowWidth - 2)
            $choices = @(
                Get-Content -LiteralPath $OptionsPath | ForEach-Object {
                    $parts = $_ -split "\\|"
                    [pscustomobject]@{
                        Id = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($parts[0]))
                        Title = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($parts[1]))
                        Description = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($parts[2]))
                        Selected = ($parts[3] -eq "1")
                    }
                }
            )
            $selected = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
            foreach ($item in $choices) { if ($item.Selected) { [void]$selected.Add($item.Id) } }
            $cursor = 0
            $query = ""
            $pageSize = [Math]::Max(4, [Math]::Min(12, [Console]::WindowHeight - 8))
            while ($true) {
                $visible = @($choices | Where-Object {
                    [string]::IsNullOrWhiteSpace($query) -or $_.Id -like "*$query*" -or
                    $_.Title -like "*$query*" -or $_.Description -like "*$query*"
                })
                if ($visible.Count -eq 0) { $cursor = 0 }
                elseif ($cursor -ge $visible.Count) { $cursor = $visible.Count - 1 }
                $start = [int]([Math]::Floor($cursor / [double]$pageSize) * $pageSize)
                $end = [Math]::Min($start + $pageSize, $visible.Count)
                Clear-Host
                Write-Host (Fit-Line $Title $lineWidth)
                Write-Host (Fit-Line ("Showing {0}-{1} of {2} | Selected: {3} | Search: {4}" -f $(if ($visible.Count -eq 0) { 0 } else { $start + 1 }), $end, $visible.Count, $selected.Count, $query) $lineWidth)
                for ($index = $start; $index -lt $end; $index++) {
                    $item = $visible[$index]
                    $mark = if ($selected.Contains($item.Id)) { "x" } else { " " }
                    $focus = if ($index -eq $cursor) { ">" } else { " " }
                    Write-Host (Fit-Line ("{0} [{1}] {2}. {3} ({4})" -f $focus, $mark, ($index + 1), $item.Title, $item.Id) $lineWidth)
                }
                for ($line = $end; $line -lt ($start + $pageSize); $line++) { Write-Host "" }
                if ($visible.Count -gt 0) { Write-Host ""; Write-Host (Fit-Line $visible[$cursor].Description $lineWidth) }
                else { Write-Host (Fit-Line $NoResults $lineWidth) }
                Write-Host ""
                Write-Host (Fit-Line $Hint $lineWidth)
                $key = [Console]::ReadKey($true)
                if ($key.Character -eq '/') { $query = Read-Host $SearchPrompt; $cursor = 0; continue }
                switch ($key.Key) {
                    "UpArrow" { if ($cursor -gt 0) { $cursor-- } }
                    "DownArrow" { if ($cursor -lt ($visible.Count - 1)) { $cursor++ } }
                    "PageUp" { $cursor = [Math]::Max(0, $cursor - $pageSize) }
                    "PageDown" { $cursor = [Math]::Min([Math]::Max(0, $visible.Count - 1), $cursor + $pageSize) }
                    "Home" { $cursor = 0 }
                    "End" { $cursor = [Math]::Max(0, $visible.Count - 1) }
                    "Spacebar" {
                        if ($visible.Count -gt 0) {
                            $id = $visible[$cursor].Id
                            if ($selected.Contains($id)) { [void]$selected.Remove($id) } else { [void]$selected.Add($id) }
                        }
                    }
                    "C" { $selected.Clear() }
                    "Enter" {
                        [IO.File]::WriteAllText($ResultPath, (($selected | Sort-Object) -join ","))
                        exit 0
                    }
                }
            }
            """;

    private final Console console;
    private final Messages messages;

    public CheckboxMenu(Console console, Messages messages) {
        this.console = console;
        this.messages = messages;
    }

    public Set<String> select(String title, List<Choice> choices, Set<String> defaults) throws IOException {
        if (choices == null || choices.isEmpty()) return Set.of();
        Set<String> selected = defaults == null ? Set.of() : new LinkedHashSet<>(defaults);
        if (console.isInteractiveTerminal() && supportsAnsiTerminal() && !"true".equalsIgnoreCase(System.getenv("CI"))) {
            try {
                if (isWindows()) return selectWithWindowsKeys(title, choices, selected);
                return selectWithPosixKeys(title, choices, selected);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interactive terminal selection interrupted", interrupted);
            } catch (IOException | UnsupportedOperationException unavailable) {
                console.println(messages.get("menu.multiselect.fallback"));
            }
        }
        return selectWithNumberedInput(title, choices, selected);
    }

    private Set<String> selectWithPosixKeys(String title, List<Choice> choices, Set<String> defaults)
            throws IOException, InterruptedException {
        String state = runCommand("stty -g < /dev/tty");
        if (state == null || state.isBlank()) throw new UnsupportedOperationException("No TTY");
        runTerminalCommand("stty -icanon -echo min 1 time 0 < /dev/tty");
        Set<String> selected = new LinkedHashSet<>(defaults);
        String query = "";
        int cursor = 0;
        try {
            while (true) {
                List<Choice> visible = filterChoices(choices, query);
                cursor = visible.isEmpty() ? 0 : Math.min(cursor, visible.size() - 1);
                draw(title, visible, selected, cursor, query, choices.size());
                int key = System.in.read();
                if (key < 0) return Set.copyOf(selected);
                if (key == 27) {
                    int next = readAvailableByte();
                    if (next == '[') {
                        int direction = readAvailableByte();
                        if (direction == '5' || direction == '6') {
                            readAvailableByte();
                            int step = direction == '5' ? -PAGE_SIZE : PAGE_SIZE;
                            cursor = visible.isEmpty() ? 0 : Math.max(0, Math.min(visible.size() - 1, cursor + step));
                        } else {
                            cursor = switch (direction) {
                                case 'A' -> Math.max(0, cursor - 1);
                                case 'B' -> Math.min(Math.max(0, visible.size() - 1), cursor + 1);
                                case 'H' -> 0;
                                case 'F' -> Math.max(0, visible.size() - 1);
                                default -> cursor;
                            };
                        }
                    }
                } else if (key == ' ') {
                    if (!visible.isEmpty()) toggle(selected, visible.get(cursor).id());
                } else if (key == 'c' || key == 'C') {
                    selected.clear();
                } else if (key == '/') {
                    query = promptSearch(query);
                    cursor = 0;
                } else if (key == 'n' || key == 'N') {
                    cursor = visible.isEmpty() ? 0 : Math.min(visible.size() - 1,
                            ((cursor / PAGE_SIZE) + 1) * PAGE_SIZE);
                } else if (key == 'p' || key == 'P') {
                    cursor = Math.max(0, ((cursor / PAGE_SIZE) - 1) * PAGE_SIZE);
                } else if (key == 10 || key == 13) {
                    System.out.print("\n");
                    return Set.copyOf(selected);
                }
            }
        } finally {
            runTerminalCommand("stty " + state + " < /dev/tty");
            System.out.print("\u001b[?25h\n");
            System.out.flush();
        }
    }

    private Set<String> selectWithWindowsKeys(String title, List<Choice> choices, Set<String> defaults)
            throws IOException, InterruptedException {
        Path temp = Files.createTempDirectory("jinit-checkbox-");
        Path options = temp.resolve("choices.txt");
        Path result = temp.resolve("selection.txt");
        try {
            StringBuilder data = new StringBuilder();
            for (Choice choice : choices) {
                data.append(encode(choice.id())).append('|')
                        .append(encode(title(choice))).append('|')
                        .append(encode(description(choice))).append('|')
                        .append(defaults.contains(choice.id()) ? "1" : "0").append('\n');
            }
            Files.writeString(options, data, StandardCharsets.UTF_8);
            Path script = temp.resolve("menu.ps1");
            Files.writeString(script, WINDOWS_SCRIPT, StandardCharsets.UTF_8);
            Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-File", script.toString(), options.toString(), result.toString(), title,
                    messages.get("menu.multiselect.hint"), messages.get("menu.multiselect.noResults"),
                    messages.get("menu.multiselect.search")).inheritIO().start();
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IOException("Interactive selection timed out");
            }
            if (process.exitValue() != 0 || !Files.exists(result)) throw new IOException("PowerShell menu failed");
            String value = Files.readString(result, StandardCharsets.UTF_8).trim();
            if (value.isEmpty()) return Set.of();
            return Set.copyOf(List.of(value.split(",")));
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    private Set<String> selectWithNumberedInput(String title, List<Choice> choices, Set<String> defaults)
            throws IOException {
        Set<String> selected = new LinkedHashSet<>(defaults);
        String query = "";
        int page = 0;
        while (true) {
            List<Choice> visible = filterChoices(choices, query);
            int pages = Math.max(1, (visible.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            page = Math.max(0, Math.min(page, pages - 1));
            int start = page * PAGE_SIZE;
            int end = Math.min(visible.size(), start + PAGE_SIZE);
            int width = Math.max(32, terminalWidth() - 2);
            console.println("");
            console.println(fitLine(title, width));
            String status = "Exibindo " + (visible.isEmpty() ? 0 : start + 1) + "-" + end
                    + " de " + visible.size() + " | Seleccionados: " + selected.size()
                    + (query.isBlank() ? "" : " | Pesquisa: " + query);
            console.println(fitLine(status, width));
            if (visible.isEmpty()) console.println(fitLine(messages.get("menu.multiselect.noResults"), width));
            for (int index = start; index < end; index++) {
                Choice choice = visible.get(index);
                String mark = selected.contains(choice.id()) ? "x" : " ";
                String row = "[" + mark + "] " + (index + 1) + ". " + title(choice) + " (" + choice.id() + ")";
                console.println(fitLine(row, width));
            }
            console.print(fitLine(messages.get("menu.multiselect.legacy"), width) + " ");
            String answer = console.readLine();
            if (answer == null || answer.isBlank()) return Set.copyOf(selected);
            if (answer.strip().equalsIgnoreCase("none")) return Set.of();
            if (answer.strip().equalsIgnoreCase("n") || answer.strip().equalsIgnoreCase("next")) {
                page = Math.min(pages - 1, page + 1);
                continue;
            }
            if (answer.strip().equalsIgnoreCase("p") || answer.strip().equalsIgnoreCase("previous")) {
                page = Math.max(0, page - 1);
                continue;
            }
            if (answer.startsWith("/")) {
                query = answer.substring(1).strip();
                page = 0;
                continue;
            }
            try {
                for (String token : answer.split("[,;\\s]+")) {
                    if (token.isBlank()) continue;
                    int number = Integer.parseInt(token);
                    if (number < 1 || number > visible.size()) throw new NumberFormatException();
                    toggle(selected, visible.get(number - 1).id());
                }
            } catch (NumberFormatException invalid) {
                console.println(messages.get("menu.invalid"));
            }
        }
    }

    List<Choice> filterChoices(List<Choice> choices, String query) {
        if (query == null || query.isBlank()) return List.copyOf(choices);
        String term = query.strip().toLowerCase(java.util.Locale.ROOT);
        return choices.stream().filter(choice -> title(choice).toLowerCase(java.util.Locale.ROOT).contains(term)
                || description(choice).toLowerCase(java.util.Locale.ROOT).contains(term)
                || choice.id().toLowerCase(java.util.Locale.ROOT).contains(term)).toList();
    }

    private void draw(String title, List<Choice> choices, Set<String> selected, int cursor,
                      String query, int totalChoices) {
        int start = (cursor / PAGE_SIZE) * PAGE_SIZE;
        int end = Math.min(choices.size(), start + PAGE_SIZE);
        int width = Math.max(32, terminalWidth() - 2);
        StringBuilder screen = new StringBuilder("\u001b[H\u001b[2J");
        screen.append(fitLine(title, width)).append('\n');
        String status = "Exibindo " + (choices.isEmpty() ? 0 : start + 1) + "-" + end
                + " de " + choices.size() + " | Seleccionados: " + selected.size()
                + " | Total: " + totalChoices + (query.isBlank() ? "" : " | Pesquisa: " + query);
        screen.append(fitLine(status, width)).append('\n');
        for (int index = start; index < end; index++) {
            Choice choice = choices.get(index);
            String mark = selected.contains(choice.id()) ? "x" : " ";
            String focus = index == cursor ? ">" : " ";
            String row = focus + " [" + mark + "] " + (index + 1) + ". " + title(choice)
                    + " (" + choice.id() + ")";
            screen.append(fitLine(row, width)).append('\n');
        }
        if (choices.isEmpty()) screen.append(fitLine(messages.get("menu.multiselect.noResults"), width)).append('\n');
        for (int line = end - start; line < PAGE_SIZE; line++) screen.append('\n');
        if (!choices.isEmpty()) screen.append(fitLine(description(choices.get(cursor)), width)).append('\n');
        screen.append(fitLine(messages.get("menu.multiselect.hint"), width)).append('\n');
        System.out.print(screen);
        System.out.flush();
    }

    private static String fitLine(String value, int width) {
        if (value == null || width <= 0) return "";
        if (value.codePointCount(0, value.length()) <= width) return value;
        int end = value.offsetByCodePoints(0, Math.max(0, width - 1));
        return value.substring(0, end) + "…";
    }

    private String promptSearch(String current) throws IOException, InterruptedException {
        runTerminalCommand("stty icanon echo < /dev/tty");
        try {
            System.out.print("\n" + messages.get("menu.multiselect.search") + " [" + current + "]: ");
            System.out.flush();
            java.io.ByteArrayOutputStream input = new java.io.ByteArrayOutputStream();
            int value;
            while ((value = System.in.read()) >= 0 && value != 10 && value != 13) input.write(value);
            return input.toString(StandardCharsets.UTF_8).strip();
        } finally {
            runTerminalCommand("stty -icanon -echo min 1 time 0 < /dev/tty");
        }
    }

    private int readAvailableByte() throws IOException {
        for (int attempt = 0; attempt < 20 && System.in.available() == 0; attempt++) {
            try { Thread.sleep(5); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Terminal input interrupted", interrupted);
            }
        }
        return System.in.available() > 0 ? System.in.read() : -1;
    }

    private static void toggle(Set<String> selected, String id) {
        if (!selected.remove(id)) selected.add(id);
    }

    private static boolean supportsAnsiTerminal() {
        if (isWindows()) return true;
        String term = System.getenv("TERM");
        return term != null && !term.isBlank() && !"dumb".equalsIgnoreCase(term);
    }

    private int terminalWidth() {
        if (!isWindows()) {
            try {
                String size = runCommand("stty size < /dev/tty");
                if (size != null) {
                    String[] dimensions = size.trim().split("\\s+");
                    if (dimensions.length == 2) return Math.max(50, Integer.parseInt(dimensions[1]));
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // Fall back to COLUMNS or the conservative default outside a working TTY.
            }
        }
        String value = System.getenv("COLUMNS");
        if (value != null) {
            try { return Math.max(50, Integer.parseInt(value)); }
            catch (NumberFormatException ignored) { }
        }
        return 100;
    }

    private static int columns(int width) { return width >= 118 ? 3 : width >= 76 ? 2 : 1; }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    private String title(Choice choice) {
        return choice.titleKey().startsWith("literal:")
                ? choice.titleKey().substring("literal:".length())
                : messages.get(choice.titleKey());
    }

    private String description(Choice choice) {
        return choice.descriptionKey().startsWith("literal:")
                ? choice.descriptionKey().substring("literal:".length())
                : messages.get(choice.descriptionKey());
    }

    private static String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String runCommand(String command) throws IOException, InterruptedException {
        io.jinit.toolchain.ProcessRunner.Result result = io.jinit.toolchain.ProcessRunner.run(
                List.of("sh", "-c", command), java.time.Duration.ofSeconds(2), 64 * 1024);
        if (result.status() == io.jinit.toolchain.ProcessRunner.Status.INTERRUPTED) {
            throw new InterruptedException("Interrupted while running terminal sizing command");
        }
        if (result.status() != io.jinit.toolchain.ProcessRunner.Status.SUCCESS) return null;
        return result.stdout().strip();
    }

    private static void runTerminalCommand(String command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("sh", "-c", command).inheritIO().start();
        boolean finished;
        try {
            finished = process.waitFor(2, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            throw ex;
        }
        if (!finished) {
            process.destroy();
            try {
                if (!process.waitFor(1, TimeUnit.SECONDS)) process.destroyForcibly();
            } catch (InterruptedException ex) {
                process.destroyForcibly();
                throw ex;
            }
            throw new UnsupportedOperationException("Unable to change terminal mode");
        }
        if (process.exitValue() != 0) {
            throw new UnsupportedOperationException("Unable to change terminal mode");
        }
    }
}
