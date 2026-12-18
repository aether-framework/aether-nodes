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

package de.splatgames.aether.nodes.runtime;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Captures resource accounting observed for one guest evaluation.
 *
 * <p>Counts never become negative and saturate at their numeric maxima where necessary. The elapsed duration is
 * non-negative. Instances are immutable and thread-safe.
 *
 * @param steps accepted guest work steps
 * @param maxDepth greatest number of simultaneously active guest calls
 * @param allocationUnits accepted language-defined allocation units
 * @param outputChars accepted output characters
 * @param elapsed non-negative elapsed time since the context was built
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#stats()
 */
public record EvaluationStats(@Range(from = 0, to = Long.MAX_VALUE) long steps,
        @Range(from = 0, to = Integer.MAX_VALUE) int maxDepth,
        @Range(from = 0, to = Long.MAX_VALUE) long allocationUnits,
        @Range(from = 0, to = Long.MAX_VALUE) long outputChars,
        @NotNull Duration elapsed) {

    /**
     * Rejects negative counters, a null duration and a negative duration.
     *
     * @throws NullPointerException if {@code elapsed} is {@code null}
     * @throws IllegalArgumentException if a counter or {@code elapsed} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EvaluationStats {
        requireNonNegative("steps", steps);
        if (maxDepth < 0) {
            throw new IllegalArgumentException("maxDepth must not be negative: " + maxDepth);
        }
        requireNonNegative("allocationUnits", allocationUnits);
        requireNonNegative("outputChars", outputChars);
        Objects.requireNonNull(elapsed, "elapsed");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("elapsed must not be negative: " + elapsed);
        }
    }

    /**
     * Rejects a negative long-valued component.
     *
     * @param name the record component name
     * @param value the candidate count
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final long value) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }
}
