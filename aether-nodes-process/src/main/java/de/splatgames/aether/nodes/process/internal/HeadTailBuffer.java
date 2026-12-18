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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * Retains a bounded prefix and suffix while counting every byte appended between them.
 *
 * <p>The prefix grows geometrically up to its configured limit. The suffix is a ring containing only bytes after the
 * retained prefix, so the two snapshots never overlap. All operations synchronize on the instance; values returned from
 * {@link #snapshot()} are fresh arrays and are safe to use without locking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HeadTailBuffer {

    /**
     * Maximum initial prefix allocation, enlarged geometrically as needed.
     */
    private static final int INITIAL_HEAD_CAPACITY = 8_192;

    /**
     * Maximum number of leading bytes retained.
     */
    private final int headLimit;

    /**
     * Maximum number of trailing bytes retained after the prefix.
     */
    private final int tailLimit;

    /**
     * Growing leading-byte store.
     */
    private byte @NotNull [] head;

    /**
     * Number of used leading-byte slots.
     */
    private int headLength;

    /**
     * Lazily allocated suffix ring.
     */
    private byte @NotNull [] tail;

    /**
     * Next suffix-ring position to overwrite.
     */
    private int tailWrite;

    /**
     * Number of valid suffix-ring bytes.
     */
    private int tailLength;

    /**
     * Complete appended byte count.
     */
    private long total;

    /**
     * Whether capture has been detached and no further appends are accepted.
     */
    private boolean frozen;

    /**
     * Creates a bounded empty capture buffer.
     *
     * @param headBytes maximum leading-byte count
     * @param tailBytes maximum trailing-byte count after the prefix
     * @throws IllegalArgumentException if either limit is negative
     */
    public HeadTailBuffer(final int headBytes, final int tailBytes) {
        if (headBytes < 0) {
            throw new IllegalArgumentException("headBytes must not be negative: " + headBytes);
        }
        if (tailBytes < 0) {
            throw new IllegalArgumentException("tailBytes must not be negative: " + tailBytes);
        }
        this.headLimit = headBytes;
        this.tailLimit = tailBytes;
        this.head = new byte[0];
        this.tail = new byte[0];
    }

    /**
     * Appends a byte range unless capture has been frozen.
     *
     * @param chunk the source bytes
     * @param offset the first source index
     * @param length the number of bytes to append
     * @throws NullPointerException if {@code chunk} is {@code null}
     * @throws IndexOutOfBoundsException if the range lies outside {@code chunk}
     */
    public synchronized void append(@NotNull final byte @NotNull [] chunk,
            final int offset,
            final int length) {
        Objects.requireNonNull(chunk, "chunk");
        Objects.checkFromIndexSize(offset, length, chunk.length);
        if (this.frozen || length == 0) {
            return;
        }
        this.total = Math.addExact(this.total, length);
        int source = offset;
        int remaining = length;
        final int headSpace = this.headLimit - this.headLength;
        if (headSpace > 0) {
            final int copied = Math.min(headSpace, remaining);
            this.ensureHeadCapacity(this.headLength + copied);
            System.arraycopy(chunk, source, this.head, this.headLength, copied);
            this.headLength += copied;
            source += copied;
            remaining -= copied;
        }
        if (remaining > 0 && this.tailLimit > 0) {
            this.appendTail(chunk, source, remaining);
        }
    }

    /**
     * Returns the complete number of accepted bytes.
     *
     * @return the count including bytes no longer retained
     */
    public synchronized long total() {
        return this.total;
    }

    /**
     * Prevents subsequent appends while retaining the current snapshot.
     */
    public synchronized void freeze() {
        this.frozen = true;
    }

    /**
     * Reports whether later appends are ignored.
     *
     * @return {@code true} after {@link #freeze()}
     */
    public synchronized boolean isFrozen() {
        return this.frozen;
    }

    /**
     * Copies the retained prefix and chronological suffix.
     *
     * @return a snapshot with fresh arrays
     */
    @NotNull
    public synchronized Snapshot snapshot() {
        final byte[] headCopy = Arrays.copyOf(this.head, this.headLength);
        final byte[] tailCopy = new byte[this.tailLength];
        if (this.tailLength > 0) {
            final int start = this.tailLength == this.tailLimit ? this.tailWrite : 0;
            final int first = Math.min(this.tailLength, this.tailLimit - start);
            System.arraycopy(this.tail, start, tailCopy, 0, first);
            if (first < this.tailLength) {
                System.arraycopy(this.tail, 0, tailCopy, first, this.tailLength - first);
            }
        }
        return new Snapshot(headCopy, tailCopy, this.total);
    }

    /**
     * Enlarges the prefix store without allocating the configured maximum up front.
     *
     * @param required the used length after the next copy
     */
    private void ensureHeadCapacity(final int required) {
        if (required <= this.head.length) {
            return;
        }
        int capacity = Math.max(1, Math.min(this.headLimit, INITIAL_HEAD_CAPACITY));
        if (this.head.length > 0) {
            capacity = this.head.length;
        }
        while (capacity < required) {
            final long doubled = (long) capacity * 2L;
            capacity = (int) Math.min(this.headLimit, Math.max(doubled, required));
        }
        this.head = Arrays.copyOf(this.head, capacity);
    }

    /**
     * Writes the remaining range into the suffix ring, keeping only its latest bytes.
     *
     * @param chunk the source bytes
     * @param offset the first remaining index
     * @param length the remaining byte count
     */
    private void appendTail(@NotNull final byte @NotNull [] chunk,
            final int offset,
            final int length) {
        if (this.tail.length == 0) {
            this.tail = new byte[this.tailLimit];
        }
        if (length >= this.tailLimit) {
            System.arraycopy(chunk, offset + length - this.tailLimit, this.tail, 0, this.tailLimit);
            this.tailLength = this.tailLimit;
            this.tailWrite = 0;
            return;
        }
        final int first = Math.min(length, this.tailLimit - this.tailWrite);
        System.arraycopy(chunk, offset, this.tail, this.tailWrite, first);
        if (first < length) {
            System.arraycopy(chunk, offset + first, this.tail, 0, length - first);
        }
        this.tailWrite = (this.tailWrite + length) % this.tailLimit;
        this.tailLength = Math.min(this.tailLimit, this.tailLength + length);
    }

    /**
     * Holds one immutable-by-convention copy of a head-and-tail capture.
     *
     * @param head fresh leading bytes
     * @param tail fresh chronological trailing bytes that do not overlap {@code head}
     * @param total complete accepted byte count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Snapshot(byte @NotNull [] head, byte @NotNull [] tail, long total) {

        /**
         * Validates snapshot components produced by the enclosing buffer.
         *
         * @throws NullPointerException if an array is {@code null}
         * @throws IllegalArgumentException if {@code total} is negative or smaller than the retained byte count
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Snapshot {
            Objects.requireNonNull(head, "head");
            Objects.requireNonNull(tail, "tail");
            if (total < 0 || total < (long) head.length + tail.length) {
                throw new IllegalArgumentException("total is smaller than retained bytes: " + total);
            }
        }
    }
}
