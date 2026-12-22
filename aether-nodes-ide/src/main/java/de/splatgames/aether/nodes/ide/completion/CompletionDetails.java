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

import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds the details of one completion item that are loaded when the user selects it.
 *
 * <p>Both parts are optional. An absent part leaves the item as the list described it, so a provider that computes only
 * the documentation late sets the detail in the item and the documentation here.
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
    private static final CompletionDetails NONE = new CompletionDetails(null, null);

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
     * Stores both parts.
     *
     * @param detail optional one-line detail
     * @param documentation optional documentation
     */
    private CompletionDetails(@Nullable final String detail, @Nullable final Markup documentation) {
        this.detail = detail;
        this.documentation = documentation;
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
        return new CompletionDetails(Objects.requireNonNull(detail, "detail"), this.documentation);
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
        return new CompletionDetails(this.detail, Objects.requireNonNull(documentation, "documentation"));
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
     * Compares both parts.
     *
     * @param object the value to compare
     * @return whether both parts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return object instanceof CompletionDetails other
                && Objects.equals(this.detail, other.detail)
                && Objects.equals(this.documentation, other.documentation);
    }

    /**
     * Hashes both parts.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * Objects.hashCode(this.detail) + Objects.hashCode(this.documentation);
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
                + (this.documentation != null) + "]";
    }
}
