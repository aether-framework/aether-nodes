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
 * Spells byte strings, names and exact floating constants for LLVM IR text.
 *
 * <h2>Byte-oriented text</h2>
 * Java strings are encoded as strict UTF-8. Lone surrogates fail with their UTF-16 index so a backend can convert the
 * contract failure to {@code AN0700}. Raw-byte overloads preserve every byte. String constants include their
 * {@code [N x i8]} type, preventing a declared array size from disagreeing with the escaped payload.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=llvmCString :
 * final String greeting = "@greeting = private unnamed_addr constant "
 *         + LlvmIrLiterals.cString("Hi \"you\"\n", true);
 * final String local = LlvmIrLiterals.identifier('%', "my var");
 * final String value = LlvmIrLiterals.floatingHex(0.1f);
 * return String.join("\n", greeting, local, value);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Every byte outside printable ASCII, plus quotation mark and backslash, uses an upper-case {@code \XX} escape.
 * Floating spellings preserve all raw bits, including NaN payloads. Text operations are linear in input length;
 * floating operations are constant time. Output is deterministic. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralDiagnostics#unrepresentable(LiteralTarget, String, de.splatgames.aether.nodes.source.Span)
 */
public final class LlvmIrLiterals {

    /**
     * Prevents construction of the literal utility.
     */
    private LlvmIrLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Encodes a Java string as a typed LLVM IR UTF-8 byte-string constant.
     *
     * @param value the well-formed UTF-16 value to encode
     * @param nulTerminated whether one trailing zero byte is included in both the type and payload
     * @return a typed constant such as {@code [4 x i8] c"abc\00"}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a lone surrogate or the result would exceed
     *         2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String cString(@NotNull final String value, final boolean nulTerminated) {
        Objects.requireNonNull(value, "value");
        final byte[] bytes = StrictUtf8.encode(value);
        return byteString(bytes, nulTerminated, "LLVM IR C string");
    }

    /**
     * Spells an arbitrary byte array as a typed LLVM IR byte-string constant.
     *
     * <p>The array is read during the call and is neither retained nor modified.
     *
     * @param value the exact bytes to spell
     * @return a typed constant such as {@code [2 x i8] c"\00\FF"}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String bytes(@NotNull final byte @NotNull [] value) {
        Objects.requireNonNull(value, "value");
        return byteString(value, false, "LLVM IR byte string");
    }

    /**
     * Spells an LLVM global or local identifier.
     *
     * <p>Only {@code @} and {@code %} prefixes are accepted. Empty names and U+0000 are not usable LLVM names. The
     * conservative unquoted set is letters, digits, hyphen, period and underscore, with a non-digit first character;
     * all other names are quoted and escaped as strict UTF-8 bytes.
     *
     * @param prefix {@code @} for a global or {@code %} for a local name
     * @param name the non-empty well-formed UTF-16 name
     * @return the prefixed unquoted or quoted identifier
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the prefix is invalid, the name is empty, contains U+0000 or a lone
     *         surrogate, or the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String identifier(final char prefix, @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (prefix != '@' && prefix != '%') {
            throw new IllegalArgumentException("LLVM identifier prefix must be @ or %: " + prefix);
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("LLVM identifier name must not be empty");
        }
        final int nul = name.indexOf('\0');
        if (nul >= 0) {
            throw new IllegalArgumentException("LLVM identifier name contains U+0000 at index " + nul);
        }

        boolean unquoted = !isAsciiDigit(name.charAt(0));
        for (int index = 0; unquoted && index < name.length(); index++) {
            unquoted = isUnquotedNameCharacter(name.charAt(index));
        }
        if (unquoted) {
            TextEscapes.checkedLength(name.length() + 1L, "LLVM IR identifier");
            return prefix + name;
        }

        final byte[] encoded = StrictUtf8.encode(name);
        long measured = 3;
        for (final byte value : encoded) {
            measured += escapedByteLength(value);
        }
        final int capacity = TextEscapes.checkedLength(measured, "LLVM IR identifier");
        final StringBuilder result = new StringBuilder(capacity).append(prefix).append('"');
        appendBytes(encoded, result);
        return result.append('"').toString();
    }

    /**
     * Spells the raw binary64 bits as LLVM's 16-digit hexadecimal floating constant.
     *
     * @param value the binary64 value
     * @return {@code 0x} followed by 16 upper-case hexadecimal digits
     */
    @NotNull
    @Contract(pure = true)
    public static String floatingHex(final double value) {
        return hexadecimal64(Double.doubleToRawLongBits(value));
    }

