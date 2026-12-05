package io.jinit.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JavaPackageValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"lumi", "lumi.api", "ao.tech360.lumi", "ao.tech360.lumi.api", "a", "ao.lumi_2"})
    void acceptsValidPackages(String value) {
        assertTrue(JavaPackageValidator.validate(value).valid(), value);
    }

    @Test
    void trailingSpacesAreNormalizedBeforeValidation() {
        JavaPackageValidator.Result result = JavaPackageValidator.validate(" lumi   ");
        assertTrue(result.valid());
        assertTrue(result.styleWarning());
    }

    @Test
    void singleSegmentIsValidButProducesStyleWarning() {
        JavaPackageValidator.Result result = JavaPackageValidator.validate("lumi");
        assertTrue(result.valid());
        assertTrue(result.styleWarning());
        assertTrue(JavaPackageValidator.describe(result).contains("ao.empresa.lumi"));
    }

    @ParameterizedTest
    @ValueSource(strings = {".lumi", "ao..lumi", "ao.lumi.", "ao.lumi.api."})
    void rejectsEmptySegments(String value) {
        JavaPackageValidator.Result result = JavaPackageValidator.validate(value);
        assertFalse(result.valid(), value);
        assertEquals(JavaPackageValidator.Issue.EMPTY_SEGMENT, result.issue(), value);
    }

    @Test
    void rejectsBlankInput() {
        assertEquals(JavaPackageValidator.Issue.EMPTY, JavaPackageValidator.validate("   ").issue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ao.class", "ao.true", "ao.int", "class"})
    void rejectsReservedKeywords(String value) {
        JavaPackageValidator.Result result = JavaPackageValidator.validate(value);
        assertFalse(result.valid(), value);
        assertEquals(JavaPackageValidator.Issue.RESERVED_KEYWORD, result.issue(), value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ao.123lumi", "ao.lumi-api", "ao.lumi api", "ao.lumi/evil"})
    void rejectsInvalidIdentifiers(String value) {
        JavaPackageValidator.Result result = JavaPackageValidator.validate(value);
        assertFalse(result.valid(), value);
        assertEquals(JavaPackageValidator.Issue.INVALID_IDENTIFIER, result.issue(), value);
    }

    @Test
    void acceptsUnicodeIdentifiersAndRejectsInvalidUnicode() {
        assertTrue(JavaPackageValidator.validate("ao.empresa.café").valid());
        assertFalse(JavaPackageValidator.validate("ao.empresa.42café").valid());
    }
}
