package io.jinit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises the real CLI entry point, including exit codes and pre-network validation. */
class CliContractTest {
    @TempDir Path temp;

    private record Run(int code, String output) {}

    private Run run(String... arguments) throws Exception {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        List<String> command = new ArrayList<>(List.of(
                java.toString(), "-Dfile.encoding=UTF-8", "-Duser.home=" + temp,
                "-cp", System.getProperty("java.class.path"), "io.jinit.JInit", "--lang", "en"));
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command).directory(temp.toFile()).redirectErrorStream(true);
        builder.environment().remove("JINIT_LANG");
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = process.waitFor();
        return new Run(code, output);
    }

    @Test
    void versionAndHelpAreAvailable() throws Exception {
        Run version = run("--version");
        assertEquals(0, version.code(), version.output());
        assertTrue(version.output().contains("jinit " + Brand.VERSION), version.output());

        Run help = run("--help");
        assertEquals(0, help.code(), help.output());
        assertTrue(help.output().contains("jinit"), help.output());
        assertTrue(help.output().contains("doctor"), help.output());

        Run legacyHelp = run("-help");
        assertEquals(0, legacyHelp.code(), legacyHelp.output());
        assertTrue(legacyHelp.output().contains("doctor"), legacyHelp.output());
    }

    @Test
    void unknownCommandsAndOptionsReturnExplicitErrors() throws Exception {
        Run command = run("does-not-exist");
        assertEquals(2, command.code(), command.output());
        assertTrue(command.output().contains("Unknown command"), command.output());

        Run option = run("create", "--non-interactive", "--not-an-option", "x");
        assertEquals(1, option.code(), option.output());
        assertTrue(option.output().contains("Unknown option"), option.output());

        Run duplicate = run("create", "--non-interactive", "--name", "a", "--name", "b");
        assertEquals(1, duplicate.code(), duplicate.output());
        assertTrue(duplicate.output().contains("Duplicate option"), duplicate.output());
    }

    @Test
    void invalidCreateInputsFailBeforeAnyNetworkRequest() throws Exception {
        record Case(String expected, String... arguments) {}
        List<Case> cases = List.of(
                new Case("Invalid name", "--name", "../escape"),
                new Case("--java must be numeric", "--java", "8"),
                new Case("--java must be numeric", "--java", "abc"),
                new Case("Invalid Java package", "--package", "1invalid"),
                new Case("bcrypt", "--bcrypt-strength", "5"),
                new Case("Spring Boot", "--spring-boot", "banana"),
                new Case("true/false", "--docker", "maybe"),
                new Case("authentication", "--authentication", "jwt", "--db", "none")
        );
        for (Case testCase : cases) {
            List<String> args = new ArrayList<>(List.of("create", "--non-interactive"));
            args.addAll(List.of(testCase.arguments()));
            Run result = run(args.toArray(String[]::new));
            assertEquals(1, result.code(), result.output());
            assertTrue(result.output().toLowerCase().contains(testCase.expected().toLowerCase()),
                    testCase.expected() + " not found in: " + result.output());
            assertFalse(result.output().contains("start.spring.io"), result.output());
        }
    }

    @Test
    void startRefusesDirectoriesWithoutAProjectManifest() throws Exception {
        Run result = run("start", "--yes", "--no-docker");
        assertEquals(2, result.code(), result.output());
        assertTrue(result.output().contains("Not a valid JInit project"), result.output());
        assertFalse(Files.exists(temp.resolve(".env")), "start must not create .env outside a project");
    }

    @Test
    void invalidLanguageAndDoctorUsageAreRejected() throws Exception {
        Run language = run("config", "set", "language", "xx");
        assertEquals(1, language.code(), language.output());
        assertTrue(language.output().contains("Invalid language"), language.output());

        Run doctor = run("doctor", "--unknown");
        assertEquals(1, doctor.code(), doctor.output());
        assertTrue(doctor.output().contains("jinit doctor"), doctor.output());
    }

    @Test
    void configLanguageRoundTripIsPersistedUnderTheUserHome() throws Exception {
        Run set = run("config", "set", "language", "pt");
        assertEquals(0, set.code(), set.output());
        Run read = run("config", "language");
        assertEquals(0, read.code(), read.output());
        assertTrue(read.output().contains("pt"), read.output());
    }
}
