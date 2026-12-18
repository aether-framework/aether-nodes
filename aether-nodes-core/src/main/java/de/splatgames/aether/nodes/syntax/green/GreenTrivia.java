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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.internal.TextExcerpt;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Stores one non-empty, losslessly preserved trivia piece.
 *
 * <p>The kind must carry the trivia category. Text is retained exactly as UTF-16, including line terminators,
 * surrogate code units and byte-order marks. Record equality compares kind identity and text value. The component set
 * is frozen for the lifetime of the API. Instances are immutable and thread-safe.
 *
 * @param kind the registered trivia kind
 * @param text the non-empty exact trivia text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenToken#leadingTrivia()
 * @see GreenToken#trailingTrivia()
 */
public record GreenTrivia(@NotNull SyntaxKind kind, @NotNull String text) {

    /**
     * Validates the non-null components, trivia category and non-empty text.
     *
     * @throws NullPointerException if either component is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not trivia or {@code text} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GreenTrivia {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        if (!kind.isTrivia()) {
            throw new IllegalArgumentException("trivia kind required, got " + kind.qualifiedName());
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("trivia text must not be empty");
        }
    }

    /**
     * Returns the concise kind name and a bounded, escaped text excerpt.
     *
     * @return a single-line debugger representation
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder(48);
        result.append(this.kind.name()).append(' ');
        TextExcerpt.append(result, this.text, 32);
        return result.toString();
    }
}
