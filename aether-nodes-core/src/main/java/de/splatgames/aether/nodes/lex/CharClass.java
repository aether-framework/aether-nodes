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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Represents a composable set of Unicode code points with constant-time ASCII membership.
 *
 * <p>The end-of-input sentinel {@code -1}, every negative integer and every value above {@code U+10FFFF} is outside
 * every character class. This makes loops such as {@code while (digits.contains(peek()))} terminate without a special
 * sentinel branch. Membership is by code point rather than UTF-16 code unit.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=charClassCompose :
 * final CharClass sigilStart = CharClass.ASCII_IDENT_START.or(CharClass.of("$"));
 * final boolean letter = sigilStart.contains('A');
 * final boolean sigil = sigilStart.contains('$');
 * final boolean endOfInput = sigilStart.contains(-1);
 * return List.of(letter, sigil, endOfInput);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity</h2>
 * Equality and hashing retain object identity because {@link #matching(String, IntPredicate)} can wrap an opaque user
 * predicate. Compare behavior with {@link #contains(int)} over the domain relevant to the language.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. A class is thread-safe when every user predicate reachable through it is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextChecks
 */
public final class CharClass {

    /**
     * The empty character class.
     */
    @NotNull
    public static final CharClass NONE = named("NONE", 0L, 0L, null);

    /**
     * ASCII digits {@code 0-9}.
     */
    @NotNull
    public static final CharClass ASCII_DIGIT = namedRange("ASCII_DIGIT", '0', '9');

    /**
     * ASCII hexadecimal digits {@code 0-9}, {@code A-F} and {@code a-f}.
     */
    @NotNull
    public static final CharClass ASCII_HEX_DIGIT = namedAscii(
            "ASCII_HEX_DIGIT", "0123456789ABCDEFabcdef");

    /**
     * ASCII octal digits {@code 0-7}.
     */
    @NotNull
    public static final CharClass ASCII_OCT_DIGIT = namedRange("ASCII_OCT_DIGIT", '0', '7');

    /**
     * ASCII binary digits {@code 0} and {@code 1}.
     */
    @NotNull
    public static final CharClass ASCII_BIN_DIGIT = namedAscii("ASCII_BIN_DIGIT", "01");

    /**
     * ASCII letters {@code A-Z} and {@code a-z}.
     */
    @NotNull
    public static final CharClass ASCII_LETTER = namedAscii(
            "ASCII_LETTER", "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz");

    /**
     * ASCII letters plus underscore.
     */
    @NotNull
    public static final CharClass ASCII_IDENT_START = namedAscii(
            "ASCII_IDENT_START", "ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz");

    /**
     * ASCII letters, digits and underscore.
     */
    @NotNull
    public static final CharClass ASCII_IDENT_PART = namedAscii(
            "ASCII_IDENT_PART", "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz");

    /**
     * Horizontal ASCII spacing characters U+0020 and U+0009.
     */
    @NotNull
    public static final CharClass HORIZONTAL_SPACE = namedAscii("HORIZONTAL_SPACE", " \t");

    /**
     * Line terminators U+000A and U+000D.
     */
    @NotNull
    public static final CharClass LINE_TERMINATOR = namedAscii("LINE_TERMINATOR", "\n\r");

    /**
     * Unicode Pattern_White_Space: U+0009-U+000D, U+0020, U+0085, U+200E-U+200F and U+2028-U+2029.
     */
    @NotNull
    public static final CharClass PATTERN_WHITE_SPACE = patternWhiteSpace();

    /**
     * UAX #31 {@code ID_Start} for the Unicode version used by the running JDK.
     */
    @NotNull
    public static final CharClass UNICODE_ID_START = namedMatching(
            "UNICODE_ID_START", codePoint -> Character.isUnicodeIdentifierStart(codePoint) && codePoint != 0x2E2F);

    /**
     * UAX #31 {@code ID_Continue} for the Unicode version used by the running JDK.
     */
    @NotNull
    public static final CharClass UNICODE_ID_CONTINUE = namedMatching(
            "UNICODE_ID_CONTINUE", codePoint -> Character.isUnicodeIdentifierPart(codePoint)
                    && !Character.isIdentifierIgnorable(codePoint) && codePoint != 0x2E2F);

    /**
     * Java identifier-start code points excluding identifier-ignorable characters.
     */
    @NotNull
    public static final CharClass JAVA_IDENT_START = namedMatching(
            "JAVA_IDENT_START", codePoint -> Character.isJavaIdentifierStart(codePoint)
                    && !Character.isIdentifierIgnorable(codePoint));

    /**
     * Java identifier-part code points excluding identifier-ignorable characters.
     */
    @NotNull
    public static final CharClass JAVA_IDENT_PART = namedMatching(
            "JAVA_IDENT_PART", codePoint -> Character.isJavaIdentifierPart(codePoint)
                    && !Character.isIdentifierIgnorable(codePoint));

    /**
     * Explicit text-flow controls U+202A-U+202E and U+2066-U+2069.
     */
    @NotNull
    public static final CharClass TEXT_FLOW_CONTROL = namedMatching(
            "TEXT_FLOW_CONTROL", codePoint -> (codePoint >= 0x202A && codePoint <= 0x202E)
                    || (codePoint >= 0x2066 && codePoint <= 0x2069));

    /**
     * ASCII membership for code points 0 through 63.
     */
    private final long asciiLow;

    /**
     * ASCII membership for code points 64 through 127.
     */
    private final long asciiHigh;

    /**
     * Membership above ASCII, or {@code null} when no such member exists.
     */
    @Nullable
    private final IntPredicate nonAscii;

    /**
     * Bounded deterministic description.
     */
    @NotNull
    private final String name;

    /**
     * Creates an immutable class from precomputed ASCII words and an optional non-ASCII predicate.
     *
     * @param name the bounded display name
     * @param asciiLow membership bits for code points 0 through 63
     * @param asciiHigh membership bits for code points 64 through 127
     * @param nonAscii the predicate used only for valid code points above 127
     */
    private CharClass(@NotNull final String name, final long asciiLow, final long asciiHigh,
                      @Nullable final IntPredicate nonAscii) {
        this.name = cap(name);
        this.asciiLow = asciiLow;
        this.asciiHigh = asciiHigh;
        this.nonAscii = nonAscii;
    }

    /**
     * Creates a class containing the code points present in a string.
     *
     * <p>The string is traversed by code point. A lone surrogate is retained as its surrogate code point. The empty
     * string produces a new empty class rather than returning {@link #NONE}.
     *
     * @param chars the characters to include
     * @return a new exact finite character class
     * @throws NullPointerException if {@code chars} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static CharClass of(@NotNull final String chars) {
        Objects.requireNonNull(chars, "chars");
        final long[] ascii = asciiBits(chars);
        final int[] collected = new int[chars.length()];
        int count = 0;
        for (int offset = 0; offset < chars.length();) {
            final int codePoint = chars.codePointAt(offset);
            if (codePoint >= 128) {
                collected[count++] = codePoint;
            }
            offset += Character.charCount(codePoint);
        }
        final int[] nonAsciiCodePoints = Arrays.copyOf(collected, count);
        Arrays.sort(nonAsciiCodePoints);
        final IntPredicate predicate = count == 0
                ? null : codePoint -> Arrays.binarySearch(nonAsciiCodePoints, codePoint) >= 0;
        final StringBuilder escaped = new StringBuilder(chars.length() + 8);
        DumpEscapes.append(escaped, chars, 0, chars.length());
        return new CharClass("of(\"" + escaped + "\")", ascii[0], ascii[1], predicate);
    }

    /**
     * Creates an inclusive code-point range.
     *
     * @param fromCodePoint the first included code point
     * @param toCodePoint the last included code point
     * @return a new range class
     * @throws IllegalArgumentException if either endpoint is outside the Unicode domain or the range is reversed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static CharClass range(final int fromCodePoint, final int toCodePoint) {
        if (fromCodePoint < 0) {
            throw new IllegalArgumentException("fromCodePoint must be non-negative: " + fromCodePoint);
        }
        if (toCodePoint > Character.MAX_CODE_POINT) {
            throw new IllegalArgumentException("toCodePoint exceeds U+10FFFF: " + toCodePoint);
        }
        if (fromCodePoint > toCodePoint) {
            throw new IllegalArgumentException(
                    "fromCodePoint " + fromCodePoint + " exceeds toCodePoint " + toCodePoint);
        }
        long low = 0L;
        long high = 0L;
        final int asciiEnd = Math.min(toCodePoint, 127);
        for (int codePoint = fromCodePoint; codePoint <= asciiEnd; codePoint++) {
            if (codePoint < 64) {
                low |= 1L << codePoint;
            } else {
                high |= 1L << (codePoint - 64);
            }
        }
        final IntPredicate predicate = toCodePoint < 128
                ? null : codePoint -> codePoint >= fromCodePoint && codePoint <= toCodePoint;
        final String name = "[U+" + hex(fromCodePoint) + "..U+" + hex(toCodePoint) + "]";
        return new CharClass(name, low, high, predicate);
    }

    /**
     * Creates a class backed by a user predicate.
     *
     * <p>The predicate is called once for each ASCII code point during construction and retained for code points above
     * ASCII. It must be pure and thread-safe. Exceptions from it propagate unchanged.
     *
     * @param name the non-blank display name
     * @param codePoints the membership predicate
     * @return a new predicate-backed class
     * @throws NullPointerException if {@code name} or {@code codePoints} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static CharClass matching(@NotNull final String name, @NotNull final IntPredicate codePoints) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(codePoints, "codePoints");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        final long[] ascii = predicateBits(codePoints);
        return new CharClass(name, ascii[0], ascii[1], codePoints);
    }

    /**
     * Returns the union with another class.
     *
     * @param other the second operand
     * @return a new class containing members of either operand
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CharClass or(@NotNull final CharClass other) {
        Objects.requireNonNull(other, "other");
        final IntPredicate predicate;
        if (this.nonAscii == null) {
            predicate = other.nonAscii;
        } else if (other.nonAscii == null) {
            predicate = this.nonAscii;
        } else {
            predicate = codePoint -> this.nonAscii.test(codePoint) || other.nonAscii.test(codePoint);
        }
        return new CharClass("(" + this.name + " | " + other.name + ")",
                this.asciiLow | other.asciiLow, this.asciiHigh | other.asciiHigh, predicate);
    }

    /**
     * Returns the set difference from another class.
     *
     * @param other the members to remove
     * @return a new class containing members of the current set not present in {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CharClass minus(@NotNull final CharClass other) {
        Objects.requireNonNull(other, "other");
        final IntPredicate predicate;
        if (this.nonAscii == null) {
            predicate = null;
        } else if (other.nonAscii == null) {
            predicate = this.nonAscii;
        } else {
            predicate = codePoint -> this.nonAscii.test(codePoint) && !other.nonAscii.test(codePoint);
        }
        return new CharClass("(" + this.name + " - " + other.name + ")",
                this.asciiLow & ~other.asciiLow, this.asciiHigh & ~other.asciiHigh, predicate);
    }

    /**
     * Tests membership for a Unicode code point or the end-of-input sentinel.
     *
     * @param codePointOrEof a Unicode code point, {@code -1}, or any other integer
     * @return {@code true} exactly when the valid code point belongs to the class
     */
    @Contract(pure = true)
    public boolean contains(final int codePointOrEof) {
        if (codePointOrEof < 0) {
            return false;
        }
        if (codePointOrEof < 64) {
            return (this.asciiLow & 1L << codePointOrEof) != 0L;
        }
        if (codePointOrEof < 128) {
            return (this.asciiHigh & 1L << (codePointOrEof - 64)) != 0L;
        }
        if (codePointOrEof > Character.MAX_CODE_POINT) {
            return false;
        }
        return this.nonAscii != null && this.nonAscii.test(codePointOrEof);
    }

    /**
     * Reports whether membership is represented entirely by the two ASCII words.
     *
     * @return {@code true} when membership is represented entirely by the two ASCII words
     */
    @Contract(pure = true)
    public boolean isAsciiOnly() {
        return this.nonAscii == null;
    }

    /**
     * Returns the bounded name fixed when the class was created.
     *
     * @return a description of at most 64 UTF-16 code units
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.name;
    }

    /**
     * Creates a named constant without changing its representation.
     *
     * @param name the constant name
     * @param low low ASCII bits
     * @param high high ASCII bits
     * @param predicate optional non-ASCII membership
     * @return the immutable named class
     */
    @NotNull
    private static CharClass named(@NotNull final String name, final long low, final long high,
                                   @Nullable final IntPredicate predicate) {
        return new CharClass(name, low, high, predicate);
    }

    /**
     * Creates an ASCII-only named class from literal members.
     *
     * @param name the constant name
     * @param members the ASCII members
     * @return the immutable named class
     */
    @NotNull
    private static CharClass namedAscii(@NotNull final String name, @NotNull final String members) {
        final long[] bits = asciiBits(members);
        return named(name, bits[0], bits[1], null);
    }

    /**
     * Creates an ASCII-only named inclusive range.
     *
     * @param name the constant name
     * @param from the first member
     * @param to the last member
     * @return the immutable named class
     */
    @NotNull
    private static CharClass namedRange(@NotNull final String name, final int from, final int to) {
        long low = 0L;
        long high = 0L;
        for (int codePoint = from; codePoint <= to; codePoint++) {
            if (codePoint < 64) {
                low |= 1L << codePoint;
            } else {
                high |= 1L << (codePoint - 64);
            }
        }
        return named(name, low, high, null);
    }

    /**
     * Creates a named predicate class while precomputing ASCII membership.
     *
     * @param name the constant name
     * @param predicate the complete membership predicate
     * @return the immutable named class
     */
    @NotNull
    private static CharClass namedMatching(@NotNull final String name, @NotNull final IntPredicate predicate) {
        final long[] bits = predicateBits(predicate);
        return named(name, bits[0], bits[1], predicate);
    }

    /**
     * Creates the fixed Unicode Pattern_White_Space class.
     *
     * @return the named class with eleven members
     */
    @NotNull
    private static CharClass patternWhiteSpace() {
        long low = 0L;
        for (int codePoint = 0x0009; codePoint <= 0x000D; codePoint++) {
            low |= 1L << codePoint;
        }
        low |= 1L << 0x0020;
        return named("PATTERN_WHITE_SPACE", low, 0L,
                codePoint -> codePoint == 0x0085 || codePoint == 0x200E || codePoint == 0x200F
                        || codePoint == 0x2028 || codePoint == 0x2029);
    }

    /**
     * Builds the two ASCII words from code points present in a string.
     *
     * @param members the source string
     * @return a two-element low/high bitmap array
     */
    @NotNull
    private static long[] asciiBits(@NotNull final String members) {
        long low = 0L;
        long high = 0L;
        for (int offset = 0; offset < members.length();) {
            final int codePoint = members.codePointAt(offset);
            if (codePoint < 64) {
                low |= 1L << codePoint;
            } else if (codePoint < 128) {
                high |= 1L << (codePoint - 64);
            }
            offset += Character.charCount(codePoint);
        }
        return new long[]{low, high};
    }

    /**
     * Probes all ASCII code points for a predicate.
     *
     * @param predicate the predicate to probe
     * @return a two-element low/high bitmap array
     */
    @NotNull
    private static long[] predicateBits(@NotNull final IntPredicate predicate) {
        long low = 0L;
        long high = 0L;
        for (int codePoint = 0; codePoint < 128; codePoint++) {
            if (predicate.test(codePoint)) {
                if (codePoint < 64) {
                    low |= 1L << codePoint;
                } else {
                    high |= 1L << (codePoint - 64);
                }
            }
        }
        return new long[]{low, high};
    }

    /**
     * Formats a code point with at least four upper-case hexadecimal digits.
     *
     * @param codePoint the valid Unicode code point
     * @return the hexadecimal digits without a prefix
     */
    @NotNull
    private static String hex(final int codePoint) {
        final String value = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        return "0".repeat(Math.max(0, 4 - value.length())) + value;
    }

    /**
     * Caps a display name to 64 UTF-16 units without splitting a surrogate pair.
     *
     * @param value the uncapped name
     * @return {@code value} or a capped spelling ending in three dots
     */
    @NotNull
    private static String cap(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 61;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
