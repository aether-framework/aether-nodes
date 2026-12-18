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

package de.splatgames.aether.nodes.diagnostic.suggest;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Replaces one half-open source span with exact UTF-16 text.
 *
 * <p>An empty span inserts text and an empty replacement deletes a non-empty span. A value with both parts empty is a
 * no-op accepted by the value itself but rejected by {@link Suggestion}. Source editability is validated only by the
 * consumer that owns the source map. Instances are immutable and thread-safe.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=suggestFix :
 * final Suggestion suggestion = Suggestion.of(
 *         Message.text("replace with an integer"),
 *         Applicability.MACHINE_APPLICABLE,
 *         List.of(TextEdit.replace(span, "80")));
 * return Diagnostic.error(span, "invalid port")
 *         .withSuggestions(List.of(suggestion))
 *         .toString();
 * }
 * <!-- @formatter:on -->
 *
 * @param span the source region to replace
 * @param replacement the exact replacement text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestion
 */
public record TextEdit(@NotNull Span span, @NotNull String replacement) {

    /**
     * Rejects null components without consulting a source map.
     *
     * @throws NullPointerException if {@code span} or {@code replacement} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextEdit {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(replacement, "replacement");
    }

    /**
     * Creates an arbitrary replacement.
     *
     * @param span the source region to replace
     * @param replacement the exact replacement text
     * @return a new text edit
     * @throws NullPointerException if {@code span} or {@code replacement} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static TextEdit replace(@NotNull final Span span, @NotNull final String replacement) {
        return new TextEdit(span, replacement);
    }

    /**
     * Creates an insertion at one non-negative source offset.
     *
     * @param unit the source unit identity
     * @param offset the insertion offset
     * @param text the inserted text
     * @return a new empty-span edit
     * @throws NullPointerException if {@code unit} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TextEdit insert(@NotNull final SourceId unit,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                  @NotNull final String text) {
        return new TextEdit(Span.empty(unit, offset), text);
    }

    /**
     * Creates a deletion by using an empty replacement.
     *
     * @param span the region to remove
     * @return a new deletion edit, or a no-op when the span is empty
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static TextEdit delete(@NotNull final Span span) {
        return new TextEdit(span, "");
    }

    /**
     * Reports whether the edit inserts non-empty text without replacing source.
     *
     * @return {@code true} when the span is empty and the replacement is not
     */
    @Contract(pure = true)
    public boolean isInsertion() {
        return this.span.isEmpty() && !this.replacement.isEmpty();
    }

    /**
     * Reports whether the edit removes a non-empty source region.
     *
     * @return {@code true} when the span is non-empty and the replacement is empty
     */
    @Contract(pure = true)
    public boolean isDeletion() {
        return !this.span.isEmpty() && this.replacement.isEmpty();
    }
}
