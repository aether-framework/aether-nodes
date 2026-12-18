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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Adds one flat explanatory or helpful child message to a diagnostic.
 *
 * <p>A note has no child notes. Its labels are optional and may all be secondary because notes do not define the parent
 * diagnostic's anchor. Incoming labels are copied and returned in insertion order. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostic#notes()
 */
public final class Note {

    /**
     * Note or help presentation kind.
     */
    @NotNull
    private final NoteKind kind;

    /**
     * Structured child message.
     */
    @NotNull
    private final Message message;

    /**
     * Optional source labels in insertion order.
     */
    @NotNull
    private final List<Label> labels;

    /**
     * Copies validated note components.
     *
     * @param kind the presentation kind
     * @param message the child message
     * @param labels optional source labels
     * @throws NullPointerException if any argument is {@code null}
     */
    private Note(@NotNull final NoteKind kind, @NotNull final Message message,
                 @NotNull final List<Label> labels) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.message = Objects.requireNonNull(message, "message");
        this.labels = List.copyOf(Objects.requireNonNull(labels, "labels"));
    }

    /**
     * Creates a locationless note from literal text.
     *
     * @param message the exact note text
     * @return a new note
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Note note(@NotNull final String message) {
        return new Note(NoteKind.NOTE, Message.text(message), List.of());
    }

    /**
     * Creates locationless help from literal text.
     *
     * @param message the exact help text
     * @return a new help child
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Note help(@NotNull final String message) {
        return new Note(NoteKind.HELP, Message.text(message), List.of());
    }

    /**
     * Creates a flat child from structured text and copied labels.
     *
     * @param kind note or help presentation
     * @param message the structured child message
     * @param labels source labels in presentation order
     * @return a new immutable note
     * @throws NullPointerException if an argument or label element is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Note of(@NotNull final NoteKind kind, @NotNull final Message message,
                          @NotNull final List<Label> labels) {
        return new Note(kind, message, labels);
    }

    /**
     * Returns whether the child is explanatory or helpful.
     *
     * @return the immutable note kind
     */
    @NotNull
    @Contract(pure = true)
    public NoteKind kind() {
        return this.kind;
    }

    /**
     * Returns the structured child message.
     *
     * @return the immutable message
     */
    @NotNull
    @Contract(pure = true)
    public Message message() {
        return this.message;
    }

    /**
     * Returns source labels in insertion order.
     *
     * @return an unmodifiable list, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Label> labels() {
        return this.labels;
    }

    /**
     * Reports whether at least one source label accompanies the child.
     *
     * @return {@code true} when {@link #labels()} is non-empty
     */
    @Contract(pure = true)
    public boolean isLocated() {
        return !this.labels.isEmpty();
    }

    /**
     * Returns a copy with one label appended.
     *
     * @param label the label to append
     * @return a new note preserving kind, message and previous label order
     * @throws NullPointerException if {@code label} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Note withLabel(@NotNull final Label label) {
        Objects.requireNonNull(label, "label");
        final List<Label> combined = new ArrayList<>(this.labels.size() + 1);
        combined.addAll(this.labels);
        combined.add(label);
        return new Note(this.kind, this.message, combined);
    }

    /**
     * Compares kind, message and ordered labels structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all retained parts are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Note note && this.kind == note.kind
                && this.message.equals(note.message) && this.labels.equals(note.labels));
    }

    /**
     * Hashes kind, message and ordered labels structurally.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind, this.message, this.labels);
    }

    /**
     * Returns a bounded raw summary without recursively dumping source labels.
     *
     * @return lower-case kind, a colon and raw message, truncated to 128 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        return truncate(this.kind.name().toLowerCase(Locale.ROOT) + ": " + this.message.toRawString(), 128);
    }

    /**
     * Truncates text with three ASCII dots without splitting a surrogate pair.
     *
     * @param value the text to bound
     * @param maximum the maximum result length
     * @return the unchanged value or a bounded prefix ending in {@code ...}
     */
    @NotNull
    private static String truncate(@NotNull final String value, final int maximum) {
        if (value.length() <= maximum) {
            return value;
        }
        int end = maximum - 3;
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
