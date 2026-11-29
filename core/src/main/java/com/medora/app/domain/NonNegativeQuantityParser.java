package com.medora.app.domain;

import java.util.OptionalInt;

/** Parses an optional whole-number quantity without silently clamping invalid input. */
public final class NonNegativeQuantityParser {
    private NonNegativeQuantityParser() {}

    public static OptionalInt parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return OptionalInt.empty();
        try {
            int value = Integer.parseInt(raw.trim());
            return value < 0 ? OptionalInt.empty() : OptionalInt.of(value);
        } catch (NumberFormatException invalid) {
            return OptionalInt.empty();
        }
    }
}
