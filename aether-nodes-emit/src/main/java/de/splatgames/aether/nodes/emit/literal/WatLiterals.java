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

package de.splatgames.aether.nodes.emit.literal;

import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Spells WebAssembly 3.0 text strings, identifiers and exact floating constants.
 *
 * <h2>Strings and identifiers</h2>
 * The {@link String} overload emits a valid UTF-8 name string: visible Unicode remains readable while controls,
 * invisible formatting characters, quotation marks and backslashes are escaped. The byte-array overload emits any data
 * segment bytes. Identifiers use the compact {@code $idchar+} form where possible and the WebAssembly 3.0 quoted form
 * otherwise. Tools predating the 3.0 text grammar, including wabt 1.0.32, can reject quoted identifiers.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=watLiterals :
 * return String.join(
 *         "\n",
 *         WatLiterals.identifier("counter"),
 *         WatLiterals.identifier("a b"),
 *         WatLiterals.string(new byte[] {0, 'h', 'i', (byte) 0xFF}),
 *         WatLiterals.f32(Float.floatToRawIntBits(1.5f)),
 *         WatLiterals.f64(0x7FF8000000000001L));
 * }
 * <!-- @formatter:on -->
 *
 * <p>Floating methods take raw bits so every NaN payload and sign is retained. Finite values use hexadecimal notation,
 * which is exact under both WebAssembly 2.0 and 3.0 text grammars. Text operations are linear in input length and
 * floating operations are constant time. Output is deterministic. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralDiagnostics#unrepresentable(LiteralTarget, String, de.splatgames.aether.nodes.source.Span)
 */
public final class WatLiterals {

