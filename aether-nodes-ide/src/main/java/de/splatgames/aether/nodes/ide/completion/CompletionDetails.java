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

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the details of one completion item that are loaded when the user selects it.
 *
 * <p>Every part is optional. An absent part leaves the item as the list described it, so a provider that computes only
 * the documentation late sets the detail in the item and the documentation here. Additional edits belong only to an
 * item that was marked with {@link CompletionItem#withLazyEdits(boolean)}.
 *
 * <p>Instances are immutable and thread-safe. Every {@code with} method returns a copy.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionProvider#resolve
 */
public final class CompletionDetails {

    /**
     * Shared value without any part.
     */
    @NotNull
    private static final CompletionDetails NONE = new CompletionDetails(null, null, null);

    /**
     * Optional one-line detail.
     */
    @Nullable
    private final String detail;

    /**
     * Optional documentation.
     */
    @Nullable
    private final Markup documentation;

    /**
     * Optional immutable changes outside the completed word, sorted by place and free of collisions.
     */
    @Nullable
    private final List<TextReplacement> additionalEdits;

    /**
     * Stores all parts.
     *
     * @param detail optional one-line detail
     * @param documentation optional documentation
     * @param additionalEdits optional immutable changes outside the completed word
     */
    private CompletionDetails(@Nullable final String detail, @Nullable final Markup documentation,
                              @Nullable final List<TextReplacement> additionalEdits) {
        this.detail = detail;
        this.documentation = documentation;
        this.additionalEdits = additionalEdits;
    }

    /**
     * Returns details without any part, to be filled with the {@code with} methods.
     *
     * @return the empty details
     */
    @NotNull
    @Contract(pure = true)
    public static CompletionDetails of() {
        return NONE;
    }

    /**
     * Copies the details with a detail text that replaces the one of the item.
     *
     * @param detail the type or signature, on one line
     * @return new details with the text
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionDetails withDetail(@NotNull final String detail) {
        return new CompletionDetails(Objects.requireNonNull(detail, "detail"), this.documentation,
                this.additionalEdits);
    }

    /**
     * Copies the details with documentation that replaces the one of the item.
     *
     * @param documentation the documentation to show beside the list
     * @return new details with the documentation
     * @throws NullPointerException if {@code documentation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionDetails withDocumentation(@NotNull final Markup documentation) {
        return new CompletionDetails(this.detail, Objects.requireNonNull(documentation, "documentation"),
                this.additionalEdits);
    }

    /**
     * Copies the details with changes at other places of the file, which replace those of the item.
     *
     * <p>All ranges are offsets in the text of {@link CompletionProvider#resolve}, which may be newer than the text of
     * the list. The rules are those of {@link CompletionItem#withAdditionalEdits(List)}, and every edit lies before the
     * completed word, as {@link CompletionProvider#resolve} explains. The edits never outlive their
     * text: when the workspace changes while they are computed, the call is cancelled, and the language server asks
     * the provider again with the new text.
     *
     * <p>Only an item marked with {@link CompletionItem#withLazyEdits(boolean)} may receive edits here. For any other
     * item the language server answers with an internal error, because a client that cannot wait for edits would never
     * have learned of them.
     *
     * @param edits the changes in any order; an empty list says that the item needs none
     * @return new details with the edits
     * @throws NullPointerException if {@code edits} or an edit is {@code null}
     * @throws IllegalArgumentException if two edits conflict, see {@link TextReplacement#conflictsWith}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionDetails withAdditionalEdits(@NotNull final List<TextReplacement> edits) {
        return new CompletionDetails(this.detail, this.documentation, AdditionalEdits.copyOf(edits));
    }

    /**
     * Returns the detail text.
     *
     * @return the text, or {@code null} to keep the detail of the item
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the documentation.
     *
     * @return the documentation, or {@code null} to keep the documentation of the item
     */
    @Nullable
    @Contract(pure = true)
    public Markup documentation() {
        return this.documentation;
    }

    /**
     * Returns the changes at other places of the file.
     *
     * @return the immutable edits in the order of their places, or {@code null} to keep those of the item
     */
    @Nullable
    @Unmodifiable
    @Contract(pure = true)
    public List<TextReplacement> additionalEdits() {
        return this.additionalEdits;
    }

    /**
     * Compares all parts.
     *
     * @param object the value to compare
     * @return whether every part is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return object instanceof CompletionDetails other
                && Objects.equals(this.detail, other.detail)
                && Objects.equals(this.documentation, other.documentation)
                && Objects.equals(this.additionalEdits, other.additionalEdits);
    }

    /**
     * Hashes all parts.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * (31 * Objects.hashCode(this.detail) + Objects.hashCode(this.documentation))
                + Objects.hashCode(this.additionalEdits);
    }

    /**
     * Returns which parts are present, without their content.
     *
     * @return a bounded description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CompletionDetails[detail=" + (this.detail != null) + ", documentation="
                + (this.documentation != null) + ", additionalEdits=" + (this.additionalEdits != null) + "]";
    }
}
