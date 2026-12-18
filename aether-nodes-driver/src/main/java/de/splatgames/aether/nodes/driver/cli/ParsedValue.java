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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents either a typed option value or a user-facing reason that raw text is invalid.
 *
 * <p>Values are immutable and thread-safe. The result set is closed. Invalid reasons are non-empty single-line phrases
 * suitable for the tail of {@code AN0802}; callers should use a lower-case start and no trailing period.
 *
 * @param <T> parsed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueParser
 */
public sealed interface ParsedValue<T> permits ParsedValue.Ok, ParsedValue.Invalid {

    /**
     * Creates a successful parsed value.
     *
     * @param <T> parsed value type
     * @param value parsed non-null value
     * @return a new successful result
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> ParsedValue<T> ok(@NotNull final T value) {
        return new Ok<>(Objects.requireNonNull(value, "value"));
    }

    /**
     * Creates an invalid result with a concise user-facing reason.
     *
     * @param <T> intended parsed value type
     * @param reason non-empty single-line reason
     * @return a new invalid result
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code reason} is empty or contains CR or LF
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> ParsedValue<T> invalid(@NotNull final String reason) {
        return new Invalid<>(Objects.requireNonNull(reason, "reason"));
    }

    /**
     * Contains a successfully parsed non-null value.
     *
     * @param <T> parsed value type
     * @param value parsed value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ok<T>(@NotNull T value) implements ParsedValue<T> {

        /**
         * Rejects a missing parsed value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ok {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Contains the reason that raw option text cannot be converted.
     *
     * @param <T> intended parsed value type
     * @param reason non-empty single-line reason
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Invalid<T>(@NotNull String reason) implements ParsedValue<T> {

        /**
         * Validates the user-facing reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         * @throws IllegalArgumentException if {@code reason} is empty or contains CR or LF
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Invalid {
            Objects.requireNonNull(reason, "reason");
            if (reason.isEmpty()) {
                throw new IllegalArgumentException("invalid-value reason must not be empty");
            }
            if (reason.indexOf('\r') >= 0 || reason.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("invalid-value reason must be a single line");
            }
        }
    }
}
