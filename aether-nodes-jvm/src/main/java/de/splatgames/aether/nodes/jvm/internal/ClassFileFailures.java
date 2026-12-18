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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Centralizes version-sensitive JDK class-file failure parsing and bounded diagnostic text.
 *
 * <p>The JDK writer reports caller mistakes and representational limits with the same exception types. The emitter
 * calls this utility only after the body callback returned, which establishes that serialization caused the failure.
 * Message parsing stays isolated here so each recognized JDK spelling has a direct regression test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ClassFileFailures {

    /**
     * JDK spelling for an invalid method {@code Code} length.
     */
    @NotNull
    private static final Pattern CODE_LENGTH = Pattern.compile(
            "^Code length (\\d+) is outside the allowed range in (.+)$");

    /**
     * JDK spelling for an out-of-range constant-pool index.
     */
    @NotNull
    private static final Pattern INVALID_INDEX = Pattern.compile("^(\\d+) is not a valid index\\.");

    /**
     * Maximum exception headline retained in diagnostics.
     */
    private static final int DIAGNOSTIC_TEXT_LIMIT = 512;

    /**
     * Prevents construction of the classification utility.
     *
     * @throws AssertionError always
     */
    private ClassFileFailures() {
        throw new AssertionError("no instances");
    }

    /**
     * Classifies one serialization-phase exception by its bounded first message line.
     *
     * @param exception the exception thrown after the class body returned
     * @param unresolvedType the last type recorded by the terminal hierarchy resolver, or {@code null}
     * @return the classified failure details
     * @throws NullPointerException if {@code exception} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Classification classify(@NotNull final RuntimeException exception,
                                          @Nullable final ClassDesc unresolvedType) {
        Objects.requireNonNull(exception, "exception");
        final String headline = firstLine(message(exception), DIAGNOSTIC_TEXT_LIMIT);
        final Matcher codeLength = CODE_LENGTH.matcher(headline);
        if (codeLength.matches()) {
            final int size = parsePositiveInt(codeLength.group(1));
            if (size >= 65_536) {
                return new Classification(JvmEmitFailure.CODE_TOO_LARGE, headline, codeLength.group(2), size);
            }
            return new Classification(JvmEmitFailure.INVALID_CLASS, headline, null, -1);
        }
        final Matcher invalidIndex = INVALID_INDEX.matcher(headline);
        if (invalidIndex.find() && parsePositiveInt(invalidIndex.group(1)) >= 65_536) {
            return new Classification(JvmEmitFailure.CONSTANT_POOL_OVERFLOW, headline, null, -1);
        }
        if (headline.startsWith("Constant pool is too large")) {
            return new Classification(JvmEmitFailure.CONSTANT_POOL_OVERFLOW, headline, null, -1);
        }
        if (headline.startsWith("Could not resolve class ") && unresolvedType != null) {
            return new Classification(JvmEmitFailure.UNRESOLVED_TYPE, headline, null, -1);
        }
        return new Classification(JvmEmitFailure.INVALID_CLASS, headline, null, -1);
    }

    /**
     * Returns an exception's complete message or a useful class name when it has no message.
     *
     * @param throwable the failure to describe
     * @return the complete message, or the exception class's simple name
     * @throws NullPointerException if {@code throwable} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String message(@NotNull final Throwable throwable) {
        Objects.requireNonNull(throwable, "throwable");
        final String message = throwable.getMessage();
        return message == null ? throwable.getClass().getSimpleName() : message;
    }

    /**
     * Returns the first line of text, capped without splitting a surrogate pair.
     *
     * @param text the source text
     * @param maxUnits maximum retained UTF-16 units
     * @return the bounded first line
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code maxUnits} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String firstLine(@NotNull final String text, final int maxUnits) {
        Objects.requireNonNull(text, "text");
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be non-negative: " + maxUnits);
        }
        int end = text.length();
        final int lineFeed = text.indexOf('\n');
        if (lineFeed >= 0) {
            end = Math.min(end, lineFeed);
        }
        final int carriageReturn = text.indexOf('\r');
        if (carriageReturn >= 0) {
            end = Math.min(end, carriageReturn);
        }
        if (end <= maxUnits) {
            return text.substring(0, end);
        }
        int boundedEnd = maxUnits;
        if (boundedEnd > 0
                && Character.isHighSurrogate(text.charAt(boundedEnd - 1))
                && boundedEnd < end
                && Character.isLowSurrogate(text.charAt(boundedEnd))) {
            boundedEnd--;
        }
        return text.substring(0, boundedEnd);
    }

    /**
     * Removes run-specific VM addresses from hidden-class names in diagnostic text.
     *
     * <p>The VM writes names as {@code C/0x1234}, {@code p.C/0x1234} or {@code p/C+0x1234}; a nominal name need not
     * be qualified or consist solely of Java identifiers. It can also embed an address in a lambda proxy host such as
     * {@code p.C_0x1234$$Lambda}. A linear scan removes every recognized suffix without recursive regular-expression
     * matching over the number of name segments.
     *
     * @param text the text to normalize
     * @return deterministic text without hidden-class address suffixes
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String withoutHiddenClassAddresses(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder normalized = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            final int addressEnd = hiddenAddressEnd(text, index);
            if (addressEnd > index) {
                index = addressEnd;
            } else {
                normalized.append(text.charAt(index));
                index++;
            }
        }
        return normalized.toString();
    }

    /**
     * Returns the index after a hidden-class address beginning at one source index.
     *
     * <p>The two VM suffix styles have distinct terminators: class names use {@code /0x} or {@code +0x}, while a
     * lambda host uses {@code _0x} immediately before {@code $$Lambda}. Each address is preceded by an identifier
     * code point and has one to sixteen hexadecimal units.
     *
     * @param text the complete text being normalized
     * @param index the candidate suffix start
     * @return the index after a recognized address, or {@code index} when no address starts there
     */
    private static int hiddenAddressEnd(@NotNull final String text, final int index) {
        if (index == 0 || !Character.isJavaIdentifierPart(Character.codePointBefore(text, index))) {
            return index;
        }
        final char separator = text.charAt(index);
        if (separator != '/' && separator != '+' && separator != '_') {
            return index;
        }
        if (text.length() - index < 3 || text.charAt(index + 1) != '0' || text.charAt(index + 2) != 'x') {
            return index;
        }
        int cursor = index + 3;
        final int hexadecimalStart = cursor;
        while (cursor < text.length() && cursor - hexadecimalStart < 16 && isHexadecimal(text.charAt(cursor))) {
            cursor++;
        }
        if (cursor == hexadecimalStart) {
            return index;
        }
        if (separator == '_') {
            return text.startsWith("$$Lambda", cursor) ? cursor : index;
        }
        if (cursor < text.length() && Character.isJavaIdentifierPart(Character.codePointAt(text, cursor))) {
            return index;
        }
        return cursor;
    }

    /**
     * Reports whether one UTF-16 unit is an ASCII hexadecimal digit.
     *
     * @param unit the unit to classify
     * @return whether the unit is hexadecimal
     */
    private static boolean isHexadecimal(final char unit) {
        return (unit >= '0' && unit <= '9')
                || (unit >= 'a' && unit <= 'f')
                || (unit >= 'A' && unit <= 'F');
    }

    /**
     * Returns bounded single-line summary text, adding an ellipsis when content was omitted.
     *
     * <p>The result occupies at most {@code maxUnits} UTF-16 units and never splits a surrogate pair. A line ending or
     * excess length consumes three units for an ASCII ellipsis when the bound permits one.
     *
     * @param text the source text
     * @param maxUnits maximum result length in UTF-16 units
     * @return unchanged text or a bounded first-line prefix
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code maxUnits} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String summarize(@NotNull final String text, final int maxUnits) {
        Objects.requireNonNull(text, "text");
        if (maxUnits < 0) {
            throw new IllegalArgumentException("maxUnits must be non-negative: " + maxUnits);
        }
        int lineEnd = text.length();
        final int lineFeed = text.indexOf('\n');
        if (lineFeed >= 0) {
            lineEnd = Math.min(lineEnd, lineFeed);
        }
        final int carriageReturn = text.indexOf('\r');
        if (carriageReturn >= 0) {
            lineEnd = Math.min(lineEnd, carriageReturn);
        }
        if (lineEnd == text.length() && lineEnd <= maxUnits) {
            return text;
        }
        final int ellipsisLength = Math.min(3, maxUnits);
        int end = Math.min(lineEnd, maxUnits - ellipsisLength);
        if (end > 0
                && Character.isHighSurrogate(text.charAt(end - 1))
                && end < lineEnd
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + ".".repeat(ellipsisLength);
    }

    /**
     * Converts a nominal descriptor to its dot-separated binary name.
     *
     * @param type the class-or-interface descriptor
     * @return the descriptor's binary name, preserving dollar signs
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is not a class-or-interface descriptor
     */
    @NotNull
    @Contract(pure = true)
    public static String binaryName(@NotNull final ClassDesc type) {
        Objects.requireNonNull(type, "type");
        if (!type.isClassOrInterface()) {
            throw new IllegalArgumentException("type must be a class-or-interface descriptor: " + type);
        }
        final String descriptor = type.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    /**
     * Escapes an internal class name into safe relative dump-path segments.
     *
     * <p>Slash separators remain separators. Every UTF-16 unit other than an ASCII letter, digit, underscore, dollar or
     * hyphen becomes a percent sign and four upper-case hexadecimal digits. No input segment can therefore become
     * {@code .} or {@code ..}.
     *
     * @param internalName the slash-separated internal class name
     * @return a safe slash-separated relative path without an extension
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if the name starts or ends with a slash or contains an empty segment
     */
    @NotNull
    @Contract(pure = true)
    public static String escapeDumpName(@NotNull final String internalName) {
        Objects.requireNonNull(internalName, "internalName");
        if (internalName.isEmpty() || internalName.charAt(0) == '/'
                || internalName.charAt(internalName.length() - 1) == '/'
                || internalName.contains("//")) {
            throw new IllegalArgumentException("internalName must contain non-empty segments: " + internalName);
        }
        final StringBuilder escaped = new StringBuilder(internalName.length());
        for (int index = 0; index < internalName.length(); index++) {
            final char unit = internalName.charAt(index);
            if (unit == '/') {
                escaped.append('/');
            } else if (isSafeDumpUnit(unit)) {
                escaped.append(unit);
            } else {
                escaped.append('%');
                final String hexadecimal = Integer.toHexString(unit).toUpperCase(Locale.ROOT);
                escaped.append("0".repeat(4 - hexadecimal.length())).append(hexadecimal);
            }
        }
        return escaped.toString();
    }

    /**
     * Parses a non-negative decimal integer used by JDK class-file messages.
     *
     * @param decimal the matched decimal digits
     * @return the parsed value, or {@code -1} when it does not fit in an {@code int}
     */
    private static int parsePositiveInt(@NotNull final String decimal) {
        try {
            return Integer.parseInt(decimal);
        } catch (final NumberFormatException ignored) {
            return -1;
        }
    }

    /**
     * Tests whether one UTF-16 unit may appear literally in a dump-path segment.
     *
     * @param unit the unit to test
     * @return {@code true} for ASCII letters, digits, underscore, dollar or hyphen
     */
    private static boolean isSafeDumpUnit(final char unit) {
        return unit >= 'A' && unit <= 'Z'
                || unit >= 'a' && unit <= 'z'
                || unit >= '0' && unit <= '9'
                || unit == '_'
                || unit == '$'
                || unit == '-';
    }

    /**
     * Carries the parsed details needed to construct a guest-oriented diagnostic.
     *
     * @param failure the classified failure kind
     * @param headline the bounded first exception-message line
     * @param method the JDK method display for a code-size failure, or {@code null}
     * @param size the parsed code size, or {@code -1} when not applicable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Classification(@NotNull JvmEmitFailure failure,
            @NotNull String headline,
            @Nullable String method,
            int size) {

        /**
         * Rejects null required classification state.
         *
         * @throws NullPointerException if {@code failure} or {@code headline} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Classification {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(headline, "headline");
        }
    }
}
