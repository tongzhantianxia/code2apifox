package com.jerry.code2apifox.settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses the single URL prefix box of the settings page.
 *
 * <p>Two kinds of entry share the box, because in practice they answer the same
 * question — "where does this URL start":</p>
 * <ul>
 *   <li>{@code /de2api} — a plain fragment applies to every endpoint and becomes
 *       the document's BasePath (the {@code servers} entry);</li>
 *   <li>{@code FooApi=/foo} — a per class fragment, used only when the sources
 *       carry no prefix for that class at all.</li>
 * </ul>
 *
 * <p>Splitting the parsing out of the Swing panel keeps it testable without an
 * IDE, which matters because a wrong BasePath silently prefixes every upload.</p>
 */
public final class PrefixSpec {

    private PrefixSpec() {
    }

    /** The BasePath built from all entries that carry no {@code =}. */
    public static String basePath(List<String> entries) {
        if (entries == null) {
            return "";
        }
        List<String> segments = new ArrayList<>();
        for (String entry : entries) {
            if (entry == null || entry.isBlank() || entry.indexOf('=') >= 0) {
                continue;
            }
            String segment = normalize(entry);
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        return segments.isEmpty() ? "" : "/" + String.join("/", segments);
    }

    /** The {@code ClassName=/prefix} entries, keeping their original spelling. */
    public static List<String> overrides(List<String> entries) {
        List<String> result = new ArrayList<>();
        if (entries == null) {
            return result;
        }
        for (String entry : entries) {
            if (entry == null) {
                continue;
            }
            String trimmed = entry.trim();
            int split = trimmed.indexOf('=');
            // "FooApi=" is meaningful: it states that the class has no prefix.
            if (split > 0 && !trimmed.substring(0, split).isBlank()) {
                String normalized = trimmed.substring(0, split).trim() + "="
                        + trimmed.substring(split + 1).trim();
                if (!result.contains(normalized)) {
                    result.add(normalized);
                }
            }
        }
        return result;
    }

    /**
     * Splits the box on commas only: an entry such as {@code com.acme.FooApi=/v1/foo}
     * must survive intact, so whitespace is not a separator here.
     */
    public static List<String> split(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        for (String part : raw.split("[,，]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /** True when the box still holds exactly what the stored state holds. */
    public static boolean matches(String boxText, String basePath, List<String> overrides) {
        List<String> entries = split(boxText);
        String expected = normalize(basePath == null ? "" : basePath);
        expected = expected.isEmpty() ? "" : "/" + expected;
        List<String> expectedOverrides = new ArrayList<>();
        if (overrides != null) {
            for (String override : overrides) {
                if (override != null && !override.isBlank()) {
                    expectedOverrides.add(override.trim());
                }
            }
        }
        return basePath(entries).equals(expected) && overrides(entries).equals(expectedOverrides);
    }

    /** Renders the settings back into the box: BasePath first, then overrides. */
    public static String compose(String basePath, List<String> overrides) {
        List<String> parts = new ArrayList<>();
        String normalizedBase = normalize(basePath == null ? "" : basePath);
        if (!normalizedBase.isEmpty()) {
            parts.add("/" + normalizedBase);
        }
        if (overrides != null) {
            for (String override : overrides) {
                if (override != null && !override.isBlank()) {
                    parts.add(override.trim());
                }
            }
        }
        return String.join(",", parts);
    }

    /** Strips the surrounding slashes: {@code "/a//b/"} becomes {@code a/b}. */
    static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim();
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.replaceAll("/{2,}", "/");
    }
}