    /**
     * Spells a binary32 value in LLVM's required double-format hexadecimal representation.
     *
     * <p>Finite values, infinities and zeros are exactly widened to binary64. NaN sign and mantissa bits are moved into
     * the corresponding binary64 fields without floating-point conversion, retaining signaling and payload bits.
     *
     * @param value the binary32 value
     * @return {@code 0x} followed by 16 upper-case hexadecimal digits in LLVM float-constant form
     */
    @NotNull
    @Contract(pure = true)
    public static String floatingHex(final float value) {
        final int bits = Float.floatToRawIntBits(value);
        final int exponent = bits >>> 23 & 0xFF;
        final int mantissa = bits & 0x7FFFFF;
        final long widened;
        if (exponent == 0xFF && mantissa != 0) {
            widened = ((long) bits & 0x80000000L) << 32
                    | 0x7FFL << 52
                    | (long) mantissa << 29;
        } else {
            widened = Double.doubleToRawLongBits((double) value);
        }
        return hexadecimal64(widened);
    }

    /**
     * Encodes a Java string as an LLVM metadata string.
     *
     * @param value the well-formed UTF-16 value to encode as UTF-8
     * @return an LLVM metadata string beginning with {@code !"}
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} contains a lone surrogate or the result would exceed
     *         2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String metadataString(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        final byte[] encoded = StrictUtf8.encode(value);
        long measured = 3;
        for (final byte element : encoded) {
            measured += escapedByteLength(element);
        }
        final int capacity = TextEscapes.checkedLength(measured, "LLVM IR metadata string");
        final StringBuilder result = new StringBuilder(capacity).append("!\"");
        appendBytes(encoded, result);
        return result.append('"').toString();
    }

    /**
     * Builds one typed LLVM byte-string constant.
     *
     * @param bytes the bytes to spell
     * @param nulTerminated whether to append one zero byte
     * @param kind the output kind for limit failures
     * @return the complete typed constant
     */
    @NotNull
    private static String byteString(@NotNull final byte @NotNull [] bytes, final boolean nulTerminated,
                                     @NotNull final String kind) {
        final long elementCount = bytes.length + (nulTerminated ? 1L : 0L);
        final String prefix = '[' + Long.toString(elementCount) + " x i8] c\"";
        long measured = prefix.length() + 1L + (nulTerminated ? 3L : 0L);
        for (final byte element : bytes) {
            measured += escapedByteLength(element);
        }
        final int capacity = TextEscapes.checkedLength(measured, kind);
        final StringBuilder result = new StringBuilder(capacity).append(prefix);
        appendBytes(bytes, result);
        if (nulTerminated) {
            result.append("\\00");
        }
        return result.append('"').toString();
    }

    /**
     * Appends LLVM byte-string escapes for an array.
     *
     * @param bytes the bytes to append
     * @param out the destination builder
     */
    private static void appendBytes(@NotNull final byte @NotNull [] bytes, @NotNull final StringBuilder out) {
        for (final byte value : bytes) {
            final int unsigned = value & 0xFF;
            if (unsigned >= 0x20 && unsigned <= 0x7E && unsigned != '"' && unsigned != '\\') {
                out.append((char) unsigned);
            } else {
                out.append('\\');
                TextEscapes.appendHex(out, unsigned, 2, true);
            }
        }
    }

    /**
     * Measures one byte in LLVM byte-string syntax.
     *
     * @param value the byte to measure
     * @return one for safe printable ASCII, otherwise three
     */
    private static int escapedByteLength(final byte value) {
        final int unsigned = value & 0xFF;
        return unsigned >= 0x20 && unsigned <= 0x7E && unsigned != '"' && unsigned != '\\' ? 1 : 3;
    }

    /**
     * Spells one raw 64-bit pattern.
     *
     * @param bits the bit pattern
     * @return {@code 0x} followed by exactly 16 upper-case digits
     */
    @NotNull
    private static String hexadecimal64(final long bits) {
        final StringBuilder result = new StringBuilder(18).append("0x");
        TextEscapes.appendHex(result, bits, 16, true);
        return result.toString();
    }

    /**
     * Tests membership in the conservative LLVM unquoted-name alphabet.
     *
     * @param character the UTF-16 unit to test
     * @return whether it can appear unquoted
     */
    private static boolean isUnquotedNameCharacter(final char character) {
        return character == '-' || character == '.' || character == '_'
                || (character >= 'a' && character <= 'z')
                || (character >= 'A' && character <= 'Z')
                || isAsciiDigit(character);
    }

    /**
     * Tests whether a UTF-16 unit is an ASCII decimal digit.
     *
     * @param character the unit to test
     * @return whether it is between {@code 0} and {@code 9}
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }
}
