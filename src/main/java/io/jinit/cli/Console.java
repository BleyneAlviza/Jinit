package io.jinit.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Pequena abstracção de terminal que permite testar a interface sem System.in. */
public final class Console {
    private final BufferedReader input;
    private final PrintStream output;
    private final boolean systemStreams;

    public Console(InputStream input, PrintStream output) {
        this.input = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        this.output = output;
        this.systemStreams = input == System.in && output == System.out;
    }

    public static Console system() { return new Console(System.in, System.out); }

    public boolean isInteractiveTerminal() { return systemStreams && System.console() != null; }

    public void print(String text) { output.print(text); }

    public void println(String text) { output.println(text); }

    public String readLine() throws IOException {
        String line = input.readLine();
        return line == null ? "" : line;
    }
}
