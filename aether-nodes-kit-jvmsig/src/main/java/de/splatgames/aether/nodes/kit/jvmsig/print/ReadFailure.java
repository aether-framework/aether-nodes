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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies the first malformed range and its stable human-readable reason.
 *
 * @param start inclusive UTF-16 offset
 * @param end exclusive UTF-16 offset
 * @param reason primary-label text
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ReadFailure(int start, int end, @NotNull String reason) {

    /**
     * Validates one half-open non-negative range.
     *
     * @param start inclusive UTF-16 offset
     * @param end exclusive UTF-16 offset
     * @param reason primary-label text
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code start < 0} or {@code end < start}
     */
    ReadFailure(final int start, final int end, @NotNull final String reason) {
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid signature failure range [" + start + ", " + end + ")");
        }
        this.start = start;
        this.end = end;
        this.reason = Objects.requireNonNull(reason, "reason");
    }
}
