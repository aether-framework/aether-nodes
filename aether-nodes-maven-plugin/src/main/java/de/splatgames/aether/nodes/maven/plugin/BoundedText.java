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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Captures a prefix of text without cutting between the UTF-16 units of a surrogate pair.
 *
 * <p>The first unit that cannot be retained closes the capture. All later units are counted as dropped, even when space
 * would otherwise remain. The mutable capture is confined to the thread running one compiler driver and is not
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BoundedText implements Appendable {

    /**
     * Stores the maximum retained UTF-16 units.
     */
    private final int maxChars;

    /**
     * Stores the retained prefix.
     */
    @NotNull
    private final StringBuilder buffer;

    /**
     * Counts UTF-16 units omitted after the capture closes.
     */
    private long dropped;

    /**
     * Records whether an earlier unit exhausted the capture.
     */
    private boolean closed;

    /**
     * Creates an empty capture with one UTF-16-unit limit.
     *
     * @param maxChars maximum retained UTF-16 units
     * @throws IllegalArgumentException if {@code maxChars} is negative
     */
    BoundedText(@Range(from = 0, to = Integer.MAX_VALUE) final int maxChars) {
        if (maxChars < 0) {
            throw new IllegalArgumentException("maxChars must not be negative: " + maxChars);
        }
        this.maxChars = maxChars;
        this.buffer = new StringBuilder(Math.min(maxChars, 8_192));
    }

    /**
     * Appends a character sequence, using {@code "null"} for a null sequence.
     *
     * @param text text to append, or {@code null}
     * @return this capture
     */
    @NotNull
    @Override
    public BoundedText append(@Nullable final CharSequence text) {
        final CharSequence value = text == null ? "null" : text;
        return this.append(value, 0, value.length());
    }

    /**
     * Appends a range of a character sequence, using {@code "null"} for a null sequence.
     *
     * <p>The range is validated before any text or dropped count changes.
     *
     * @param text source text, or {@code null}
     * @param start inclusive UTF-16 start index
     * @param end exclusive UTF-16 end index
     * @return this capture
     * @throws IndexOutOfBoundsException if the range is outside the selected source text
     */
    @NotNull
    @Override
    public BoundedText append(@Nullable final CharSequence text, final int start, final int end) {
        final CharSequence value = text == null ? "null" : text;
        Objects.checkFromToIndex(start, end, value.length());
        if (this.closed) {
            this.addDropped(end - start);
            return this;
        }
        for (int index = start; index < end; index++) {
            this.append(value.charAt(index));
        }
        return this;
    }

    /**
     * Appends one UTF-16 unit when it fits without beginning a split surrogate pair.
     *
     * @param value UTF-16 unit to append
     * @return this capture
     */
    @NotNull
    @Override
    public BoundedText append(final char value) {
        if (this.closed) {
            this.addDropped(1L);
            return this;
        }
        final int remaining = this.maxChars - this.buffer.length();
        if (remaining == 0 || (Character.isHighSurrogate(value) && remaining < 2)) {
            this.closed = true;
            this.addDropped(1L);
            return this;
        }
        this.buffer.append(value);
        return this;
    }

    /**
     * Returns the retained prefix.
     *
     * @return retained text, never longer than the configured limit
     */
    @NotNull
    String text() {
        return this.buffer.toString();
    }

    /**
     * Returns the saturated count of omitted UTF-16 units.
     *
     * @return dropped unit count, saturated at {@link Long#MAX_VALUE}
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    long dropped() {
        return this.dropped;
    }

    /**
     * Adds an omitted-unit count without overflowing the public count.
     *
     * @param count non-negative number of newly omitted units
     */
    private void addDropped(final long count) {
        if (Long.MAX_VALUE - this.dropped < count) {
            this.dropped = Long.MAX_VALUE;
        } else {
            this.dropped += count;
        }
    }
}
