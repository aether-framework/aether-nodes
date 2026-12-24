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

package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.internal.OneLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the places that refer to a symbol, and possibly something the user should know about them.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see ReferencesProvider#find
 */
@ApiStatus.Experimental
public final class References {

    /**
     * Places in the order of their creator.
     */
    @NotNull
    @Unmodifiable
    private final List<FileRange> places;

    /**
     * One line for the user, or {@code null}.
     */
    @Nullable
    private final String notice;

    /**
     * Retains validated parts.
     *
     * @param places immutable places
     * @param notice one line for the user, or {@code null}
     */
    private References(@NotNull @Unmodifiable final List<FileRange> places, @Nullable final String notice) {
        this.places = places;
        this.notice = notice;
    }

    /**
     * Answers with places.
     *
     * @param places places in any order, possibly none; the list is copied
     * @return the answer, without a notice
     * @throws NullPointerException if {@code places} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static References of(@NotNull final List<FileRange> places) {
        return new References(List.copyOf(Objects.requireNonNull(places, "places")), null);
    }

    /**
     * Copies the answer with a notice for the user.
     *
     * <p>A notice names what the search cannot reach and the user has to look at, for example that code outside these
     * files reads the name as text. It is also allowed without any place. The language server shows the notice after it
     * has sent the places, on every request, because it cannot tell whether the user or the editor has asked.
     *
     * @param text one line for the user
     * @return a copy with the notice
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is blank, or has a line break or another control character
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public References withNotice(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return new References(this.places, OneLine.require("the notice of references", text));
    }

    /**
     * Returns the places.
     *
     * @return immutable places; sorted and without duplicates in an answer of
     *         {@link de.splatgames.aether.nodes.ide.Analysis#findReferences}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FileRange> places() {
        return this.places;
    }

    /**
     * Returns the notice for the user.
     *
     * @return one line that is not blank, or {@code null} when there is nothing to say
     */
    @Nullable
    @Contract(pure = true)
    public String notice() {
        return this.notice;
    }

    /**
     * Compares places, their order and notice.
     *
     * @param object the value to compare
     * @return {@code true} when all are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof References other
                && this.places.equals(other.places)
                && Objects.equals(this.notice, other.notice));
    }

    /**
     * Hashes places and notice.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.places.hashCode() * 31 + Objects.hashCode(this.notice);
    }

    /**
     * Returns the number of places, never the notice, because it can repeat a name of the file.
     *
     * @return a description such as {@code References[2 places, notice=false]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "References[" + this.places.size() + " places, notice=" + (this.notice != null) + "]";
    }
}
