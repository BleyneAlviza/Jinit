package io.jinit.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class InputNormalizerTest {
    @Test
    void stripLeadingAndTrailingWhitespace() {
        assertEquals("lumi", InputNormalizer.normalize("  lumi  "));
        assertEquals("lumi", InputNormalizer.normalize("\tlumi\n"));
    }

    @Test
    void nullAndBlankBecomeEmpty() {
        assertEquals("", InputNormalizer.normalize(null));
        assertEquals("", InputNormalizer.normalize("   "));
    }

    @Test
    void blankInputUsesDefault() {
        assertEquals("ao.tech360.lumi", InputNormalizer.orDefault("   ", " ao.tech360.lumi "));
        assertEquals("lumi", InputNormalizer.orDefault(" lumi ", "other"));
    }

    @Test
    void optionComparisonIsLocaleIndependent() {
        assertEquals("standard", InputNormalizer.normalizeOption(" STANDARD "));
    }
}
