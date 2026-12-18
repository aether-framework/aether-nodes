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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * Stores one SHA-256 digest as four unsigned-order 64-bit words.
 *
 * <p>Each word contains eight consecutive digest bytes in big-endian order. Values are immutable and thread-safe.
 * Natural ordering is unsigned lexicographic byte order and therefore matches ordering by {@link #toHex()}.
 *
 * @param w0 bytes 0 through 7 as a big-endian word
 * @param w1 bytes 8 through 15 as a big-endian word
 * @param w2 bytes 16 through 23 as a big-endian word
 * @param w3 bytes 24 through 31 as a big-endian word
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Digest(long w0, long w1, long w2, long w3) implements Comparable<Digest> {

    /**
     * Size of a SHA-256 digest in bytes.
     */
    private static final int BYTE_COUNT = 32;

    /**
     * Size of each file hashing chunk.
     */
    private static final int FILE_BUFFER_SIZE = 65_536;

    /**
     * Lower-case hexadecimal digits used by the canonical text form.
     */
    @NotNull
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /**
     * Computes the SHA-256 digest of an in-memory byte sequence.
     *
     * @param bytes bytes to hash without modifying them
     * @return the SHA-256 digest
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Digest of(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return fromBytes(newSha256().digest(bytes));
    }

    /**
     * Decodes exactly 32 SHA-256 bytes in big-endian word order.
     *
     * @param sha256 canonical digest bytes
     * @return the decoded digest
     * @throws NullPointerException if {@code sha256} is {@code null}
     * @throws IllegalArgumentException if {@code sha256} does not contain exactly 32 bytes
     */
    @NotNull
    public static Digest fromBytes(@NotNull final byte @NotNull [] sha256) {
        Objects.requireNonNull(sha256, "sha256");
        if (sha256.length != BYTE_COUNT) {
            throw new IllegalArgumentException(
                    "SHA-256 digest must contain exactly 32 bytes, found " + sha256.length);
        }
        return new Digest(
                readWord(sha256, 0),
                readWord(sha256, 8),
                readWord(sha256, 16),
                readWord(sha256, 24));
    }

    /**
     * Streams a file through SHA-256 without cancellation.
     *
     * <p>Symbolic links are followed according to {@link Files#newInputStream(Path, java.nio.file.OpenOption...)}.
     *
     * @param file file to hash
     * @return the file-content digest
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IOException if the file cannot be read
     */
    @Blocking
    @NotNull
    public static Digest ofFile(@NotNull final Path file) throws IOException {
        return ofFile(file, Cancellation.NONE);
    }

    /**
     * Streams a file through SHA-256 while polling cancellation before every 64 KiB chunk.
     *
     * <p>Symbolic links are followed according to {@link Files#newInputStream(Path, java.nio.file.OpenOption...)}.
     * Cancellation propagates as {@link de.splatgames.aether.nodes.control.CancelledException}.
     *
     * @param file file to hash
     * @param cancellation cancellation token checked before each read
     * @return the file-content digest
     * @throws NullPointerException if {@code file} or {@code cancellation} is {@code null}
     * @throws IOException if the file cannot be read
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public static Digest ofFile(@NotNull final Path file, @NotNull final Cancellation cancellation) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(cancellation, "cancellation");
        final MessageDigest digest = newSha256();
        final byte[] buffer = new byte[FILE_BUFFER_SIZE];
        try (InputStream input = Files.newInputStream(file)) {
            while (true) {
                cancellation.checkCancelled();
                final int read = input.read(buffer);
                if (read < 0) {
                    break;
                }
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return fromBytes(digest.digest());
    }

    /**
     * Parses the canonical 64-character lower-case hexadecimal representation.
     *
     * @param hex canonical lower-case hexadecimal text
     * @return the decoded digest
     * @throws NullPointerException if {@code hex} is {@code null}
     * @throws IllegalArgumentException if the length is not 64 or a character is outside {@code 0-9a-f}
     */
    @NotNull
    public static Digest parseHex(@NotNull final String hex) {
        Objects.requireNonNull(hex, "hex");
        if (hex.length() != BYTE_COUNT * 2) {
            throw new IllegalArgumentException(
                    "SHA-256 hexadecimal text must contain exactly 64 characters, found " + hex.length());
        }
        final byte[] bytes = new byte[BYTE_COUNT];
        for (int index = 0; index < bytes.length; index++) {
            final int high = hexDigit(hex.charAt(index * 2));
            final int low = hexDigit(hex.charAt(index * 2 + 1));
            if (high < 0 || low < 0) {
                throw new IllegalArgumentException(
                        "SHA-256 hexadecimal text contains a non-lower-case-hex character at index "
                                + (high < 0 ? index * 2 : index * 2 + 1));
            }
            bytes[index] = (byte) (high << 4 | low);
        }
        return fromBytes(bytes);
    }

    /**
     * Encodes the digest as canonical lower-case hexadecimal text.
     *
     * @return exactly 64 characters from {@code 0-9a-f}
     */
    @NotNull
    public String toHex() {
        final byte[] bytes = this.toBytes();
        final char[] text = new char[bytes.length * 2];
        for (int index = 0; index < bytes.length; index++) {
            final int value = Byte.toUnsignedInt(bytes[index]);
            text[index * 2] = HEX[value >>> 4];
            text[index * 2 + 1] = HEX[value & 0x0f];
        }
        return new String(text);
    }

    /**
     * Encodes the four words as a fresh 32-byte big-endian array.
     *
     * @return a new mutable array containing the canonical digest bytes
     */
    public byte @NotNull [] toBytes() {
        final byte[] bytes = new byte[BYTE_COUNT];
        writeWord(bytes, 0, this.w0);
        writeWord(bytes, 8, this.w1);
        writeWord(bytes, 16, this.w2);
        writeWord(bytes, 24, this.w3);
        return bytes;
    }

    /**
     * Compares digests as unsigned 256-bit values in canonical byte order.
     *
     * @param other digest to compare with
     * @return a negative integer, zero, or a positive integer as this digest sorts before, with, or after the other
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final Digest other) {
        Objects.requireNonNull(other, "other");
        final int first = Long.compareUnsigned(this.w0, other.w0);
        if (first != 0) {
            return first;
        }
        final int second = Long.compareUnsigned(this.w1, other.w1);
        if (second != 0) {
            return second;
        }
        final int third = Long.compareUnsigned(this.w2, other.w2);
        return third != 0 ? third : Long.compareUnsigned(this.w3, other.w3);
    }

    /**
     * Returns an algorithm-qualified canonical representation.
     *
     * @return {@code sha256:} followed by {@link #toHex()}
     */
    @NotNull
    @Override
    public String toString() {
        return "sha256:" + this.toHex();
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

    /**
     * Reads one big-endian word from a validated digest array.
     *
     * @param bytes digest bytes
     * @param offset first byte of the word
     * @return decoded word
     */
    private static long readWord(@NotNull final byte[] bytes, final int offset) {
        long word = 0L;
        for (int index = 0; index < Long.BYTES; index++) {
            word = word << 8 | Byte.toUnsignedLong(bytes[offset + index]);
        }
        return word;
    }

    /**
     * Writes one word in big-endian order.
     *
     * @param bytes destination digest array
     * @param offset first destination byte
     * @param word word to encode
     */
    private static void writeWord(@NotNull final byte[] bytes, final int offset, final long word) {
        for (int index = 0; index < Long.BYTES; index++) {
            bytes[offset + index] = (byte) (word >>> (Long.BYTES - 1 - index) * Byte.SIZE);
        }
    }

    /**
     * Decodes one lower-case hexadecimal digit.
     *
     * @param character candidate digit
     * @return value from 0 through 15, or {@code -1} when invalid
     */
    private static int hexDigit(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'f') {
            return character - 'a' + 10;
        }
        return -1;
    }
}
