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

import java.nio.file.Path;
import java.util.Objects;

/**
 * Records where one option value or operand entered a parsed command line.
 *
 * <p>Token and argument indices are zero-based. Argument-file line numbers are one-based and name the physical line
 * where a token starts. Values are immutable and thread-safe. The origin set is closed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface ValueOrigin permits ValueOrigin.Default, ValueOrigin.Environment, ValueOrigin.CommandLine,
        ValueOrigin.ArgumentFile, ValueOrigin.Api {

    /**
     * Marks an effective value supplied by an option declaration rather than an occurrence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Default() implements ValueOrigin {
    }

    /**
     * Locates a token in an options environment variable.
     *
     * @param variable non-empty variable name
     * @param tokenIndex zero-based token index within the variable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Environment(@NotNull String variable,
            @Range(from = 0, to = Integer.MAX_VALUE) int tokenIndex) implements ValueOrigin {

        /**
         * Validates the variable name and index.
         *
         * @throws NullPointerException if {@code variable} is {@code null}
         * @throws IllegalArgumentException if {@code variable} is empty or {@code tokenIndex} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Environment {
            Objects.requireNonNull(variable, "variable");
            if (variable.isEmpty()) {
                throw new IllegalArgumentException("environment variable name must not be empty");
            }
            if (tokenIndex < 0) {
                throw new IllegalArgumentException("environment token index must be non-negative: " + tokenIndex);
            }
        }
    }

    /**
     * Locates a token in the caller's original command-line argument list.
     *
     * @param argumentIndex zero-based original argument index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CommandLine(@Range(from = 0, to = Integer.MAX_VALUE) int argumentIndex) implements ValueOrigin {

        /**
         * Rejects a negative original argument index.
         *
         * @throws IllegalArgumentException if {@code argumentIndex} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CommandLine {
            if (argumentIndex < 0) {
                throw new IllegalArgumentException(
                        "command-line argument index must be non-negative: " + argumentIndex);
            }
        }
    }

    /**
     * Locates a token in a directly named argument file.
     *
     * <p>The file is the path exactly as written after {@code @}, not a path resolved against the working directory.
     *
     * @param file path as written by the caller
     * @param line one-based physical line where the token starts
     * @param tokenIndex zero-based token index within the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ArgumentFile(@NotNull Path file,
            @Range(from = 1, to = Integer.MAX_VALUE) int line,
            @Range(from = 0, to = Integer.MAX_VALUE) int tokenIndex) implements ValueOrigin {

        /**
         * Validates the file and indices.
         *
         * @throws NullPointerException if {@code file} is {@code null}
         * @throws IllegalArgumentException if {@code line < 1} or {@code tokenIndex} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ArgumentFile {
            Objects.requireNonNull(file, "file");
            if (line < 1) {
                throw new IllegalArgumentException("argument-file line must be positive: " + line);
            }
            if (tokenIndex < 0) {
                throw new IllegalArgumentException("argument-file token index must be non-negative: " + tokenIndex);
            }
        }
    }

    /**
     * Marks a value supplied programmatically through {@link ParsedOptions#with(OptionKey, Object)}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Api() implements ValueOrigin {
    }
}
