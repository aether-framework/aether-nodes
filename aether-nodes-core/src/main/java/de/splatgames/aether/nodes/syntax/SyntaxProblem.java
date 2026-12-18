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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one bounded syntax-tree verification failure as an immutable value.
 *
 * <p>The range uses the verified tree's own zero-based UTF-16 coordinates. The message is the fully bound English
 * message of {@link #code()}; callers can convert the value to their preferred diagnostic representation. Components
 * are compared structurally and are frozen for the lifetime of the API.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param code the diagnostic code identifying the failed invariant
 * @param range the half-open range in the verified tree's coordinate space
 * @param message the non-blank rendered English message
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxVerifier
 */
public record SyntaxProblem(@NotNull DiagnosticCode code, @NotNull TextRange range, @NotNull String message) {

    /**
     * Validates all components and rejects a blank rendered message.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code message} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SyntaxProblem {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(message, "message");
        if (message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }
    }

    /**
     * Returns a one-line representation containing the code, numeric range and bounded producer message.
     *
     * @return {@code code@start..end message}
     */
    @NotNull
    @Override
    public String toString() {
        return this.code.id() + "@" + this.range.start() + ".." + this.range.end() + " " + this.message;
    }
}
