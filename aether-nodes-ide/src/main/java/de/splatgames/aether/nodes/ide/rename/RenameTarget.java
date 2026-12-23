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

package de.splatgames.aether.nodes.ide.rename;

import de.splatgames.aether.nodes.ide.internal.OneLine;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names the characters that a rename starts from, and the text the user edits.
 *
 * <p>An editor marks the range and opens an input box that holds the placeholder. Both are the same for a plain name.
 * For a name that is written differently from what it means, such as a quoted one, the range covers the written form
 * and the placeholder holds the name itself:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=renameTargetPlaceholder :
 * // The file has "max size" with its quotes; the user edits the name without them.
 * final RenameTarget target = RenameTarget.of(TextRange.of(4, 14)).withPlaceholder("max size");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RenameProvider#prepare
 */
@ApiStatus.Experimental
public final class RenameTarget implements RenamePreparation {

    /**
     * Characters of the name in the requested file.
     */
    @NotNull
    private final TextRange range;

    /**
     * Text to edit, or {@code null} for the text of the range.
     */
    @Nullable
    private final String placeholder;

    /**
     * Retains validated parts.
     *
     * @param range the characters of the name
     * @param placeholder the text to edit, or {@code null} for the text of the range
     */
    private RenameTarget(@NotNull final TextRange range, @Nullable final String placeholder) {
        this.range = range;
        this.placeholder = placeholder;
    }

    /**
     * Creates a target whose text is the name to edit.
     *
     * <p>The host checks the rest in every answer: the range lies within the text and on one line, and it contains
     * or touches the caret. Its text becomes the placeholder, so it follows the rules of {@link #withPlaceholder}.
     *
     * @param range the characters of the name in the requested file
     * @return a target without an own placeholder
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IllegalArgumentException if {@code range} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RenameTarget of(@NotNull final TextRange range) {
        Objects.requireNonNull(range, "range");
        if (range.isEmpty()) {
            throw new IllegalArgumentException("the range of a rename target is not empty, but it is at "
                    + range.start());
        }
        return new RenameTarget(range, null);
    }

    /**
     * Copies the target with the text that the input box starts with.
     *
     * @param text the name as the user edits it; it can be blank or empty, because a quoted name can be
     * @return a copy with the placeholder
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} has a line break or another control character
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public RenameTarget withPlaceholder(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return new RenameTarget(this.range, OneLine.requireNoBreak("the placeholder of a rename target", text));
    }

    /**
     * Returns the characters of the name.
     *
     * @return a non-empty range in the requested file
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        return this.range;
    }

    /**
     * Returns the text that the input box starts with.
     *
     * @return the placeholder, or {@code null} for the text of the range; never {@code null} in an answer of
     *         {@link de.splatgames.aether.nodes.ide.Analysis#prepareRename} and in a call of
     *         {@link RenameProvider#rename}
     */
    @Nullable
    @Contract(pure = true)
    public String placeholder() {
        return this.placeholder;
    }

    /**
     * Compares range and placeholder.
     *
     * @param object the value to compare
     * @return {@code true} when both are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof RenameTarget other
                && this.range.equals(other.range)
                && Objects.equals(this.placeholder, other.placeholder));
    }

    /**
     * Hashes range and placeholder.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.range.hashCode() * 31 + Objects.hashCode(this.placeholder);
    }

    /**
     * Returns the range, never the name.
     *
     * @return a description such as {@code RenameTarget[4, 14)}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "RenameTarget[" + this.range.start() + ", " + this.range.end() + ")";
    }
}
