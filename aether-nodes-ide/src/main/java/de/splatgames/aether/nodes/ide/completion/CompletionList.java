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

package de.splatgames.aether.nodes.ide.completion;

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Holds the proposals for one place and the text they replace.
 *
 * <p>The range is the word being completed, before and after the caret: accepting an item replaces it with the insert
 * text of the item. An empty range at the caret inserts without replacing anything. The host checks the range when the
 * provider returns: it fits the current text, stays on the line of the caret and contains or touches the caret.
 *
 * <p>The order of the items is the display order, best first.
 *
 * <h2>Incomplete lists</h2>
 * A client filters a complete list itself while the user goes on typing, and asks again after a list that is
 * {@linkplain #isIncomplete() incomplete}. The host marks a list that it had to shorten to
 * {@link de.splatgames.aether.nodes.ide.IdeLimits#maxCompletionItems()} items; a provider marks one from which it left
 * something out itself.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionProvider
 */
public final class CompletionList {

    /**
     * Text that an item without an edit of its own replaces.
     */
    @NotNull
    private final TextRange range;

    /**
     * Proposals in display order.
     */
    @NotNull
    @Unmodifiable
    private final List<CompletionItem> items;

    /**
     * Whether something was left out.
     */
    private final boolean incomplete;

    /**
     * Stores validated components.
     *
     * @param range replaced range
     * @param items immutable proposals in display order
     * @param incomplete whether something was left out
     */
    private CompletionList(@NotNull final TextRange range, @NotNull @Unmodifiable final List<CompletionItem> items,
                           final boolean incomplete) {
        this.range = range;
        this.items = items;
        this.incomplete = incomplete;
    }

    /**
     * Creates a complete list.
     *
     * @param range the word being completed, on the line of the caret and containing or touching it
     * @param items the proposals in display order; copied
     * @return a new list
     * @throws NullPointerException if an argument or an item is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static CompletionList of(@NotNull final TextRange range, @NotNull final List<CompletionItem> items) {
        return new CompletionList(Objects.requireNonNull(range, "range"),
                List.copyOf(Objects.requireNonNull(items, "items")), false);
    }

    /**
     * Creates a complete list without proposals.
     *
     * @param offset the caret offset
     * @return a new empty list with an empty range at the caret
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CompletionList empty(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return new CompletionList(TextRange.empty(offset), List.of(), false);
    }

    /**
     * Finds the word around an offset.
     *
     * <p>The word consists of the code points directly before and after the offset that {@code part} accepts. It never
     * crosses a line break, also when {@code part} accepts one. Without a word on either side the range is empty at the
     * offset. Time is linear in the length of the word. An offset between the two halves of a surrogate pair separates
     * them, and {@code part} then sees each half on its own.
     *
     * @param text the text to search
     * @param offset the caret offset in {@code 0..text.length()}
     * @param part accepts the code points that belong to a word, for example {@code Character::isJavaIdentifierPart}
     * @return the range of the word, which contains or touches {@code offset}
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code offset} is outside the text
     */
    @NotNull
    @Contract(value = "_, _, _ -> new")
    public static TextRange wordRange(@NotNull final SourceText text,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      @NotNull final IntPredicate part) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(part, "part");
        if (offset < 0 || offset > text.length()) {
            throw new IllegalArgumentException("offset " + offset + " is outside text length " + text.length());
        }
        final String characters = text.asString();
        int start = offset;
        while (start > 0) {
            final int codePoint = characters.codePointBefore(start);
            if (!isWordPart(codePoint, part)) {
                break;
            }
            start -= Character.charCount(codePoint);
        }
        int end = offset;
        while (end < characters.length()) {
            final int codePoint = characters.codePointAt(end);
            if (!isWordPart(codePoint, part)) {
                break;
            }
            end += Character.charCount(codePoint);
        }
        return TextRange.of(start, end);
    }

    /**
     * Copies the list with another completeness.
     *
     * @param incomplete whether the provider left something out, so that the client asks again on the next character
     * @return a new list with the same range and items
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionList withIncomplete(final boolean incomplete) {
        return new CompletionList(this.range, this.items, incomplete);
    }

    /**
     * Returns the text that accepting an item replaces, unless the item has an edit of its own.
     *
     * @return the replaced range in the text of the request
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        return this.range;
    }

    /**
     * Returns the proposals.
     *
     * @return an immutable list in display order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<CompletionItem> items() {
        return this.items;
    }

    /**
     * Reports whether something was left out, so that the client has to ask again on the next character.
     *
     * @return whether the list is incomplete
     */
    @Contract(pure = true)
    public boolean isIncomplete() {
        return this.incomplete;
    }

    /**
     * Compares range, items and completeness.
     *
     * @param object the value to compare
     * @return whether all components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof CompletionList other
                && this.incomplete == other.incomplete
                && this.range.equals(other.range)
                && this.items.equals(other.items));
    }

    /**
     * Hashes range, items and completeness.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ((this.range.start() * 0x9E3779B1 + this.range.end()) * 31 + this.items.hashCode()) * 31
                + Boolean.hashCode(this.incomplete);
    }

    /**
     * Returns the range and the number of items, without any text of an item.
     *
     * @return a bounded description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CompletionList[range=[" + this.range.start() + ", " + this.range.end() + "), items="
                + this.items.size() + ", incomplete=" + this.incomplete + "]";
    }

    /**
     * Applies the word rule without ever accepting a line break.
     *
     * @param codePoint code point beside the word found so far
     * @param part rule of the caller
     * @return whether the code point extends the word
     */
    private static boolean isWordPart(final int codePoint, @NotNull final IntPredicate part) {
        return codePoint != '\n' && codePoint != '\r' && part.test(codePoint);
    }
}
