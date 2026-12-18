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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Forwards a bounded prefix of worker log text to one host sink.
 *
 * <p>The cap and dropped count use UTF-16 units, matching {@link String#length()}. A surrogate pair that would straddle
 * the cap is dropped whole and closes the log, so no later text reaches the sink. Sink failures are isolated from
 * protocol dispatch. All operations are synchronized so close waits for an admitted sink call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostLog {

    /**
     * Destination for admitted text chunks.
     */
    @NotNull
    private final Consumer<? super String> sink;

    /**
     * Maximum number of UTF-16 units admitted.
     */
    private final int cap;

    /**
     * Number of UTF-16 units admitted so far.
     */
    private int admitted;

    /**
     * Number of UTF-16 units dropped, saturated on overflow.
     */
    private long dropped;

    /**
     * Whether the run has stopped accepting log text.
     */
    private boolean closed;

    /**
     * Creates a bounded forwarding sink.
     *
     * @param sink destination for admitted text
     * @param cap non-negative UTF-16-unit cap
     * @throws NullPointerException if {@code sink} is {@code null}
     * @throws IllegalArgumentException if {@code cap} is negative
     */
    HostLog(@NotNull final Consumer<? super String> sink, final int cap) {
        if (cap < 0) {
            throw new IllegalArgumentException("cap must not be negative, but was " + cap);
        }
        this.sink = Objects.requireNonNull(sink, "sink");
        this.cap = cap;
    }

    /**
     * Admits the remaining bounded prefix and counts every omitted UTF-16 unit.
     *
     * @param text worker log chunk
     * @throws NullPointerException if {@code text} is {@code null}
     */
    synchronized void accept(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (this.closed) {
            this.addDropped(text.length());
            return;
        }
        final int remaining = this.cap - this.admitted;
        int accepted = Math.min(remaining, text.length());
        if (accepted > 0 && accepted < text.length()
                && Character.isHighSurrogate(text.charAt(accepted - 1))
                && Character.isLowSurrogate(text.charAt(accepted))) {
            accepted--;
        }
        this.admitted += accepted;
        this.addDropped(text.length() - accepted);
        if (accepted < text.length()) {
            this.closed = true;
        }
        if (accepted == 0) {
            return;
        }
        final String prefix = accepted == text.length() ? text : text.substring(0, accepted);
        try {
            this.sink.accept(prefix);
        } catch (final RuntimeException ignored) {
            // Application logging must not fail protocol dispatch.
        }
    }

    /**
     * Stops forwarding and causes every later UTF-16 unit to count as dropped.
     */
    synchronized void close() {
        this.closed = true;
    }

    /**
     * Returns the saturated number of omitted UTF-16 units.
     *
     * @return non-negative dropped-unit count
     */
    synchronized long dropped() {
        return this.dropped;
    }

    /**
     * Adds a non-negative amount to the dropped count with saturation.
     *
     * @param amount non-negative amount
     */
    private void addDropped(final int amount) {
        if (Long.MAX_VALUE - this.dropped < amount) {
            this.dropped = Long.MAX_VALUE;
        } else {
            this.dropped += amount;
        }
    }
}
