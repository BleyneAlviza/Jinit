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
    private static final String WINDOWS_SCRIPT = """
            param([string]$OptionsPath, [string]$ResultPath, [string]$Title, [string]$Hint)
            $ErrorActionPreference = "Stop"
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
            while ($true) {
                Clear-Host
                Write-Host $Title
                $width = [Math]::Max(50, [Console]::WindowWidth)
                $columns = if ($width -ge 118) { 3 } elseif ($width -ge 76) { 2 } else { 1 }
                $rows = [Math]::Ceiling($choices.Count / [double]$columns)
                $cellWidth = [Math]::Max(22, [int][Math]::Floor(($width - 4) / $columns))
                for ($row = 0; $row -lt $rows; $row++) {
                    for ($column = 0; $column -lt $columns; $column++) {
                        $index = $row * $columns + $column
                        if ($index -ge $choices.Count) { continue }
                        $item = $choices[$index]
                        $mark = if ($selected.Contains($item.Id)) { "x" } else { " " }
                        $focus = if ($index -eq $cursor) { ">" } else { " " }
                        $label = "$focus [$mark] $($index + 1). $($item.Title) ($($item.Id))"
                        if ($label.Length -gt $cellWidth) { $label = $label.Substring(0, $cellWidth - 1) + "…" }
                        Write-Host $label.PadRight($cellWidth) -NoNewline
                    }
                    Write-Host ""
                }
                Write-Host ""
                Write-Host $choices[$cursor].Description
                Write-Host ""
                Write-Host $Hint
                $key = [Console]::ReadKey($true)
                switch ($key.Key) {
                    "UpArrow" { if ($cursor -ge $columns) { $cursor -= $columns } }
                    "DownArrow" { if (($cursor + $columns) -lt $choices.Count) { $cursor += $columns } }
                    "LeftArrow" { if ($cursor -gt 0) { $cursor-- } }
                    "RightArrow" { if (($cursor + 1) -lt $choices.Count) { $cursor++ } }
                    "Spacebar" {
                        $id = $choices[$cursor].Id
                        if ($selected.Contains($id)) { [void]$selected.Remove($id) } else { [void]$selected.Add($id) }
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
        if (console.isInteractiveTerminal() && !"true".equalsIgnoreCase(System.getenv("CI"))) {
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
        int cursor = 0;
        try {
            while (true) {
                draw(title, choices, selected, cursor);
                int key = System.in.read();
                if (key < 0) return Set.copyOf(selected);
                if (key == 27) {
                    int next = readAvailableByte();
                    if (next == '[') {
                        int direction = readAvailableByte();
                        int columns = columns(terminalWidth());
                        cursor = switch (direction) {
                            case 'A' -> Math.max(0, cursor - columns);
                            case 'B' -> Math.min(choices.size() - 1, cursor + columns);
                            case 'C' -> Math.min(choices.size() - 1, cursor + 1);
                            case 'D' -> Math.max(0, cursor - 1);
                            default -> cursor;
                        };
                    }
                } else if (key == ' ') {
                    toggle(selected, choices.get(cursor).id());
                } else if (key == 'c' || key == 'C') {
                    selected.clear();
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
                    messages.get("menu.multiselect.hint")).inheritIO().start();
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
        while (true) {
            console.println("");
            console.println(title);
            int width = terminalWidth();
            int columns = columns(width);
            int rows = (choices.size() + columns - 1) / columns;
            int cellWidth = Math.max(22, (width - 4) / columns);
            for (int row = 0; row < rows; row++) {
                StringBuilder line = new StringBuilder();
                for (int column = 0; column < columns; column++) {
                    int index = row * columns + column;
                    if (index >= choices.size()) continue;
                    Choice choice = choices.get(index);
                    String mark = selected.contains(choice.id()) ? "x" : " ";
                    String cell = "[" + mark + "] " + (index + 1) + ". " + title(choice)
                            + " (" + choice.id() + ")";
                    if (cell.length() > cellWidth) cell = cell.substring(0, cellWidth - 1) + "…";
                    line.append(String.format("%-" + cellWidth + "s", cell));
                }
                console.println(line.toString());
            }
            console.print(messages.get("menu.multiselect.legacy") + " ");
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

    private void draw(String title, List<Choice> choices, Set<String> selected, int cursor) {
        int width = terminalWidth();
        int columns = columns(width);
        int rows = (choices.size() + columns - 1) / columns;
        int cellWidth = Math.max(22, (width - 4) / columns);
        StringBuilder screen = new StringBuilder("\u001b[H\u001b[2J");
        screen.append(title).append('\n');
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                int index = row * columns + column;
                if (index >= choices.size()) continue;
                Choice choice = choices.get(index);
                String mark = selected.contains(choice.id()) ? "x" : " ";
                String focus = index == cursor ? ">" : " ";
                String cell = focus + " [" + mark + "] " + (index + 1) + ". "
                        + title(choice) + " (" + choice.id() + ")";
                if (cell.length() > cellWidth) cell = cell.substring(0, cellWidth - 1) + "…";
                screen.append(String.format("%-" + cellWidth + "s", cell));
            }
            screen.append('\n');
        }
        screen.append('\n').append(description(choices.get(cursor))).append('\n');
        screen.append(messages.get("menu.multiselect.hint")).append('\n');
        System.out.print(screen);
        System.out.flush();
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
