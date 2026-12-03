package com.jerry.code2apifox.settings;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * The URL prefix box carries two kinds of entry in one field: a plain BasePath for
 * every endpoint and optional {@code ClassName=/prefix} fallbacks. Both are read
 * back out of what the user typed, so the split has to be exact — a wrong read
 * silently prefixes every uploaded URL.
 */
class PrefixSpecTest {

    @Test
    void plainEntryBecomesBasePath() {
        Assertions.assertEquals("/de2api", PrefixSpec.basePath(List.of("/de2api")));
        Assertions.assertEquals(List.of(), PrefixSpec.overrides(List.of("/de2api")));
    }

    @Test
    void basePathIsNormalised() {
        Assertions.assertEquals("/de2api/v1", PrefixSpec.basePath(List.of("de2api/v1/")));
        Assertions.assertEquals("/de2api", PrefixSpec.basePath(List.of("//de2api//")));
        Assertions.assertEquals("", PrefixSpec.basePath(List.of("/")));
    }

    @Test
    void emptyInputMeansNoBasePath() {
        Assertions.assertEquals("", PrefixSpec.basePath(List.of()));
        Assertions.assertEquals("", PrefixSpec.basePath(null));
        Assertions.assertEquals(List.of(), PrefixSpec.overrides(null));
    }

    @Test
    void overridesKeepOnlyEntriesWithEquals() {
        List<String> entries = List.of("/de2api", "FooApi=/foo", "com.acme.FooApi=/v1/foo");
        Assertions.assertEquals("/de2api", PrefixSpec.basePath(entries));
        Assertions.assertEquals(List.of("FooApi=/foo", "com.acme.FooApi=/v1/foo"),
                PrefixSpec.overrides(entries));
    }

    @Test
    void emptyPrefixOverrideIsMeaningful() {
        // "FooApi=" states that this class really has no prefix; dropping it would
        // hand the class back to prefix discovery, which is what the user just
        // overruled.
        Assertions.assertEquals(List.of("FooApi="), PrefixSpec.overrides(List.of("FooApi=")));
        Assertions.assertEquals("", PrefixSpec.basePath(List.of("FooApi=")));
    }

    @Test
    void splitKeepsQualifiedNamesIntact() {
        Assertions.assertEquals(List.of("/de2api", "com.acme.FooApi=/v1/foo"),
                PrefixSpec.split(" /de2api , com.acme.FooApi=/v1/foo "));
        Assertions.assertEquals(List.of("/de2api", "FooApi=/foo"),
                PrefixSpec.split("/de2api，FooApi=/foo"));
        Assertions.assertEquals(List.of(), PrefixSpec.split("   "));
    }

    @Test
    void composeRoundTripsThroughSplit() {
        String text = PrefixSpec.compose("/de2api", List.of("FooApi=/foo"));
        Assertions.assertEquals("/de2api,FooApi=/foo", text);
        List<String> entries = PrefixSpec.split(text);
        Assertions.assertEquals("/de2api", PrefixSpec.basePath(entries));
        Assertions.assertEquals(List.of("FooApi=/foo"), PrefixSpec.overrides(entries));
    }

    @Test
    void composeSkipsBlankValues() {
        Assertions.assertEquals("FooApi=/foo", PrefixSpec.compose("", List.of("FooApi=/foo")));
        // A lone slash means "no prefix", so nothing is shown back to the user.
        Assertions.assertEquals("", PrefixSpec.compose("/", List.of()));
        Assertions.assertEquals("", PrefixSpec.compose(null, null));
    }

    @Test
    void matchesToleratesCosmeticDifferences() {
        Assertions.assertTrue(PrefixSpec.matches("de2api/", "/de2api", List.of()));
        Assertions.assertTrue(PrefixSpec.matches("", "", List.of()));
        Assertions.assertTrue(PrefixSpec.matches("/v1", "/v1", List.of()));
    }

    @Test
    void matchesDetectsRealEdits() {
        Assertions.assertFalse(PrefixSpec.matches("/v2", "/v1", List.of()));
        Assertions.assertFalse(PrefixSpec.matches("/v1,FooApi=/foo", "/v1", List.of()));
        Assertions.assertFalse(PrefixSpec.matches("/v1", "/v1", List.of("FooApi=/foo")));
    }
}
