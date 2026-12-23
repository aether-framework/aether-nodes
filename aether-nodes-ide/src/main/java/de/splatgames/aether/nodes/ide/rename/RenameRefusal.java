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

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.internal.OneLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Says why a rename does not happen. This is a normal answer and no failure.
 *
 * <p>The user reads the reason, so it is written in the language of the other messages and holds no secret. The places
 * say where the obstacle is:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=renameRefusalPlace :
 * final RenameRefusal refusal = RenameRefusal.of("the name `limit` is already used")
 *         .withPlace(new FileRange(file, TextRange.of(12, 17)));
 * }
 * <!-- @formatter:on -->
 *
 * <p>The language server sends one message: the reason, then the first three places and the number of the others, for
 * example {@code the name `limit` is already used (base.conf:4:1)}. Line and column count from one.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RenameProvider
 */
@ApiStatus.Experimental
public final class RenameRefusal implements RenamePreparation, RenameResult {

    /**
     * One line for the user.
     */
    @NotNull
    private final String reason;

    /**
     * Places that are in the way, in the order in which they were added.
     */
    @NotNull
    @Unmodifiable
    private final List<FileRange> places;

    /**
     * Retains validated parts.
     *
     * @param reason one line for the user
     * @param places immutable places that are in the way
     */
    private RenameRefusal(@NotNull final String reason, @NotNull final List<FileRange> places) {
        this.reason = reason;
        this.places = places;
    }

    /**
     * Creates a refusal without places.
     *
     * @param reason one line for the user, such as {@code `max` is built in}; no secret of the file belongs in it
     * @return a refusal without places
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if {@code reason} is blank, or has a line break or another control character
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static RenameRefusal of(@NotNull final String reason) {
        Objects.requireNonNull(reason, "reason");
        return new RenameRefusal(OneLine.require("the reason of a rename refusal", reason), List.of());
    }

    /**
     * Copies the refusal with one more place that is in the way.
     *
     * <p>Every call copies the places. A few of them are enough, because an editor shows only the first ones.
     *
     * @param place a place in the requested file or in another one of the host
     * @return a copy with the place behind the others
     * @throws NullPointerException if {@code place} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public RenameRefusal withPlace(@NotNull final FileRange place) {
        Objects.requireNonNull(place, "place");
        final List<FileRange> extended = new ArrayList<>(this.places.size() + 1);
        extended.addAll(this.places);
        extended.add(place);
        return new RenameRefusal(this.reason, List.copyOf(extended));
    }

    /**
     * Returns the reason for the user.
     *
     * @return one line that is not blank
     */
    @NotNull
    @Contract(pure = true)
    public String reason() {
        return this.reason;
    }

    /**
     * Returns the places that are in the way.
     *
     * @return an unmodifiable list in the order in which the places were added, empty when no place explains the reason
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FileRange> places() {
        return this.places;
    }

    /**
     * Compares reason and places.
     *
     * @param object the value to compare
     * @return {@code true} when the reason and the places in their order are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof RenameRefusal other
                && this.reason.equals(other.reason)
                && this.places.equals(other.places));
    }

    /**
     * Hashes reason and places.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.reason.hashCode() * 31 + this.places.hashCode();
    }

    /**
     * Returns the number of places, never the reason, because the reason can repeat a name of the file.
     *
     * @return a description such as {@code RenameRefusal[2 places]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "RenameRefusal[" + this.places.size() + " places]";
    }
}
