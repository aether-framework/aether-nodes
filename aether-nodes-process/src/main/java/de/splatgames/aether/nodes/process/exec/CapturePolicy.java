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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Configures the maximum leading and trailing bytes retained independently for each output stream.
 *
 * <p>The complete byte count is tracked even when both bounds are zero. Leading and trailing ranges never overlap;
 * trailing capacity is used only after the leading range. Values are immutable and thread-safe.
 *
 * @param headBytes maximum leading bytes retained for one stream
 * @param tailBytes maximum trailing bytes retained after the leading range for one stream
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Captured
 */
public record CapturePolicy(@Range(from = 0, to = MAX_BYTES) int headBytes,
        @Range(from = 0, to = MAX_BYTES) int tailBytes) {

    /**
     * Hard maximum for either independently configured buffer.
     */
    public static final int MAX_BYTES = 1_073_741_824;

    /**
     * Default leading bytes retained per stream.
     */
    public static final int DEFAULT_HEAD_BYTES = 1_048_576;

    /**
     * Default trailing bytes retained per stream.
     */
    public static final int DEFAULT_TAIL_BYTES = 262_144;

    /**
     * Shared default policy.
     */
    @NotNull
    private static final CapturePolicy DEFAULTS = new CapturePolicy(DEFAULT_HEAD_BYTES, DEFAULT_TAIL_BYTES);

    /**
     * Validates both independent allocation bounds.
     *
     * @throws IllegalArgumentException if either component is negative or exceeds {@value #MAX_BYTES}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CapturePolicy {
        requireRange("headBytes", headBytes);
        requireRange("tailBytes", tailBytes);
    }

    /**
     * Returns the shared default capture policy.
     *
     * @return a policy retaining {@value #DEFAULT_HEAD_BYTES} leading and {@value #DEFAULT_TAIL_BYTES} trailing bytes
     */
    @NotNull
    @Contract(pure = true)
    public static CapturePolicy defaults() {
        return DEFAULTS;
    }

    /**
     * Validates one inclusive buffer bound.
     *
     * @param name the component name
     * @param value the candidate byte count
     * @throws IllegalArgumentException if the candidate lies outside the supported range
     */
    private static void requireRange(@NotNull final String name, final int value) {
        if (value < 0 || value > MAX_BYTES) {
            throw new IllegalArgumentException(
                    name + " must be between 0 and " + MAX_BYTES + ", but was " + value);
        }
    }
}
