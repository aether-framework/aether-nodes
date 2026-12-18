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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Carries one completed compiler-driver result from a worker JVM to the Maven JVM.
 *
 * <p>The two stream values are retained prefixes. {@code droppedChars} counts UTF-16 units omitted from both streams.
 * Text crosses the worker boundary as UTF-8, so an unpaired surrogate in driver output arrives as U+FFFD. The compiled
 * and cached counts are subsets of {@code units}; failed, skipped, and cancelled units account for any remainder.
 *
 * <p>Instances are immutable and thread-safe. The public type is internal Maven wiring and is not an extension point.
 *
 * @param exitCode driver exit code in the unsigned-byte range
 * @param errors exact number of error and bug diagnostics
 * @param units number of reported compilation units
 * @param compiled number of units compiled during the invocation
 * @param cached number of units restored from cache
 * @param iceReport internal-error report path, or {@code null} when none was written
 * @param stdout retained driver standard-output text
 * @param stderr retained driver diagnostic-output text
 * @param droppedChars omitted UTF-16 units from both captured streams
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ForkedDriverTask
 */
@ApiStatus.Internal
public record ForkedDriverResponse(@Range(from = 0, to = 255) int exitCode,
        @Range(from = 0, to = Integer.MAX_VALUE) int errors,
        @Range(from = 0, to = Integer.MAX_VALUE) int units,
        @Range(from = 0, to = Integer.MAX_VALUE) int compiled,
        @Range(from = 0, to = Integer.MAX_VALUE) int cached,
        @Nullable String iceReport,
        @NotNull String stdout,
        @NotNull String stderr,
        @Range(from = 0, to = Long.MAX_VALUE) long droppedChars) {

    /**
     * Validates the exit code, counts, optional report path, and captured text.
     *
     * @throws NullPointerException if {@code stdout} or {@code stderr} is {@code null}
     * @throws IllegalArgumentException if the exit code or a count is outside its documented range, compiled and cached
     *         units exceed all units, or a present internal-error report path is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ForkedDriverResponse {
        Objects.requireNonNull(stdout, "stdout");
        Objects.requireNonNull(stderr, "stderr");
        if (exitCode < 0 || exitCode > 255) {
            throw new IllegalArgumentException("exitCode must be between 0 and 255: " + exitCode);
        }
        if (errors < 0) {
            throw new IllegalArgumentException("errors must not be negative: " + errors);
        }
        if (units < 0) {
            throw new IllegalArgumentException("units must not be negative: " + units);
        }
        if (compiled < 0) {
            throw new IllegalArgumentException("compiled must not be negative: " + compiled);
        }
        if (cached < 0) {
            throw new IllegalArgumentException("cached must not be negative: " + cached);
        }
        if ((long) compiled + cached > units) {
            throw new IllegalArgumentException("compiled and cached units must not exceed all units");
        }
        if (droppedChars < 0L) {
            throw new IllegalArgumentException("droppedChars must not be negative: " + droppedChars);
        }
        if (iceReport != null && iceReport.isEmpty()) {
            throw new IllegalArgumentException("iceReport must not be empty");
        }
    }
}
