package com.etl.assignment.pipeline;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BrandNormalizerTest {

    private BrandNormalizer normalizer;

    @BeforeEach
    void setUp() {
        normalizer = new BrandNormalizer();
    }

    @Test
    void diacriticAndHyphen_groupedTogether() {
        // "Alled Martínez" (space + diacritic) vs "Alled-Martinez" (hyphen, no diacritic)
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "Alled Martínez", 300,
                "Alled-Martinez",  50
        ));
        assertEquals("Alled Martínez", canonical.get("Alled Martínez"));
        assertEquals("Alled Martínez", canonical.get("Alled-Martinez"));
    }

    @Test
    void diacriticOnly_groupedTogether() {
        // "Au Départ" vs "Au Depart" and "Aranáz" vs "Aranaz"
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "Au Départ", 400,
                "Au Depart",  30,
                "Aranáz",    200,
                "Aranaz",     10
        ));
        assertEquals("Au Départ",  canonical.get("Au Départ"));
        assertEquals("Au Départ",  canonical.get("Au Depart"));
        assertEquals("Aranáz", canonical.get("Aranáz"));
        assertEquals("Aranáz", canonical.get("Aranaz"));
    }

    @Test
    void caseVariants_pickHighestFrequency() {
        // Acne Studios (91,303 rows) vs ACNE STUDIOS (3,589 rows)
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "Acne Studios", 91_303,
                "ACNE STUDIOS",  3_589
        ));
        assertEquals("Acne Studios", canonical.get("Acne Studios"));
        assertEquals("Acne Studios", canonical.get("ACNE STUDIOS"));
    }

    @Test
    void threeWayCaseConflict_pickHighestFrequency() {
        // 1017 ALYX 9SM / 1017 Alyx 9Sm / 1017 Alyx 9SM — three casing variants
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "1017 ALYX 9SM", 5_000,
                "1017 Alyx 9Sm",   200,
                "1017 Alyx 9SM",   100
        ));
        assertEquals("1017 ALYX 9SM", canonical.get("1017 ALYX 9SM"));
        assertEquals("1017 ALYX 9SM", canonical.get("1017 Alyx 9Sm"));
        assertEquals("1017 ALYX 9SM", canonical.get("1017 Alyx 9SM"));
    }

    @Test
    void ampersandSpacing_groupedTogether() {
        // Apples & Figs (154 rows) vs Apples&Figs (14 rows)
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "Apples & Figs", 154,
                "Apples&Figs",    14
        ));
        assertEquals("Apples & Figs", canonical.get("Apples & Figs"));
        assertEquals("Apples & Figs", canonical.get("Apples&Figs"));
    }

    @Test
    void plusSpacing_groupedTogether() {
        // Alice + Olivia vs Alice+Olivia
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "Alice + Olivia", 500,
                "Alice+Olivia",    50
        ));
        assertEquals("Alice + Olivia", canonical.get("Alice + Olivia"));
        assertEquals("Alice + Olivia", canonical.get("Alice+Olivia"));
    }

    @Test
    void pipeSpacing_groupedTogether() {
        // "404 NOT FOUND |" (trailing pipe with space) vs "404 NOT FOUND|"
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "404 NOT FOUND |",  50,
                "404 NOT FOUND|",   10
        ));
        assertEquals("404 NOT FOUND |", canonical.get("404 NOT FOUND |"));
        assertEquals("404 NOT FOUND |", canonical.get("404 NOT FOUND|"));
    }

    @Test
    void trailingPipe_groupedWithNoPipe() {
        // "404 NOT FOUND |" (trailing pipe) vs "404 NOT FOUND" (no pipe) — pipe is a data artifact
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "404 NOT FOUND |", 50,
                "404 NOT FOUND",   30
        ));
        assertEquals("404 NOT FOUND |", canonical.get("404 NOT FOUND |"));
        assertEquals("404 NOT FOUND |", canonical.get("404 NOT FOUND"));
    }

    @Test
    void internalSpacing_groupedTogether() {
        // "16Arlington" (no space) vs "16 ARLINGTON" (with space)
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "16Arlington",  800,
                "16 ARLINGTON", 200
        ));
        assertEquals("16Arlington", canonical.get("16Arlington"));
        assertEquals("16Arlington", canonical.get("16 ARLINGTON"));
    }

    @Test
    void apostropheVariants_groupedTogether() {
        // Arc'teryx (curly U+2019, dominant) vs Arc'teryx (straight U+0027)
        String curly    = "Arc’teryx";
        String straight = "Arc'teryx";
        var canonical = normalizer.buildCanonicalMap(Map.of(
                curly,    1_000,
                straight,   500
        ));
        assertEquals(curly, canonical.get(curly));
        assertEquals(curly, canonical.get(straight));
    }

    @Test
    void leadingWhitespace_resolvedToSameCanonical() {
        // ' GENERAL SLEEP' (leading space) groups with 'GENERAL SLEEP'
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "GENERAL SLEEP",  500,
                " GENERAL SLEEP", 100
        ));
        assertEquals("GENERAL SLEEP", normalizer.resolve("GENERAL SLEEP",  canonical));
        assertEquals("GENERAL SLEEP", normalizer.resolve(" GENERAL SLEEP", canonical));
    }

    @Test
    void trailingWhitespace_resolvedToSameCanonical() {
        // 'AKANSHA SETHI ' (trailing space) groups with 'AKANSHA SETHI'
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "AKANSHA SETHI",  300,
                "AKANSHA SETHI ",  50
        ));
        assertEquals("AKANSHA SETHI", normalizer.resolve("AKANSHA SETHI",  canonical));
        assertEquals("AKANSHA SETHI", normalizer.resolve("AKANSHA SETHI ", canonical));
    }

    @Test
    void mojibake_excludedFromCanonicalMap() {
        // '?????????? ?????????? ???? ?????? ??????????????' — all question marks
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "?????????? ?????????? ???? ?????? ??????????????", 100
        ));
        assertTrue(canonical.isEmpty());
    }

    @Test
    void resolve_mojibakeBrand_returnsNull() {
        assertNull(normalizer.resolve("?????", Map.of("Nike", "Nike")));
    }

    @Test
    void hashOnlyBrand_excludedFromCanonicalMap() {
        // "#####" — sequence of # characters is treated as corrupt, not a valid brand
        var canonical = normalizer.buildCanonicalMap(Map.of("#####", 10));
        assertTrue(canonical.isEmpty());
    }

    @Test
    void hashPrefixedBrand_notExcluded() {
        // "#Mumofsix" — real brand with # prefix must not be excluded
        var canonical = normalizer.buildCanonicalMap(Map.of("#Mumofsix", 100));
        assertEquals("#Mumofsix", canonical.get("#Mumofsix"));
    }

    @Test
    void manualOverride_typoMergedIntoCorrectBrand() {
        // "AG Jenas" is a typo for "AG Jeans" — defined in brand-overrides.properties
        var n = new BrandNormalizer(Map.of("AG Jenas", "AG Jeans"));
        var canonical = n.buildCanonicalMap(Map.of(
                "AG Jeans", 5_000,
                "AG Jenas",   100
        ));
        assertEquals("AG Jeans", canonical.get("AG Jeans"));
        assertEquals("AG Jeans", n.resolve("AG Jenas", canonical));
    }

    @Test
    void manualOverride_bothVariantsInData_mergedUnderCorrectBrand() {
        // Both "Anni Lu" and "Anni Lui" appear in the data — override merges them under "Anni Lui"
        var n = new BrandNormalizer(Map.of("Anni Lu", "Anni Lui"));
        var canonical = n.buildCanonicalMap(Map.of(
                "Anni Lui", 400,
                "Anni Lu",  100
        ));
        assertEquals("Anni Lui", canonical.get("Anni Lui"));
        assertEquals("Anni Lui", n.resolve("Anni Lu", canonical));
    }

    @Test
    void manualOverride_truncatedTypo_mergedIntoCorrectBrand() {
        // "Alexander McQueen Eyewea" (truncated) → "Alexander McQueen Eyewear"
        var n = new BrandNormalizer(Map.of("Alexander McQueen Eyewea", "Alexander McQueen Eyewear"));
        var canonical = n.buildCanonicalMap(Map.of(
                "Alexander McQueen Eyewear", 5_000,
                "Alexander McQueen Eyewea",    100
        ));
        assertEquals("Alexander McQueen Eyewear", canonical.get("Alexander McQueen Eyewear"));
        assertEquals("Alexander McQueen Eyewear", n.resolve("Alexander McQueen Eyewea", canonical));
    }

    @Test
    void resolve_nullBrand_returnsNull() {
        assertNull(normalizer.resolve(null, Map.of("Nike", "Nike")));
    }

    @Test
    void distinctBrands_notGrouped() {
        // AMI Paris and AMI Alexandre Mattiussi are different brands — must not be merged
        var canonical = normalizer.buildCanonicalMap(Map.of(
                "AMI Paris",                50_000,
                "AMI Alexandre Mattiussi",  30_000
        ));
        assertEquals("AMI Paris",               canonical.get("AMI Paris"));
        assertEquals("AMI Alexandre Mattiussi", canonical.get("AMI Alexandre Mattiussi"));
        assertEquals(2, Set.copyOf(canonical.values()).size());
    }
}
