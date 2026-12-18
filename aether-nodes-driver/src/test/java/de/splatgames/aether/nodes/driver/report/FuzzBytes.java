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

package de.splatgames.aether.nodes.driver.report;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Consumes raw fuzz bytes as small bounded model choices without depending on a fuzz-provider API.
 *
 * <p>Exhausted input deterministically supplies zero. Every operation consumes at most its documented number of bytes,
 * which keeps generated report models bounded even for hostile input. This adapter is intentionally shared by the
 * JSON Lines and SARIF fuzz targets so their named seed replay uses exactly the same construction path as fuzzing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FuzzBytes {

    /**
     * Immutable input bytes.
     */
    private final byte @NotNull [] data;

    /**
     * Offset of the next unread byte.
     */
    private int index;

    /**
     * Creates a cursor over a defensive copy of {@code data}.
     *
     * @param data raw fuzz input
     * @throws NullPointerException if {@code data} is {@code null}
     */
    FuzzBytes(@NotNull final byte @NotNull [] data) {
        this.data = Objects.requireNonNull(data, "data").clone();
    }

    /**
     * Chooses an integer in {@code [0, bound)} from one input byte.
     *
     * @param bound exclusive positive upper bound
     * @return bounded choice
     * @throws IllegalArgumentException if {@code bound} is not positive
     */
    int nextInt(final int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        return this.nextUnsignedByte() % bound;
    }

    /**
     * Chooses a boolean from one input byte.
     *
     * @return {@code true} for an odd byte
     */
    boolean nextBoolean() {
        return (this.nextUnsignedByte() & 1) != 0;
    }

    /**
     * Builds bounded printable ASCII text.
     *
     * <p>One byte chooses the length and one byte chooses each character. Printable text keeps seed files readable;
     * Unicode transport is independently exercised by the direct reader target and deterministic writer tests.
     *
     * @param maximumLength inclusive maximum character count
     * @return generated text
     * @throws IllegalArgumentException if {@code maximumLength} is negative
     */
    @NotNull
    String nextAscii(final int maximumLength) {
        if (maximumLength < 0) {
            throw new IllegalArgumentException("maximumLength must not be negative: " + maximumLength);
        }
        final int length = this.nextInt(maximumLength + 1);
        final StringBuilder result = new StringBuilder(length);
        for (int offset = 0; offset < length; offset++) {
            result.append((char) (' ' + this.nextInt('~' - ' ' + 1)));
        }
        return result.toString();
    }

    /**
     * Returns one unsigned byte, or zero after input exhaustion.
     *
     * @return value from zero through 255
     */
    private int nextUnsignedByte() {
        if (this.index >= this.data.length) {
            return 0;
        }
        return Byte.toUnsignedInt(this.data[this.index++]);
    }
}
