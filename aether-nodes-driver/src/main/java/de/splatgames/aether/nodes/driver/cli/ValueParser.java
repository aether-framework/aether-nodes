/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.driver.cli;

import org.jetbrains.annotations.NotNull;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Converts one raw option token to a typed value without throwing for malformed input.
 *
 * <p>An implementation returns {@link ParsedValue.Invalid} for every rejected string. Throwing from
 * {@link #parse(String)} is an implementation bug rather than an input outcome. Parsers returned by the factories are
 * immutable, stateless, and thread-safe; factories make no identity guarantee.
 *
 * @param <T> parsed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParsedValue
 */
@FunctionalInterface
public interface ValueParser<T> {

    /**
     * Converts raw option text to a typed value or a concise rejection reason.
     *
     * @param raw raw option value, which may be empty
     * @return successful or invalid result; never {@code null}
     * @throws NullPointerException if {@code raw} is {@code null}
     */
    @NotNull
    ParsedValue<T> parse(@NotNull final String raw);

    /**
     * Returns a parser that accepts every string unchanged, including empty text.
     *
     * @return immutable string parser
     */
    @NotNull
    static ValueParser<String> string() {
        return raw -> ParsedValue.ok(Objects.requireNonNull(raw, "raw"));
    }

    /**
     * Returns a strict ASCII decimal integer parser with inclusive bounds.
     *
     * <p>The grammar is an optional minus followed by one or more digits from {@code 0-9}. A plus sign, whitespace,
     * underscores, and non-ASCII digits are invalid. Parsing stops as soon as overflow is certain.
     *
     * @param min inclusive lower bound
     * @param max inclusive upper bound
     * @return immutable bounded integer parser
     * @throws IllegalArgumentException if {@code min > max}
     */
    @NotNull
    static ValueParser<Integer> integer(final int min, final int max) {
        if (min > max) {
            throw new IllegalArgumentException("integer parser minimum " + min + " exceeds maximum " + max);
        }
        final String reason = "expected an integer in " + min + ".." + max;
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            if (raw.isEmpty()) {
                return ParsedValue.invalid(reason);
            }
            final boolean negative = raw.charAt(0) == '-';
            final int start = negative ? 1 : 0;
            if (start == raw.length()) {
                return ParsedValue.invalid(reason);
            }
            long magnitude = 0L;
            for (int index = start; index < raw.length(); index++) {
                final char character = raw.charAt(index);
                if (character < '0' || character > '9') {
                    return ParsedValue.invalid(reason);
                }
                try {
                    magnitude = Math.addExact(Math.multiplyExact(magnitude, 10L), character - '0');
                } catch (final ArithmeticException _) {
                    return ParsedValue.invalid(reason);
                }
            }
            final long parsed = negative ? -magnitude : magnitude;
            if (parsed < min || parsed > max) {
                return ParsedValue.invalid(reason);
            }
            return ParsedValue.ok((int) parsed);
        };
    }

    /**
     * Returns a parser for a non-negative byte size with an optional binary suffix.
     *
     * <p>The grammar is one or more ASCII digits followed by at most one of {@code k}, {@code m}, {@code g}, or
     * {@code t}, in either case. Suffixes multiply by successive powers of 1,024. Overflow is invalid.
     *
     * @return immutable byte-size parser
     */
    @NotNull
    static ValueParser<Long> size() {
        final String reason = "expected a size such as 4096, 64k, 16m or 1g";
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            if (raw.isEmpty()) {
                return ParsedValue.invalid(reason);
            }
            final char last = raw.charAt(raw.length() - 1);
            final int power = switch (last) {
                case 'k', 'K' -> 1;
                case 'm', 'M' -> 2;
                case 'g', 'G' -> 3;
                case 't', 'T' -> 4;
                default -> 0;
            };
            final int digitsEnd = power == 0 ? raw.length() : raw.length() - 1;
            final long magnitude = parseUnsignedDecimal(raw, digitsEnd);
            if (magnitude < 0) {
                return ParsedValue.invalid(reason);
            }
            long value = magnitude;
            try {
                for (int index = 0; index < power; index++) {
                    value = Math.multiplyExact(value, 1_024L);
                }
            } catch (final ArithmeticException _) {
                return ParsedValue.invalid(reason);
            }
            return ParsedValue.ok(value);
        };
    }

    /**
     * Returns a parser for one non-negative duration component.
     *
     * <p>The grammar is one or more ASCII digits followed by exactly one of {@code ms}, {@code s}, {@code m}, or
     * {@code h}. Units are lower case, combined forms are invalid, and arithmetic overflow is invalid.
     *
     * @return immutable duration parser
     */
    @NotNull
    static ValueParser<Duration> duration() {
        final String reason = "expected a duration such as 500ms, 2s, 5m or 1h";
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            final int suffixLength;
            if (raw.endsWith("ms")) {
                suffixLength = 2;
            } else if (raw.endsWith("s") || raw.endsWith("m") || raw.endsWith("h")) {
                suffixLength = 1;
            } else {
                return ParsedValue.invalid(reason);
            }
            final int digitsEnd = raw.length() - suffixLength;
            final long magnitude = parseUnsignedDecimal(raw, digitsEnd);
            if (magnitude < 0) {
                return ParsedValue.invalid(reason);
            }
            try {
                final Duration value;
                if (suffixLength == 2) {
                    value = Duration.ofMillis(magnitude);
                } else {
                    value = switch (raw.charAt(raw.length() - 1)) {
                        case 's' -> Duration.ofSeconds(magnitude);
                        case 'm' -> Duration.ofMinutes(magnitude);
                        case 'h' -> Duration.ofHours(magnitude);
                        default -> throw new AssertionError("validated duration suffix changed");
                    };
                }
                return ParsedValue.ok(value);
            } catch (final ArithmeticException _) {
                return ParsedValue.invalid(reason);
            }
        };
    }

    /**
     * Returns a parser for a non-empty unresolved host path.
     *
     * <p>Accepted paths are not resolved or normalized. A platform path-syntax failure becomes an invalid result whose
     * reason omits the repeated input text.
     *
     * @return immutable path parser
     */
    @NotNull
    static ValueParser<Path> path() {
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            if (raw.isEmpty()) {
                return ParsedValue.invalid("expected a non-empty path");
            }
            try {
                return ParsedValue.ok(Path.of(raw));
            } catch (final InvalidPathException exception) {
                return ParsedValue.invalid("invalid path: " + exception.getReason());
            }
        };
    }

    /**
     * Returns a parser accepting exactly the lower-case strings {@code true} and {@code false}.
     *
     * @return immutable strict boolean parser
     */
    @NotNull
    static ValueParser<Boolean> bool() {
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            return switch (raw) {
                case "true" -> ParsedValue.ok(Boolean.TRUE);
                case "false" -> ParsedValue.ok(Boolean.FALSE);
                default -> ParsedValue.invalid("expected true or false");
            };
        };
    }

    /**
     * Returns a parser for canonical command-line spellings of enum constants.
     *
     * <p>A spelling is the constant name converted with {@link Locale#ROOT} to lower case and with underscores replaced
     * by hyphens. Matching is exact and case-sensitive. Invalid results list spellings in declaration order.
     *
     * @param <E> enum value type
     * @param type enum class whose constants define the choices
     * @return immutable choice parser
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the enum has no constants or two constants have the same spelling
     */
    @NotNull
    static <E extends Enum<E>> ValueParser<E> choice(@NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        final E[] constants = type.getEnumConstants();
        if (constants == null || constants.length == 0) {
            throw new IllegalArgumentException("choice type " + type.getName() + " has no enum constants");
        }
        final Map<String, E> bySpelling = new LinkedHashMap<>();
        for (final E constant : constants) {
            final String spelling = constant.name().toLowerCase(Locale.ROOT).replace('_', '-');
            if (bySpelling.putIfAbsent(spelling, constant) != null) {
                throw new IllegalArgumentException(
                        "choice type " + type.getName() + " has duplicate spelling " + spelling);
            }
        }
        final Map<String, E> choices = Map.copyOf(bySpelling);
        final String reason = "expected one of " + String.join(", ", bySpelling.keySet());
        return raw -> {
            Objects.requireNonNull(raw, "raw");
            final E value = choices.get(raw);
            return value == null ? ParsedValue.invalid(reason) : ParsedValue.ok(value);
        };
    }

    /**
     * Parses an unsigned ASCII decimal prefix bounded by {@link Long#MAX_VALUE}.
     *
     * @param text complete raw value
     * @param end exclusive end of the decimal prefix
     * @return parsed non-negative value, or {@code -1} for empty, malformed, or overflowing text
     */
    private static long parseUnsignedDecimal(@NotNull final String text, final int end) {
        if (end <= 0) {
            return -1L;
        }
        long value = 0L;
        for (int index = 0; index < end; index++) {
            final char character = text.charAt(index);
            if (character < '0' || character > '9') {
                return -1L;
            }
            try {
                value = Math.addExact(Math.multiplyExact(value, 10L), character - '0');
            } catch (final ArithmeticException _) {
                return -1L;
            }
        }
        return value;
    }
}
