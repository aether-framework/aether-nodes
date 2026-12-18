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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Represents an allocating token view with a kind, input index and half-open source range.
 *
 * <p>A non-negative {@code index} identifies the token in the input that produced the view. Index {@code -1} marks a
 * parser-reported missing token; such a token still has a kind and normally uses a zero-width source range. Offsets are
 * UTF-16 code-unit indices and satisfy {@code 0 <= start <= end}.
 *
 * <p>Values are immutable and thread-safe. The generated record string is the documented structural representation.
 *
 * @param kind the token kind
 * @param index the input index, or {@code -1} for a missing token
 * @param start the inclusive source offset
 * @param end the exclusive source offset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenBuffer#token(int)
 */
public record Token(@NotNull SyntaxKind kind,
                    @Range(from = -1, to = Integer.MAX_VALUE) int index,
                    @Range(from = 0, to = Integer.MAX_VALUE) int start,
                    @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates the kind, index and half-open range.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code index < -1}, {@code start < 0}, or {@code end < start}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Token {
        Objects.requireNonNull(kind, "kind");
        if (index < -1) {
            throw new IllegalArgumentException("index must be at least -1: " + index);
        }
        if (start < 0) {
            throw new IllegalArgumentException("start must be non-negative: " + start);
        }
        if (end < start) {
            throw new IllegalArgumentException("end " + end + " is before start " + start);
        }
    }

    /**
     * Reports whether the parser synthesized the token as missing.
     *
     * @return {@code true} exactly when {@link #index()} is {@code -1}
     */
    @Contract(pure = true)
    public boolean isMissing() {
        return this.index == -1;
    }

    /**
     * Returns the number of UTF-16 code units covered by the token.
     *
     * @return {@code end() - start()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.end - this.start;
    }
}
