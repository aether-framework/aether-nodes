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

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Describes one fix alternative as a validated set of non-overlapping source edits.
 *
 * <p>Edits are copied and stably sorted by source-unit index, start and end. Two edits in one unit may touch but never
 * overlap; two insertions at the same offset are rejected because their application order would be ambiguous. Edits in
 * different units are independent. Instances are immutable and thread-safe.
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
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextEdit
 * @see Applicability
 */
public final class Suggestion {

    /**
     * Human-facing explanation of the alternative.
     */
    @NotNull
    private final Message message;

    /**
     * Stably sorted, non-overlapping edits.
     */
    @NotNull
    private final List<TextEdit> edits;

    /**
     * Safety classification for automatic application.
     */
    @NotNull
    private final Applicability applicability;

    /**
     * Renderer hint that does not alter edit semantics.
     */
    @NotNull
    private final SuggestionStyle style;

    /**
     * Stores already validated immutable parts.
     *
     * @param message the suggestion explanation
     * @param applicability the application safety
     * @param edits sorted edits
     * @param style the renderer hint
     */
    private Suggestion(@NotNull final Message message, @NotNull final Applicability applicability,
                       @NotNull final List<TextEdit> edits, @NotNull final SuggestionStyle style) {
        this.message = message;
        this.applicability = applicability;
        this.edits = edits;
        this.style = style;
    }

    /**
     * Creates a one-edit, maybe-incorrect replacement with automatic presentation.
     *
     * @param span the source region to replace
     * @param replacement the exact replacement text
     * @param message the literal suggestion explanation
     * @return a new suggestion
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the edit is a no-op
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Suggestion replace(@NotNull final Span span, @NotNull final String replacement,
                                     @NotNull final String message) {
        return of(Message.text(message), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(span, replacement)));
    }

    /**
     * Creates an automatically presented suggestion after sorting and validating its edits.
     *
     * <p>Validation is {@code O(n log n)} in the caller-held edit count.
     *
     * @param message the structured suggestion explanation
     * @param applicability the application safety
     * @param edits one or more edits in any order
     * @return a new suggestion with a stably sorted edit list
     * @throws NullPointerException if an argument or edit element is {@code null}
     * @throws IllegalArgumentException if the list is empty, contains a no-op, overlapping edits or two insertions at
     *         one offset
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Suggestion of(@NotNull final Message message, @NotNull final Applicability applicability,
                                @NotNull final List<TextEdit> edits) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(applicability, "applicability");
        Objects.requireNonNull(edits, "edits");
        if (edits.isEmpty()) {
            throw new IllegalArgumentException("suggestion requires at least one edit");
        }
        final List<TextEdit> sorted = new ArrayList<>(edits.size());
        for (int index = 0; index < edits.size(); index++) {
            final TextEdit edit = Objects.requireNonNull(edits.get(index), "edits[" + index + "]");
            if (edit.span().isEmpty() && edit.replacement().isEmpty()) {
                throw new IllegalArgumentException("suggestion edit is a no-op: " + edit);
            }
            sorted.add(edit);
        }
        sorted.sort(Comparator.comparingInt((final TextEdit edit) -> edit.span().unit().index())
                .thenComparingInt(edit -> edit.span().start())
                .thenComparingInt(edit -> edit.span().end()));
        for (int index = 1; index < sorted.size(); index++) {
            final TextEdit previous = sorted.get(index - 1);
            final TextEdit current = sorted.get(index);
            if (previous.span().unit().equals(current.span().unit())
                    && (previous.span().end() > current.span().start()
                    || (previous.span().isEmpty() && current.span().isEmpty()
                    && previous.span().start() == current.span().start()))) {
                throw new IllegalArgumentException(
                        "suggestion edits overlap or conflict: " + previous + " and " + current);
            }
        }
        return new Suggestion(message, applicability, List.copyOf(sorted), SuggestionStyle.AUTO);
    }

    /**
     * Returns the explanation shown for the alternative.
     *
     * @return the immutable structured message
     */
    @NotNull
    @Contract(pure = true)
    public Message message() {
        return this.message;
    }

    /**
     * Returns edits sorted by unit, start and end.
     *
     * @return an unmodifiable non-empty list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextEdit> edits() {
        return this.edits;
    }

    /**
     * Returns the declared safety for automatic application.
     *
     * @return the immutable applicability
     */
    @NotNull
    @Contract(pure = true)
    public Applicability applicability() {
        return this.applicability;
    }

    /**
     * Returns the presentation hint that renderers may honor.
     *
     * @return the immutable style
     */
    @NotNull
    @Contract(pure = true)
    public SuggestionStyle style() {
        return this.style;
    }

    /**
     * Returns a copy with changed applicability.
     *
     * @param applicability the new application safety
     * @return a new suggestion preserving message, edits and style
     * @throws NullPointerException if {@code applicability} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Suggestion withApplicability(@NotNull final Applicability applicability) {
        return new Suggestion(this.message, Objects.requireNonNull(applicability, "applicability"),
                this.edits, this.style);
    }

    /**
     * Returns a copy with a different renderer hint.
     *
     * @param style the new presentation style
     * @return a new suggestion preserving message, edits and applicability
     * @throws NullPointerException if {@code style} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Suggestion withStyle(@NotNull final SuggestionStyle style) {
        return new Suggestion(this.message, this.applicability, this.edits,
                Objects.requireNonNull(style, "style"));
    }

    /**
     * Compares all retained parts structurally, including edit order and presentation style.
     *
     * @param other the candidate value
     * @return {@code true} when all parts are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Suggestion suggestion
                && this.message.equals(suggestion.message) && this.edits.equals(suggestion.edits)
                && this.applicability == suggestion.applicability && this.style == suggestion.style);
    }

    /**
     * Hashes all retained parts structurally.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.message, this.edits, this.applicability, this.style);
    }

    /**
     * Returns a bounded raw summary without dumping edit contents.
     *
     * @return applicability, raw message and edit count, at most 128 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final String value = "suggestion[" + this.applicability + "] " + this.message.toRawString()
                + " (" + this.edits.size() + " edits)";
        if (value.length() <= 128) {
            return value;
        }
        int end = 125;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
