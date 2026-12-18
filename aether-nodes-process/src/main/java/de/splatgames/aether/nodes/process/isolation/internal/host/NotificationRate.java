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
import java.util.function.LongSupplier;

/**
 * Counts inbound notifications in fixed monotonic-time windows on the endpoint reader thread.
 *
 * <p>The first notification starts a window. A notification observed at or after the window duration starts a fresh
 * window before it is counted. Elapsed subtraction intentionally remains correct when the nanosecond clock wraps.
 * Instances are confined to one reader thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NotificationRate {

    /**
     * Maximum notifications admitted in one window.
     */
    private final int limit;

    /**
     * Fixed window duration in nanoseconds.
     */
    private final long windowNanos;

    /**
     * Monotonic clock supplied by production or tests.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * Start time of the current window.
     */
    private long windowStart;

    /**
     * Number observed in the current window.
     */
    private int count;

    /**
     * Whether the first window has started.
     */
    private boolean started;

    /**
     * Creates a fixed-window notification-rate counter.
     *
     * @param limit positive notifications admitted per window
     * @param windowNanos positive window duration in nanoseconds
     * @param clock monotonic nanosecond source
     * @throws NullPointerException if {@code clock} is {@code null}
     * @throws IllegalArgumentException if {@code limit} or {@code windowNanos} is not positive
     */
    NotificationRate(final int limit, final long windowNanos, @NotNull final LongSupplier clock) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive, but was " + limit);
        }
        if (windowNanos < 1) {
            throw new IllegalArgumentException("windowNanos must be positive, but was " + windowNanos);
        }
        this.limit = limit;
        this.windowNanos = windowNanos;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records one notification and reports whether the current window exceeds its limit.
     *
     * @return {@code true} only after more than the configured number was observed in the current window
     */
    boolean record() {
        final long now = this.clock.getAsLong();
        if (!this.started || now - this.windowStart >= this.windowNanos) {
            this.started = true;
            this.windowStart = now;
            this.count = 0;
        }
        if (this.count < Integer.MAX_VALUE) {
            this.count++;
        }
        return this.count > this.limit;
    }
}
