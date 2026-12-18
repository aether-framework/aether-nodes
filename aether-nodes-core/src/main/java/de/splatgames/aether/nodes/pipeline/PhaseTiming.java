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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Records elapsed monotonic time and per-unit work for one started phase.
 *
 * <p>{@code nanos} is a {@link System#nanoTime()} delta and may be zero on a coarse clock. {@code units} is zero when
 * a phase transforms its input as a whole; per-element phases record their processed element count.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param phase the non-null phase name
 * @param nanos the non-negative elapsed nanoseconds
 * @param units the non-negative number of individually processed units; zero denotes whole-input execution
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PipelineResult#timings()
 */
public record PhaseTiming(@NotNull String phase,
                          @Range(from = 0, to = Long.MAX_VALUE) long nanos,
                          @Range(from = 0, to = Integer.MAX_VALUE) int units) {

    /**
     * Validates a timing value before it becomes observable.
     *
     * @throws NullPointerException if {@code phase} is {@code null}
     * @throws IllegalArgumentException if {@code nanos} or {@code units} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PhaseTiming {
        Objects.requireNonNull(phase, "phase");
        if (nanos < 0L) {
            throw new IllegalArgumentException("nanos must not be negative: " + nanos);
        }
        if (units < 0) {
            throw new IllegalArgumentException("units must not be negative: " + units);
        }
    }
}
