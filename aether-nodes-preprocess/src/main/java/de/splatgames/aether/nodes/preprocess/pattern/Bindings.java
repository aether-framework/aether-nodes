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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes immutable fragment captures from one uniquely matched pattern rule.
 *
 * <p>Names are ordered by binder pre-order. A binder's depth is the number of matcher repetitions containing it. A full
 * coordinate passed to {@link #get(String, int...)} has exactly that depth; each coordinate selects one iteration from
 * outermost to innermost. {@link #count(String, int...)} takes a shorter prefix and reports the number of iterations at
 * the next level. Out-of-range coordinate prefixes produce {@code 0} or {@code null}, not an exception.
 *
 * <p>Bindings are immutable and thread-safe when the matched token input is immutable. Implementations are supplied by
 * the matcher and cannot be implemented by applications.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MatchResult.Matched
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface Bindings {

    /**
     * Returns binder names in deterministic matcher pre-order.
     *
     * @return an unmodifiable list with one entry per binder
     */
    @NotNull
    @Unmodifiable
    List<String> names();

    /**
     * Returns the repetition depth at which a name was bound.
     *
     * @param name the name to query
     * @return the non-negative binder depth, or {@code -1} when unknown
     * @throws NullPointerException if {@code name} is {@code null}
     */
    int depth(@NotNull final String name);

    /**
     * Returns the iteration count at the next level after a coordinate prefix.
     *
     * @param name the known binder name
     * @param repetition the outer-to-inner coordinate prefix, shorter than the binder depth
     * @return the next repetition count, or {@code 0} when a coordinate is out of range
     * @throws NullPointerException if {@code name} or {@code repetition} is {@code null}
     * @throws IllegalArgumentException if the name is unknown or the prefix length is not less than its binder depth
     */
    int count(@NotNull final String name, final int @NotNull ... repetition);

    /**
     * Returns one complete captured token range.
     *
     * @param name the known binder name
     * @param repetition the full outer-to-inner coordinates, equal in length to the binder depth
     * @return the captured token slice, or {@code null} when a coordinate is out of range
     * @throws NullPointerException if {@code name} or {@code repetition} is {@code null}
     * @throws IllegalArgumentException if the name is unknown or the coordinate length differs from its binder depth
     */
    @Nullable
    TokenSlice get(@NotNull final String name, final int @NotNull ... repetition);
}
