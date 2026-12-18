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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Matches one non-delimiter token whose kind belongs to a fixed kind set.
 *
 * <p>Value equality compares the fragment name and immutable kind set. Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KindsFragment implements Fragment {

    /**
     * Stores the diagnostic and display name.
     */
    @NotNull
    private final String name;

    /**
     * Stores accepted non-delimiter kinds.
     */
    @NotNull
    private final KindSet kinds;

    /**
     * Creates a named kind-set fragment.
     *
     * @param name the non-empty fragment name
     * @param kinds the accepted kind set
     * @throws NullPointerException if {@code name} or {@code kinds} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    public KindsFragment(@NotNull final String name, @NotNull final KindSet kinds) {
        this.name = Objects.requireNonNull(name, "name");
        this.kinds = Objects.requireNonNull(kinds, "kinds");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("fragment name must not be empty");
        }
    }

    /**
     * Returns the configured fragment name.
     *
     * @return the non-empty name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Matches one accepted non-delimiter token.
     *
     * @param tokens the invocation token input
     * @param start the inclusive significant-token index
     * @param end the exclusive enclosing-group boundary
     * @param cancellation the cancellation token, unused for constant-time matching
     * @return {@code start + 1} for an accepted token, otherwise {@link Fragment#NO_MATCH}
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the input uses another kind registry
     */
    @Override
    public int match(@NotNull final TokenInput tokens,
            final int start,
            final int end,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        if (start < 0 || start >= end || end > tokens.size() - 1) {
            return Fragment.NO_MATCH;
        }
        final SyntaxKind kind = tokens.kind(start);
        if (kind.isTrivia()
                || tokens.vocabulary().isOpenBracket(kind.id())
                || tokens.vocabulary().isCloseBracket(kind.id())) {
            return Fragment.NO_MATCH;
        }
        return this.kinds.contains(kind) ? start + 1 : Fragment.NO_MATCH;
    }

    /**
     * Compares the configured name and kind set.
     *
     * @param other the candidate value
     * @return {@code true} when both fields are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof KindsFragment that
                && this.name.equals(that.name)
                && this.kinds.equals(that.kinds);
    }

    /**
     * Hashes the configured name and kind set.
     *
     * @return the value hash
     */
    @Override
    public int hashCode() {
        return 31 * this.name.hashCode() + this.kinds.hashCode();
    }

    /**
     * Returns a bounded name-only description.
     *
     * @return {@code Fragment[<name>]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Fragment[" + bounded(this.name) + ']';
    }

    /**
     * Bounds a display name without splitting a surrogate pair.
     *
     * @param value the fragment name
     * @return the original name or a 64-unit prefix followed by an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "…";
    }
}
