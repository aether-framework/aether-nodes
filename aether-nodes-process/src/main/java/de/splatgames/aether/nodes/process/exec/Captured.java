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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Holds a stream's bounded leading and trailing bytes together with its complete byte count.
 *
 * <p>The leading range is the first configured bytes. The trailing range is the last configured bytes after that range,
 * so the two never overlap. Array accessors return copies. Text decoding preserves a multibyte character split across
 * adjacent head and tail when no bytes were omitted; when truncated, each retained range is decoded independently
 * around
 * a stable omission marker. Malformed input is replaced according to {@link String#String(byte[], Charset)}.
 * Instances deliberately retain identity equality and are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapturePolicy
 */
public final class Captured {

    /**
     * Shared empty capture for streams that produced no readable bytes.
     */
    @NotNull
    static final Captured EMPTY = new Captured(new byte[0], new byte[0], 0L);

    /**
     * Fresh leading bytes owned exclusively by the value.
     */
    private final byte @NotNull [] head;

    /**
     * Fresh trailing bytes owned exclusively by the value.
     */
    private final byte @NotNull [] tail;

    /**
     * Complete stream byte count.
     */
    private final long totalBytes;

    /**
     * Takes ownership of fresh non-overlapping capture arrays.
     *
     * @param head fresh leading bytes
     * @param tail fresh trailing bytes
     * @param totalBytes complete byte count
     * @throws NullPointerException if an array is {@code null}
     * @throws IllegalArgumentException if the total is negative or smaller than the retained count
     */
    Captured(@NotNull final byte @NotNull [] head,
            @NotNull final byte @NotNull [] tail,
            final long totalBytes) {
        this.head = Objects.requireNonNull(head, "head");
        this.tail = Objects.requireNonNull(tail, "tail");
        if (totalBytes < 0 || totalBytes < (long) head.length + tail.length) {
            throw new IllegalArgumentException("totalBytes is smaller than retained bytes: " + totalBytes);
        }
        this.totalBytes = totalBytes;
    }

    /**
     * Returns a defensive copy of the leading retained range.
     *
     * @return fresh leading bytes
     */
    public byte @NotNull [] head() {
        return this.head.clone();
    }

    /**
     * Returns a defensive copy of the trailing retained range.
     *
     * @return fresh trailing bytes that do not overlap {@link #head()}
     */
    public byte @NotNull [] tail() {
        return this.tail.clone();
    }

    /**
     * Returns the complete number of observed stream bytes.
     *
     * @return the count including omitted bytes
     */
    public long totalBytes() {
        return this.totalBytes;
    }

    /**
     * Reports whether bytes lie between the retained head and tail.
     *
     * @return {@code true} when the total exceeds both retained ranges
     */
    public boolean truncated() {
        return this.totalBytes > (long) this.head.length + this.tail.length;
    }

    /**
     * Decodes retained bytes with a stable marker for an omitted middle range.
     *
     * @param charset charset used explicitly for every byte-to-text conversion
     * @return decoded complete text or head, omission marker, and tail
     * @throws NullPointerException if {@code charset} is {@code null}
     */
    @NotNull
    public String text(@NotNull final Charset charset) {
        Objects.requireNonNull(charset, "charset");
        if (!this.truncated()) {
            final byte[] complete = new byte[Math.addExact(this.head.length, this.tail.length)];
            System.arraycopy(this.head, 0, complete, 0, this.head.length);
            System.arraycopy(this.tail, 0, complete, this.head.length, this.tail.length);
            return new String(complete, charset);
        }
        final long omitted = this.totalBytes - this.head.length - this.tail.length;
        return new String(this.head, charset)
                + "\n... [" + omitted + " bytes omitted] ...\n"
                + new String(this.tail, charset);
    }

    /**
     * Decodes retained bytes as UTF-8.
     *
     * @return {@link #text(Charset)} using {@link StandardCharsets#UTF_8}
     */
    @NotNull
    public String utf8() {
        return this.text(StandardCharsets.UTF_8);
    }

    /**
     * Returns a bounded metadata description without output contents.
     *
     * @return total, retained lengths, and truncation state
     */
    @NotNull
    @Override
    public String toString() {
        return "Captured[total=" + this.totalBytes + ", head=" + this.head.length + ", tail=" + this.tail.length
                + ", truncated=" + this.truncated() + ']';
    }
}
