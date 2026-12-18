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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Bounds memory and scanning work performed while receiving framed messages.
 *
 * <p>The message bound counts content-length body bytes or newline-delimited line bytes without the terminator. Header
 * line and count bounds apply only to {@link Framing#CONTENT_LENGTH}; a terminating empty line is not counted.
 * Instances
 * are immutable and thread-safe, and every {@code with} operation returns an independent value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StreamTransport
 */
public final class TransportLimits {

    /**
     * Default maximum payload size, 64 MiB.
     */
    public static final int DEFAULT_MAX_MESSAGE_BYTES = 67_108_864;

    /**
     * Default maximum content length of one header line, excluding its terminator.
     */
    public static final int DEFAULT_MAX_HEADER_LINE_BYTES = 8_192;

    /**
     * Default maximum number of non-empty header lines in one frame.
     */
    public static final int DEFAULT_MAX_HEADERS = 32;

    /**
     * Largest accepted header-line bound.
     */
    private static final int MAX_HEADER_LINE_BYTES = 1_048_576;

    /**
     * Largest accepted header-count bound.
     */
    private static final int MAX_HEADERS = 1_024;

    /**
     * Shared immutable default value.
     */
    @NotNull
    private static final TransportLimits DEFAULTS = new TransportLimits(
            DEFAULT_MAX_MESSAGE_BYTES,
            DEFAULT_MAX_HEADER_LINE_BYTES,
            DEFAULT_MAX_HEADERS);

    /**
     * Maximum accepted payload bytes.
     */
    private final int maxMessageBytes;

    /**
     * Maximum content bytes in one header line.
     */
    private final int maxHeaderLineBytes;

    /**
     * Maximum non-empty header lines in one frame.
     */
    private final int maxHeaders;

    /**
     * Stores three already validated positive bounds.
     *
     * @param maxMessageBytes the payload bound
     * @param maxHeaderLineBytes the header-line bound
     * @param maxHeaders the header-count bound
     */
    private TransportLimits(final int maxMessageBytes,
            final int maxHeaderLineBytes,
            final int maxHeaders) {
        this.maxMessageBytes = maxMessageBytes;
        this.maxHeaderLineBytes = maxHeaderLineBytes;
        this.maxHeaders = maxHeaders;
    }

    /**
     * Returns the shared default limits.
     *
     * @return a shared immutable value with a 64 MiB payload bound, 8,192-byte lines, and 32 headers
     */
    @NotNull
    @Contract(pure = true)
    public static TransportLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Copies these limits with a different payload bound.
     *
     * @param bytes the maximum body or line bytes from 1 through {@link Integer#MAX_VALUE}
     * @return a new immutable limits value
     * @throws IllegalArgumentException if {@code bytes} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TransportLimits withMaxMessageBytes(
            @Range(from = 1, to = Integer.MAX_VALUE) final int bytes) {
        requireRange("maxMessageBytes", bytes, 1, Integer.MAX_VALUE);
        return new TransportLimits(bytes, this.maxHeaderLineBytes, this.maxHeaders);
    }

    /**
     * Copies these limits with a different content-length header-line bound.
     *
     * @param bytes the maximum line content bytes from 32 through 1,048,576
     * @return a new immutable limits value
     * @throws IllegalArgumentException if {@code bytes} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TransportLimits withMaxHeaderLineBytes(
            @Range(from = 32, to = MAX_HEADER_LINE_BYTES) final int bytes) {
        requireRange("maxHeaderLineBytes", bytes, 32, MAX_HEADER_LINE_BYTES);
        return new TransportLimits(this.maxMessageBytes, bytes, this.maxHeaders);
    }

    /**
     * Copies these limits with a different content-length header-count bound.
     *
     * @param headers the maximum number of non-empty header lines from 1 through 1,024
     * @return a new immutable limits value
     * @throws IllegalArgumentException if {@code headers} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public TransportLimits withMaxHeaders(@Range(from = 1, to = MAX_HEADERS) final int headers) {
        requireRange("maxHeaders", headers, 1, MAX_HEADERS);
        return new TransportLimits(this.maxMessageBytes, this.maxHeaderLineBytes, headers);
    }

    /**
     * Returns the maximum accepted body or line size.
     *
     * @return the positive payload bound in bytes
     */
    @Contract(pure = true)
    public int maxMessageBytes() {
        return this.maxMessageBytes;
    }

    /**
     * Returns the maximum accepted header-line content size.
     *
     * @return the header-line bound from 32 through 1,048,576 bytes
     */
    @Contract(pure = true)
    public int maxHeaderLineBytes() {
        return this.maxHeaderLineBytes;
    }

    /**
     * Returns the maximum accepted non-empty header count.
     *
     * @return the header-count bound from 1 through 1,024
     */
    @Contract(pure = true)
    public int maxHeaders() {
        return this.maxHeaders;
    }

    /**
     * Compares all three bounds.
     *
     * @param other the candidate value
     * @return {@code true} for another limits value with identical bounds
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof TransportLimits that
                && this.maxMessageBytes == that.maxMessageBytes
                && this.maxHeaderLineBytes == that.maxHeaderLineBytes
                && this.maxHeaders == that.maxHeaders;
    }

    /**
     * Hashes all three bounds.
     *
     * @return a deterministic hash of the configured limits
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.maxMessageBytes, this.maxHeaderLineBytes, this.maxHeaders);
    }

    /**
     * Returns all configured bounds in constructor argument order.
     *
     * @return the complete bounded limits representation
     */
    @NotNull
    @Override
    public String toString() {
        return "TransportLimits[maxMessageBytes=" + this.maxMessageBytes
                + ", maxHeaderLineBytes=" + this.maxHeaderLineBytes
                + ", maxHeaders=" + this.maxHeaders + "]";
    }

    /**
     * Rejects a bound outside one inclusive integer interval.
     *
     * @param name the user-facing bound name
     * @param value the supplied value
     * @param minimum the inclusive lower bound
     * @param maximum the inclusive upper bound
     * @throws IllegalArgumentException if {@code value} is outside the interval
     */
    private static void requireRange(@NotNull final String name,
            final int value,
            final int minimum,
            final int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(
                    name + " must be in [" + minimum + ", " + maximum + "], but was " + value);
        }
    }
}
