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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one replacement in the current text of a file.
 *
 * <p>The half-open {@link #range()} and the replacement {@link #newText()} use UTF-16 code-unit offsets. The value does
 * not identify a source unit and does not validate that its range fits a particular text until {@link #applyTo(String)}
 * applies it. Splitting a surrogate pair or a line-ending pair is permitted; those are ordinary UTF-16 edits.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=applyReplacement :
 * final TextReplacement replacement = new TextReplacement(TextRange.of(4, 5), "cd");
 * return replacement.applyTo("a + b");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The input range and replacement string are immutable values.
 *
 * @param range the half-open range in the current text to replace
 * @param newText the text inserted in place of {@code range}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.ide.relex.TextDelta
 */
public record TextReplacement(@NotNull TextRange range, @NotNull String newText) {

    /**
     * Validates that both components are present.
     *
     * @throws NullPointerException if {@code range} or {@code newText} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextReplacement {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(newText, "newText");
    }

    /**
     * Applies the replacement to a complete current text.
     *
     * <p>The operation preserves the prefix before {@link #range()} and the suffix after it. Running time and result
     * allocation are linear in the result length.
     *
     * @param text the current text whose offsets define {@link #range()}
     * @return the text after replacing {@link #range()} with {@link #newText()}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the replacement end exceeds the text length
     */
    @NotNull
    @Contract(pure = true)
    public String applyTo(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (this.range.end() > text.length()) {
            throw new IndexOutOfBoundsException(
                    "replacement end " + this.range.end() + " exceeds text length " + text.length());
        }
        return text.substring(0, this.range.start()) + this.newText + text.substring(this.range.end());
    }

    /**
     * Reports whether this replacement and another one of the same text cannot be applied together.
     *
     * <p>Two replacements conflict when they share a character, when one inserts inside the range of the other, or when
     * both insert at the same offset. An insertion at the start or the end of a replaced range is no conflict, and
     * neither are two ranges that only touch: each has one place in the result. Every edit of several places follows
     * this rule, from a quick fix to the additional edits of a completion item.
     *
     * @param other the other replacement
     * @return whether both cannot be applied together; the same in either direction, and {@code true} for an equal
     *         replacement
     * @throws NullPointerException if {@code other} is {@code null}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean conflictsWith(@NotNull final TextReplacement other) {
        final TextRange theirs = Objects.requireNonNull(other, "other").range;
        if (this.range.isEmpty() && theirs.isEmpty()) {
            return this.range.start() == theirs.start();
        }
        return this.range.start() < theirs.end() && theirs.start() < this.range.end();
    }

    /**
     * Compares the range and replacement text component by component.
     *
     * @param object the value to compare
     * @return {@code true} when {@code object} has an equal range and replacement text
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof TextReplacement other
                && this.range.equals(other.range)
                && this.newText.equals(other.newText));
    }

    /**
     * Hashes both range endpoints with a mixed offset hash and then the replacement text.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return (this.range.start() * 0x9E3779B1 + this.range.end()) * 31 + this.newText.hashCode();
    }

    /**
     * Returns a bounded description containing the range and replacement length but not its contents.
     *
     * @return a description such as {@code TextReplacement[3..5, 2 chars]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "TextReplacement[" + this.range.start() + ".." + this.range.end() + ", "
                + this.newText.length() + " chars]";
    }
}
