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

package de.splatgames.aether.nodes.driver.cli;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Records one given option value in global occurrence order.
 *
 * <p>Defaults do not create occurrences. Sequence numbers are zero-based positions in
 * {@link ParsedOptions#occurrences()} and remain globally ordered when values are appended through
 * {@link ParsedOptions#with(OptionKey, Object)}. Values are immutable and thread-safe when the option value type is.
 *
 * @param <T> option value type
 * @param key identity of the declared option
 * @param value parsed non-null value
 * @param origin source of the given value
 * @param sequence zero-based position in the global occurrence list
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record OptionValue<T>(@NotNull OptionKey<T> key,
        @NotNull T value,
        @NotNull ValueOrigin origin,
        @Range(from = 0, to = Integer.MAX_VALUE) int sequence) {

    /**
     * Validates all occurrence components.
     *
     * @throws NullPointerException if {@code key}, {@code value}, or {@code origin} is {@code null}
     * @throws IllegalArgumentException if {@code sequence} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OptionValue {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(origin, "origin");
        if (sequence < 0) {
            throw new IllegalArgumentException("option occurrence sequence must be non-negative: " + sequence);
        }
    }
}
