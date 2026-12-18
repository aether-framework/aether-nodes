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

package de.splatgames.aether.nodes.analysis;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Represents the complete outcome of a symbol lookup.
 *
 * <p>The permitted set is closed forever, so callers may use an exhaustive pattern switch. Lookup returns one symbol,
 * an overload set, equal-precedence ambiguous candidates, a missing name with suggestions, or the first inaccessible
 * candidate when no accessible declaration exists.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisResolution :
 * final Var length = new Var(Name.of("length"), Ns.VALUE);
 * final Resolution<Var> resolution = new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
 * return switch (resolution) {
 *     case Resolution.Found<Var>(final Var symbol) -> "found " + symbol.name();
 *     case Resolution.Overloaded<Var>(final List<Var> candidates) -> "overloaded " + candidates.size();
 *     case Resolution.Ambiguous<Var>(final List<Var> candidates) -> "ambiguous " + candidates.size();
 *     case Resolution.NotFound<Var>(final Name name, final List<Var> suggestions) -> suggestions.isEmpty()
 *             ? "cannot find " + name
 *             : "cannot find " + name + ", did you mean " + suggestions.getFirst().name();
 *     case Resolution.Inaccessible<Var>(final Var symbol, final String reason) ->
 *             "cannot access " + symbol.name() + ": " + reason;
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ordering and laziness</h2>
 * Candidate lists preserve declaration or traversal order. A missing result's suggestions are best first. The
 * {@link NotFound#lazy(Name, Supplier)} factory defers suggestion computation until any list operation observes the
 * suggestions. Access through generated {@code equals}, {@code hashCode} or {@code toString} also materialises them.
 *
 * <h2>Thread safety</h2>
 * Every result is immutable and thread-safe when its symbols are thread-safe. Lazy suggestions are computed at most
 * once after a successful supplier call, even under concurrent first access.
 *
 * @param <S> the resolved symbol type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Declared
 */
public sealed interface Resolution<S extends Symbol> permits Resolution.Found, Resolution.Overloaded,
        Resolution.Ambiguous, Resolution.NotFound, Resolution.Inaccessible {

    /**
     * Records the single accessible declaration selected by lookup.
     *
     * @param <S> the resolved symbol type
     * @param symbol the selected symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Found<S extends Symbol>(@NotNull S symbol) implements Resolution<S> {

        /**
         * Rejects a null selected symbol.
         *
         * @throws NullPointerException if {@code symbol} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            Objects.requireNonNull(symbol, "symbol");
        }
    }

    /**
     * Records accessible declarations that intentionally form an overload set.
     *
     * @param <S> the resolved symbol type
     * @param candidates at least two candidates in declaration or traversal order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Overloaded<S extends Symbol>(@NotNull @Unmodifiable List<S> candidates) implements Resolution<S> {

        /**
         * Copies the overload set and enforces its minimum cardinality.
         *
         * @throws NullPointerException if {@code candidates} or one of its elements is {@code null}
         * @throws IllegalArgumentException if fewer than two candidates are supplied
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Overloaded {
            Objects.requireNonNull(candidates, "candidates");
            candidates = List.copyOf(candidates);
            if (candidates.size() < 2) {
                throw new IllegalArgumentException(
                        "overloaded resolution needs at least two candidates: " + candidates.size());
            }
        }
    }

    /**
     * Records equal-precedence candidates in a namespace that does not allow overloads.
     *
     * <p>Candidate distinctness is not checked; a resolver may preserve repeated entries without invoking user-defined
     * symbol equality quadratically.
     *
     * @param <S> the resolved symbol type
     * @param candidates at least two candidates in traversal order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ambiguous<S extends Symbol>(@NotNull @Unmodifiable List<S> candidates) implements Resolution<S> {

        /**
         * Copies the ambiguous set and enforces its minimum cardinality.
         *
         * @throws NullPointerException if {@code candidates} or one of its elements is {@code null}
         * @throws IllegalArgumentException if fewer than two candidates are supplied
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Ambiguous {
            Objects.requireNonNull(candidates, "candidates");
            candidates = List.copyOf(candidates);
            if (candidates.size() < 2) {
                throw new IllegalArgumentException(
                        "ambiguous resolution needs at least two candidates: " + candidates.size());
            }
        }
    }

    /**
     * Records a missing name and optional best-first correction candidates.
     *
     * <p>The public constructor copies an ordinary list. {@link #lazy(Name, Supplier)} stores a deferred unmodifiable
     * list whose supplier is invoked on first observation. Every mutation, including one that would otherwise leave the
     * list unchanged, throws {@link UnsupportedOperationException} without invoking the supplier. No maximum suggestion
     * count is imposed by the result value.
     *
     * @param <S> the resolved symbol type
     * @param name the exact name that lookup could not find
     * @param suggestions best-first suggestion candidates, commonly bounded by {@link NameSuggestions#DEFAULT_LIMIT}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record NotFound<S extends Symbol>(@NotNull Name name, @NotNull @Unmodifiable List<S> suggestions)
            implements Resolution<S> {

        /**
         * Rejects null components and defensively copies eager suggestion lists without forcing deferred lists.
         *
         * @throws NullPointerException if {@code name}, {@code suggestions}, or an eager list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public NotFound {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(suggestions, "suggestions");
            if (!(suggestions instanceof LazySuggestions<?>)) {
                suggestions = List.copyOf(suggestions);
            }
        }

        /**
         * Creates a missing result whose suggestions are computed on first list access.
         *
         * <p>If the supplier throws, the same exception reaches the accessing caller and a later access retries it. A
         * supplier returning {@code null} fails with {@link IllegalStateException}; a list containing {@code null}
         * fails with {@link NullPointerException}. Reentrant access while the supplier is running fails with
         * {@link IllegalStateException} rather than invoking the supplier recursively.
         *
         * @param <S> the resolved symbol type
         * @param name the exact name that lookup could not find
         * @param suggestions the supplier of a suggestion list to copy after a successful call
         * @return a new result retaining the supplier until first suggestion access
         * @throws NullPointerException if {@code name} or {@code suggestions} is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> new", pure = true)
        public static <S extends Symbol> NotFound<S> lazy(@NotNull final Name name,
                @NotNull final Supplier<? extends List<? extends S>> suggestions) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(suggestions, "suggestions");
            return new NotFound<>(name, new LazySuggestions<>(suggestions));
        }
    }

    /**
     * Records the first denied declaration when no accessible candidate exists.
     *
     * @param <S> the resolved symbol type
     * @param symbol the first inaccessible symbol in traversal order
     * @param reason the non-empty lower-case denial phrase without a trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Inaccessible<S extends Symbol>(@NotNull S symbol, @NotNull String reason) implements Resolution<S> {

        /**
         * Rejects a null symbol, a null reason or an empty reason.
         *
         * @throws NullPointerException if {@code symbol} or {@code reason} is {@code null}
         * @throws IllegalArgumentException if {@code reason} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Inaccessible {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(reason, "reason");
            if (reason.isEmpty()) {
                throw new IllegalArgumentException("inaccessible reason must not be empty");
            }
        }
    }
}
