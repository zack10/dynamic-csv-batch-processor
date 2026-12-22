package com.example.csvbatch.blueprint;

import java.util.Locale;
import java.util.List;

/** The transformations supported by blueprint values. */
public final class Transformations {
    private static final List<String> FIXED_TRANSFORMATIONS = List.of(
        "trim", "uppercase", "lowercase", "strip-leading-zeros");

    private Transformations() {
    }

    public static boolean isKnown(String transformation) {
        return FIXED_TRANSFORMATIONS.contains(transformation)
            || (transformation != null && (transformation.startsWith("strip-prefix:")
                || transformation.startsWith("strip-suffix:")));
    }

    public static String apply(String value, String transformation) {
        return switch (transformation) {
            case "trim" -> value.strip();
            case "uppercase" -> value.toUpperCase(Locale.ROOT);
            case "lowercase" -> value.toLowerCase(Locale.ROOT);
            case "strip-leading-zeros" -> stripLeadingZeros(value);
            default -> {
                if (transformation.startsWith("strip-prefix:")) {
                    yield stripPrefix(value, transformation.substring("strip-prefix:".length()));
                }
                if (transformation.startsWith("strip-suffix:")) {
                    yield stripSuffix(value, transformation.substring("strip-suffix:".length()));
                }
                throw new IllegalStateException("Uncompiled transformation");
            }
        };
    }

    public static String stripLeadingZeros(String value) {
        if (!value.matches("[0-9]+")) return value;
        int firstNonZero = 0;
        while (firstNonZero < value.length() - 1 && value.charAt(firstNonZero) == '0') {
            firstNonZero++;
        }
        return value.substring(firstNonZero);
    }

    private static String stripPrefix(String value, String prefix) {
        return value.startsWith(prefix) ? value.substring(prefix.length()) : value;
    }

    private static String stripSuffix(String value, String suffix) {
        return !suffix.isEmpty() && value.endsWith(suffix)
            ? value.substring(0, value.length() - suffix.length()) : value;
    }
}
