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

package de.splatgames.aether.nodes.driver.cache;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Writes an injective, domain-separated byte stream and finishes it as a deterministic action key.
 *
 * <p>Each record has an explicit tag and every text value has an unsigned LEB128 byte length. Text uses
 * WTF-8, preserving
 * lone UTF-16 surrogates instead of replacing them. The independent SARIF fingerprint encoder in
 * {@code de.splatgames.aether.nodes.driver.report.SarifFingerprint} repeats the WTF-8 byte layout; change both
 * copies together. Sorted maps are copied and ordered by natural
 * {@link String#compareTo(String)} order regardless of their own comparator. Explanatory field names and text values
 * are quoted and escaped. The binary stream defines the key.
 *
 * <p>A writer is mutable, single-use, and confined to one thread. {@link #finish()} is terminal: later
 * writes and another
 * finish fail, while {@link #describe()} remains available. Work is linear in the text and map entries supplied.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=computeActionKey :
 * final KeyWriter key = KeyWriter.start("example/compile/v1")
 *         .put("unit", UnitId.parse("src:main.calc").toWire())
 *         .put("source", Digest.of(bytes));
 * options.writeTracked(key);
 * return key.finish().digest().toHex();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeyWriter {

    /**
     * Domain record tag.
     */
    private static final byte DOMAIN_TAG = 0x01;

    /**
     * String record tag.
     */
    private static final byte STRING_TAG = 0x02;

    /**
     * Long record tag.
     */
    private static final byte LONG_TAG = 0x03;

    /**
     * Digest record tag.
     */
    private static final byte DIGEST_TAG = 0x04;

    /**
     * Sorted-map record tag.
     */
    private static final byte SORTED_MAP_TAG = 0x05;

    /**
     * Accumulates the canonical bytes directly into SHA-256.
     */
    @NotNull
    private final MessageDigest digest;

    /**
     * Retains escaped explanatory lines in write order.
     */
    @NotNull
    private final List<String> description;

    /**
     * Marks that the digest has been consumed.
     */
    private boolean finished;

    /**
     * Creates a started writer around one digest engine.
     *
     * @param digest fresh SHA-256 engine
     * @param domain non-empty action-key domain
     */
    private KeyWriter(@NotNull final MessageDigest digest, @NotNull final String domain) {
        this.digest = digest;
        this.description = new ArrayList<>();
        this.digest.update(DOMAIN_TAG);
        this.writeText(domain);
        this.description.add("domain = " + quote(domain));
    }

    /**
     * Starts a writer with a versioned, application-defined domain.
     *
     * <p>Callers should change the domain whenever the meaning of any field changes. The returned writer belongs to the
     * current thread and has not been finished.
     *
     * @param domain non-empty action-key domain
     * @return a new started writer
     * @throws NullPointerException if {@code domain} is {@code null}
     * @throws IllegalArgumentException if {@code domain} is empty
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static KeyWriter start(@NotNull final String domain) {
        Objects.requireNonNull(domain, "domain");
        if (domain.isEmpty()) {
            throw new IllegalArgumentException("action-key domain must not be empty");
        }
        return new KeyWriter(newSha256(), domain);
    }

    /**
     * Writes a named text field.
     *
     * @param field non-empty field name
     * @param value text value, encoded losslessly as WTF-8
     * @return this writer
     * @throws NullPointerException if {@code field} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code field} is empty
     * @throws IllegalStateException if the writer has been finished
     */
    @NotNull
    @Contract("_, _ -> this")
    public KeyWriter put(@NotNull final String field, @NotNull final String value) {
        this.ensureOpen();
        requireField(field);
        Objects.requireNonNull(value, "value");
        this.digest.update(STRING_TAG);
        this.writeText(field);
        this.writeText(value);
        this.description.add(quote(field) + " = " + quote(value));
        return this;
    }

    /**
     * Writes a named signed 64-bit integer in big-endian two's-complement form.
     *
     * @param field non-empty field name
     * @param value integer value
     * @return this writer
     * @throws NullPointerException if {@code field} is {@code null}
     * @throws IllegalArgumentException if {@code field} is empty
     * @throws IllegalStateException if the writer has been finished
     */
    @NotNull
    @Contract("_, _ -> this")
    public KeyWriter put(@NotNull final String field, final long value) {
        this.ensureOpen();
        requireField(field);
        this.digest.update(LONG_TAG);
        this.writeText(field);
        for (int shift = 56; shift >= 0; shift -= 8) {
            this.digest.update((byte) (value >>> shift));
        }
        this.description.add(quote(field) + " = " + value);
        return this;
    }

    /**
     * Writes a named 32-byte digest.
     *
     * @param field non-empty field name
     * @param value digest value
     * @return this writer
     * @throws NullPointerException if {@code field} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code field} is empty
     * @throws IllegalStateException if the writer has been finished
     */
    @NotNull
    @Contract("_, _ -> this")
    public KeyWriter put(@NotNull final String field, @NotNull final Digest value) {
        this.ensureOpen();
        requireField(field);
        Objects.requireNonNull(value, "value");
        this.digest.update(DIGEST_TAG);
        this.writeText(field);
        this.digest.update(value.toBytes());
        this.description.add(quote(field) + " = " + value);
        return this;
    }

    /**
     * Writes a named text map in natural key order.
     *
     * <p>The map is copied before encoding. Its comparator does not affect output order. Null keys and
     * values are rejected.
     * The parameter type prevents unordered maps from being passed without an invalid raw cast.
     *
     * @param field non-empty field name
     * @param values sorted map whose entries are canonicalized by natural key order
     * @return this writer
     * @throws NullPointerException if {@code field}, {@code values}, a key, or a value is {@code null}
     * @throws IllegalArgumentException if {@code field} is empty
     * @throws IllegalStateException if the writer has been finished
     */
    @NotNull
    @Contract("_, _ -> this")
    public KeyWriter putSorted(@NotNull final String field,
            @NotNull final SortedMap<String, String> values) {
        this.ensureOpen();
        requireField(field);
        Objects.requireNonNull(values, "values");
        final SortedMap<String, String> canonical = new TreeMap<>();
        for (final Map.Entry<String, String> entry : values.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "values key");
            final String value = Objects.requireNonNull(entry.getValue(), "values value");
            canonical.put(key, value);
        }
        this.digest.update(SORTED_MAP_TAG);
        this.writeText(field);
        this.writeVarint(canonical.size());
        if (canonical.isEmpty()) {
            this.description.add(quote(field) + " = {}");
        } else {
            for (final Map.Entry<String, String> entry : canonical.entrySet()) {
                this.writeText(entry.getKey());
                this.writeText(entry.getValue());
                this.description.add(quote(field) + '[' + quote(entry.getKey()) + "] = " + quote(entry.getValue()));
            }
        }
        return this;
    }

    /**
     * Consumes the accumulated SHA-256 state and returns the action key.
     *
     * @return the deterministic key of every written record
     * @throws IllegalStateException if the writer has already been finished
     */
    @NotNull
    public ActionKey finish() {
        this.ensureOpen();
        this.finished = true;
        return new ActionKey(Digest.fromBytes(this.digest.digest()));
    }

    /**
     * Returns an immutable snapshot of escaped explanatory records in write order.
     *
     * <p>Field names and text values are quoted, so each record stays one line and remains unambiguous.
     *
     * <p>The description remains available after {@link #finish()}. It is not a reversible form and does
     * not participate
     * in the action key.
     *
     * @return immutable record-description lines
     */
    @NotNull
    public @Unmodifiable List<String> describe() {
        return List.copyOf(this.description);
    }

    /**
     * Encodes a non-negative integer as unsigned LEB128 for byte-format tests and internal writes.
     *
     * @param value non-negative integer
     * @return a new array containing the shortest unsigned LEB128 encoding
     * @throws IllegalArgumentException if {@code value} is negative
     */
    static byte @NotNull [] encodeVarint(final int value) {
        if (value < 0) {
            throw new IllegalArgumentException("varint value must be non-negative: " + value);
        }
        final byte[] bytes = new byte[5];
        int remaining = value;
        int length = 0;
        do {
            int next = remaining & 0x7f;
            remaining >>>= 7;
            if (remaining != 0) {
                next |= 0x80;
            }
            bytes[length++] = (byte) next;
        } while (remaining != 0);
        return Arrays.copyOf(bytes, length);
    }

    /**
     * Rejects a write after the digest state has been consumed.
     *
     * @throws IllegalStateException if this writer has been finished
     */
    private void ensureOpen() {
        if (this.finished) {
            throw new IllegalStateException("action-key writer has already been finished");
        }
    }

    /**
     * Writes the canonical text length and WTF-8 bytes.
     *
     * @param value text to encode
     * @throws IllegalArgumentException if its encoded byte count exceeds the supported integer range
     */
    private void writeText(@NotNull final String value) {
        long byteCount = 0L;
        for (int offset = 0; offset < value.length(); ) {
            final int codePoint = value.codePointAt(offset);
            byteCount += encodedLength(codePoint);
            if (byteCount > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("text is too large to encode in an action key");
            }
            offset += Character.charCount(codePoint);
        }
        this.writeVarint((int) byteCount);
        for (int offset = 0; offset < value.length(); ) {
            final int codePoint = value.codePointAt(offset);
            this.writeCodePoint(codePoint);
            offset += Character.charCount(codePoint);
        }
    }

    /**
     * Writes one unsigned LEB128 integer.
     *
     * @param value non-negative value
     */
    private void writeVarint(final int value) {
        this.digest.update(encodeVarint(value));
    }

    /**
     * Writes one Unicode scalar or lone surrogate with the UTF-8 bit layout for its numeric value.
     *
     * @param codePoint code point or lone surrogate value
     */
    private void writeCodePoint(final int codePoint) {
        if (codePoint <= 0x7f) {
            this.digest.update((byte) codePoint);
        } else if (codePoint <= 0x7ff) {
            this.digest.update((byte) (0xc0 | codePoint >>> 6));
            this.digest.update((byte) (0x80 | codePoint & 0x3f));
        } else if (codePoint <= 0xffff) {
            this.digest.update((byte) (0xe0 | codePoint >>> 12));
            this.digest.update((byte) (0x80 | codePoint >>> 6 & 0x3f));
            this.digest.update((byte) (0x80 | codePoint & 0x3f));
        } else {
            this.digest.update((byte) (0xf0 | codePoint >>> 18));
            this.digest.update((byte) (0x80 | codePoint >>> 12 & 0x3f));
            this.digest.update((byte) (0x80 | codePoint >>> 6 & 0x3f));
            this.digest.update((byte) (0x80 | codePoint & 0x3f));
        }
    }

    /**
     * Returns the WTF-8 byte count for one code point or lone surrogate.
     *
     * @param codePoint code point or lone surrogate value
     * @return one through four bytes
     */
    private static int encodedLength(final int codePoint) {
        if (codePoint <= 0x7f) {
            return 1;
        }
        if (codePoint <= 0x7ff) {
            return 2;
        }
        return codePoint <= 0xffff ? 3 : 4;
    }

    /**
     * Rejects an absent or empty field name.
     *
     * @param field candidate field name
     * @throws NullPointerException if {@code field} is {@code null}
     * @throws IllegalArgumentException if {@code field} is empty
     */
    private static void requireField(@NotNull final String field) {
        Objects.requireNonNull(field, "field");
        if (field.isEmpty()) {
            throw new IllegalArgumentException("action-key field must not be empty");
        }
    }

    /**
     * Escapes text into an unambiguous single-line description literal.
     *
     * @param value text to quote
     * @return quoted and escaped text
     */
    @NotNull
    private static String quote(@NotNull final String value) {
        final StringBuilder result = new StringBuilder(value.length() + 2).append('"');
        for (int offset = 0; offset < value.length(); ) {
            final int codePoint = value.codePointAt(offset);
            switch (codePoint) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (needsUnicodeEscape(codePoint)) {
                        appendUnicodeEscape(result, codePoint);
                    } else {
                        result.appendCodePoint(codePoint);
                    }
                }
            }
            offset += Character.charCount(codePoint);
        }
        return result.append('"').toString();
    }

    /**
     * Identifies invisible, line-breaking, control, and lone-surrogate code points.
     *
     * @param codePoint code point or lone surrogate value
     * @return whether a description must use a Unicode escape
     */
    private static boolean needsUnicodeEscape(final int codePoint) {
        return codePoint < 0x20
                || codePoint >= 0x7f && codePoint <= 0x9f
                || codePoint >= 0x200b && codePoint <= 0x200f
                || codePoint == 0x2028 || codePoint == 0x2029
                || codePoint >= 0x202a && codePoint <= 0x202e
                || codePoint >= 0x2060 && codePoint <= 0x2069
                || codePoint >= 0xd800 && codePoint <= 0xdfff
                || codePoint == 0xfeff;
    }

    /**
     * Appends an upper-case, at-least-four-digit braced Unicode escape.
     *
     * @param target destination description
     * @param codePoint escaped numeric value
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder target, final int codePoint) {
        final String hex = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        target.append("\\u{");
        target.append("0".repeat(Math.max(0, 4 - hex.length())));
        target.append(hex).append('}');
    }

    /**
     * Creates the algorithm required by every Java SE implementation.
     *
     * @return a fresh SHA-256 digest engine
     * @throws IllegalStateException if the Java runtime violates the required-algorithm contract
     */
    @NotNull
    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            // SHA-256 is a mandatory MessageDigest algorithm in every conforming Java SE implementation.
            throw new IllegalStateException(
                    "the Java runtime does not provide the required SHA-256 algorithm", exception);
        }
    }
}
