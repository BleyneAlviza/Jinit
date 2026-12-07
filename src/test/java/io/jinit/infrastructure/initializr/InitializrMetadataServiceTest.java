package io.jinit.infrastructure.initializr;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class InitializrMetadataServiceTest {

    @Test
    void springBootThreeRejectsJavaEightAndEleven() {
        IOException javaEight = assertThrows(IOException.class,
                () -> InitializrMetadataService.requireCompatible("3.5.0", "8"));
        IOException javaEleven = assertThrows(IOException.class,
                () -> InitializrMetadataService.requireCompatible("3.5.0", "11"));

        assertTrue(javaEight.getMessage().contains("Java 17"));
        assertTrue(javaEleven.getMessage().contains("Java 17"));
    }

    @Test
    void springBootThreeAcceptsJavaSeventeenAndTwentyOne() {
        assertDoesNotThrow(() -> InitializrMetadataService.requireCompatible("3.5.0", "17"));
        assertDoesNotThrow(() -> InitializrMetadataService.requireCompatible("3.5.0", "21"));
    }

    @Test
    void springBootFourRejectsJavaEleven() {
        IOException error = assertThrows(IOException.class,
                () -> InitializrMetadataService.requireCompatible("4.2.0", "11"));

        assertTrue(error.getMessage().contains("Java 17"));
    }

    @Test
    void springBootTwoKeepsJavaEightCompatibility() {
        assertDoesNotThrow(() -> InitializrMetadataService.requireCompatible("2.7.18", "8"));
        assertThrows(IOException.class,
                () -> InitializrMetadataService.requireCompatible("2.7.18", "7"));
    }
}
