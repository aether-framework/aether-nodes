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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * Computes a lossless content digest over UTF-16 code units.
 *
 * <p>Every {@code char} contributes its high byte followed by its low byte. This distinguishes unpaired surrogates from
 * replacement characters, unlike charset encoders that replace malformed UTF-16. The scan checks cancellation once per
 * 32,768 code units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextDigest {

    /**
     * Code units processed per cancellation check and digest update.
     */
    private static final int CHUNK_CHARS = 32_768;

    /**
     * Prevents construction of the stateless digest utility.
     */
    private TextDigest() {
    }

    /**
     * Digests decoded source text without cancellation.
     *
     * @param text decoded source text
     * @return SHA-256 over big-endian UTF-16 code units
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static Digest of(@NotNull final SourceText text) {
        return of(text, Cancellation.NONE);
    }

    /**
     * Digests decoded source text with bounded cancellation polling.
     *
     * @param text decoded source text
     * @param cancellation token checked once per chunk
     * @return SHA-256 over big-endian UTF-16 code units
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static Digest of(@NotNull final SourceText text, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        return of(text.asString(), cancellation);
    }

    /**
     * Digests an arbitrary immutable character sequence without cancellation.
     *
     * @param text character sequence
     * @return SHA-256 over big-endian UTF-16 code units
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static Digest of(@NotNull final CharSequence text) {
        return of(text, Cancellation.NONE);
    }

    /**
     * Digests an arbitrary character sequence with bounded cancellation polling.
     *
     * @param text character sequence that remains unchanged during the call
     * @param cancellation token checked once per chunk
     * @return SHA-256 over big-endian UTF-16 code units
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static Digest of(@NotNull final CharSequence text, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        final MessageDigest digest = sha256();
        final byte[] bytes = new byte[CHUNK_CHARS * 2];
        int offset = 0;
        while (offset < text.length()) {
            cancellation.checkCancelled();
            final int count = Math.min(CHUNK_CHARS, text.length() - offset);
            for (int index = 0; index < count; index++) {
                final char value = text.charAt(offset + index);
                bytes[index * 2] = (byte) (value >>> 8);
                bytes[index * 2 + 1] = (byte) value;
            }
            digest.update(bytes, 0, count * 2);
            offset += count;
        }
        cancellation.checkCancelled();
        return Digest.fromBytes(digest.digest());
    }

    /**
     * Creates the SHA-256 algorithm required by Java SE.
     *
     * @return fresh digest engine
     * @throws IllegalStateException if the runtime lacks SHA-256
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("the Java runtime does not provide SHA-256", exception);
        }
    }
}