    /**
     * Prevents construction of the literal utility.
     */
    private WatLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a well-formed UTF-16 value as a WebAssembly UTF-8 name string.
     *
     * <p>Printable ASCII is retained except quotation mark and backslash. Tab, LF and CR use short escapes; other ASCII
     * controls use lower-case byte escapes. Non-ASCII members of the fixed invisible set use lower-case
     * {@code \\u{hex}} escapes, while other Unicode code points remain verbatim.
     *
     * @param value the well-formed UTF-16 value to spell
     * @return one quoted WebAssembly text string whose bytes form valid UTF-8
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a lone surrogate or the result would exceed
     *         2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        requireWellFormed(value);
        long measured = 2;
        for (int index = 0; index < value.length();) {
            final int codePoint = value.codePointAt(index);
            measured += escapedCodePointLength(codePoint);
            index += Character.charCount(codePoint);
        }
        final int capacity = TextEscapes.checkedLength(measured, "WebAssembly text string");
        final StringBuilder result = new StringBuilder(capacity).append('"');
        for (int index = 0; index < value.length();) {
            final int codePoint = value.codePointAt(index);
            appendCodePoint(codePoint, result);
            index += Character.charCount(codePoint);
        }
        return result.append('"').toString();
    }

    /**
     * Spells arbitrary bytes as a WebAssembly data-segment string.
     *
     * <p>The array is read during the call and is neither retained nor modified. Printable ASCII remains readable;
     * other bytes use lower-case two-digit escapes.
     *
     * @param bytes the exact bytes to spell
     * @return one quoted WebAssembly text byte string
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String string(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        long measured = 2;
        for (final byte value : bytes) {
            measured += escapedByteLength(value);
        }
        final int capacity = TextEscapes.checkedLength(measured, "WebAssembly byte string");
        final StringBuilder result = new StringBuilder(capacity).append('"');
        for (final byte value : bytes) {
            appendByte(value, result);
        }
        return result.append('"').toString();
    }

    /**
     * Spells a non-empty WebAssembly 3.0 text identifier.
     *
     * <p>Names containing only text-format identifier characters use the unquoted form. Every other accepted name uses
     * a quoted UTF-8 name string. Lone surrogates are not representable in a WebAssembly name.
     *
     * @param name the non-empty well-formed UTF-16 name
     * @return a dollar-prefixed plain or quoted WebAssembly identifier
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, contains a lone surrogate or the result would exceed
     *         2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String identifier(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("WebAssembly identifier name must not be empty");
        }
        requireWellFormed(name);
        boolean plain = true;
        for (int index = 0; plain && index < name.length(); index++) {
            plain = isIdentifierCharacter(name.charAt(index));
        }
        if (plain) {
            TextEscapes.checkedLength(name.length() + 1L, "WebAssembly identifier");
            return '$' + name;
        }
        final String quoted = string(name);
        TextEscapes.checkedLength(quoted.length() + 1L, "WebAssembly identifier");
        return '$' + quoted;
    }

    /**
     * Spells a WebAssembly {@code f32} constant from its raw bits.
     *
     * <p>Infinity and NaN are recognized without converting through {@code float}. The canonical quiet-NaN payload uses
     * {@code nan}; every other non-zero payload uses lower-case {@code nan:0x...}. Finite values use exact hexadecimal
     * notation, including signed zero.
     *
     * @param rawBits the exact IEEE 754 binary32 bits
     * @return a WebAssembly text floating constant preserving sign and payload
     */
    @NotNull
    @Contract(pure = true)
    public static String f32(final int rawBits) {
        final int exponent = rawBits >>> 23 & 0xFF;
        final int mantissa = rawBits & 0x7FFFFF;
        if (exponent == 0xFF) {
            final String sign = rawBits < 0 ? "-" : "";
            if (mantissa == 0) {
                return sign + "inf";
            }
            if (mantissa == 0x400000) {
                return sign + "nan";
            }
            return sign + "nan:0x" + Integer.toHexString(mantissa);
        }
        return Float.toHexString(Float.intBitsToFloat(rawBits));
    }

    /**
     * Spells a WebAssembly {@code f64} constant from its raw bits.
     *
     * <p>Infinity and NaN are recognized without converting through {@code double}. The canonical quiet-NaN payload
     * uses {@code nan}; every other non-zero payload uses lower-case {@code nan:0x...}. Finite values use exact
     * hexadecimal
     * notation, including signed zero.
     *
     * @param rawBits the exact IEEE 754 binary64 bits
     * @return a WebAssembly text floating constant preserving sign and payload
     */
    @NotNull
    @Contract(pure = true)
    public static String f64(final long rawBits) {
        final int exponent = (int) (rawBits >>> 52 & 0x7FF);
        final long mantissa = rawBits & 0xFFFFFFFFFFFFFL;
        if (exponent == 0x7FF) {
            final String sign = rawBits < 0 ? "-" : "";
            if (mantissa == 0) {
                return sign + "inf";
            }
            if (mantissa == 0x8000000000000L) {
                return sign + "nan";
            }
            return sign + "nan:0x" + Long.toHexString(mantissa);
        }
        return Double.toHexString(Double.longBitsToDouble(rawBits));
    }

    /**
     * Validates surrogate pairing and preserves the strict encoder's actionable failure wording.
     *
     * @param value the UTF-16 value to validate
     * @throws IllegalArgumentException if a lone surrogate is present
     */
    private static void requireWellFormed(@NotNull final String value) {
        final int index = StrictUtf8.firstLoneSurrogate(value);
        if (index >= 0) {
            final StringBuilder codeUnit = new StringBuilder(4);
            TextEscapes.appendHex(codeUnit, value.charAt(index), 4, true);
            throw new IllegalArgumentException("value contains a lone surrogate U+" + codeUnit + " at index " + index);
        }
    }

    /**
     * Measures one scalar value in WebAssembly name-string syntax.
     *
     * @param codePoint the scalar value to measure
     * @return the exact output width
     */
    private static int escapedCodePointLength(final int codePoint) {
        if (codePoint == '\t' || codePoint == '\n' || codePoint == '\r'
                || codePoint == '"' || codePoint == '\\') {
            return 2;
        }
        if (codePoint < 0x80 && TextEscapes.isInvisible(codePoint)) {
            return 3;
        }
        if (TextEscapes.isInvisible(codePoint)) {
            return hexadecimalDigits(codePoint) + 4;
        }
        return Character.charCount(codePoint);
    }

    /**
     * Appends one scalar value in WebAssembly name-string syntax.
     *
     * @param codePoint the scalar value to append
     * @param out the destination builder
     */
    private static void appendCodePoint(final int codePoint, @NotNull final StringBuilder out) {
        switch (codePoint) {
            case '\t' -> out.append("\\t");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '"' -> out.append("\\\"");
            case '\\' -> out.append("\\\\");
            default -> {
                if (codePoint < 0x80 && TextEscapes.isInvisible(codePoint)) {
                    out.append('\\');
                    TextEscapes.appendHex(out, codePoint, 2, false);
                } else if (TextEscapes.isInvisible(codePoint)) {
                    out.append("\\u{");
                    TextEscapes.appendHex(out, codePoint, hexadecimalDigits(codePoint), false);
                    out.append('}');
                } else {
                    out.appendCodePoint(codePoint);
                }
            }
        }
    }

    /**
     * Measures one raw byte in WebAssembly string syntax.
     *
     * @param value the byte to measure
     * @return one, two or three output characters
     */
    private static int escapedByteLength(final byte value) {
        final int unsigned = value & 0xFF;
        if (unsigned == '\t' || unsigned == '\n' || unsigned == '\r'
                || unsigned == '"' || unsigned == '\\') {
            return 2;
        }
        return unsigned >= 0x20 && unsigned <= 0x7E ? 1 : 3;
    }

    /**
     * Appends one raw byte in WebAssembly string syntax.
     *
     * @param value the byte to append
     * @param out the destination builder
     */
    private static void appendByte(final byte value, @NotNull final StringBuilder out) {
        final int unsigned = value & 0xFF;
        switch (unsigned) {
            case '\t' -> out.append("\\t");
            case '\n' -> out.append("\\n");
            case '\r' -> out.append("\\r");
            case '"' -> out.append("\\\"");
            case '\\' -> out.append("\\\\");
            default -> {
                if (unsigned >= 0x20 && unsigned <= 0x7E) {
                    out.append((char) unsigned);
                } else {
                    out.append('\\');
                    TextEscapes.appendHex(out, unsigned, 2, false);
                }
            }
        }
    }

    /**
     * Tests membership in WebAssembly's plain text-identifier alphabet.
     *
     * @param character the UTF-16 unit to test
     * @return whether it is an ASCII {@code idchar}
     */
    private static boolean isIdentifierCharacter(final char character) {
        return (character >= '0' && character <= '9')
                || (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || "!#$%&'*+-./:<=>?@\\^_`|~".indexOf(character) >= 0;
    }

    /**
     * Counts hexadecimal digits without leading zeros.
     *
     * @param value the positive value to spell
     * @return the number of lower-case hexadecimal digits
     */
    private static int hexadecimalDigits(final int value) {
        return value == 0 ? 1 : (Integer.SIZE - Integer.numberOfLeadingZeros(value) + 3) / 4;
    }
}
