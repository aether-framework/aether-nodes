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

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Ranks symbol names for deterministic “did you mean” suggestions.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisSuggestions :
 * final Var length = new Var(Name.of("length"), Ns.VALUE);
 * final Var left = new Var(Name.of("left"), Ns.VALUE);
 * final List<Var> ranked = NameSuggestions.rank(Name.of("lenght"), List.of(length, left));
 * return String.join(", ", ranked.stream().map(symbol -> symbol.name().text()).toList());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ordering</h2>
 * Candidates are stably sorted by exact {@link Name} order before bounded edit-distance ranking. Results are therefore
 * independent of caller order across distinct names. Equal names retain the first symbol from caller iteration order,
 * and only that symbol appears. Results are best first, contain at most the requested limit and are unmodifiable. The
 * caller selects the relevant namespace and syntax context and decides whether exact-name matches are candidates.
 *
 * <h2>Performance and thread safety</h2>
 * Ranking takes {@code O(n log n)} name comparisons plus at most {@code n} bounded distance computations. Each distance
 * computation uses strings of at most 256 UTF-16 units and three rows of at most 257 integers. The methods are pure and
 * thread-safe when {@link Symbol#name()} is pure. They iterate caller-held in-memory candidates and do not accept
 * cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EditDistance#rank(String, Iterable, java.util.function.Function, int)
 */
public final class NameSuggestions {

    /**
     * Default maximum number of returned suggestions.
     */
    public static final int DEFAULT_LIMIT = 3;

    /**
     * Prevents construction of the static ranking container.
     */
    private NameSuggestions() {
    }

    /**
     * Ranks candidates using {@link #DEFAULT_LIMIT}.
     *
     * @param <S> the candidate symbol type
     * @param target the unresolved target name
     * @param candidates symbols eligible to be suggested
     * @return an unmodifiable best-first list of at most three distinct-name candidates
     * @throws NullPointerException if {@code target}, {@code candidates}, or a candidate is {@code null}
     * @throws IllegalStateException if a candidate returns {@code null} from {@link Symbol#name()}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static <S extends Symbol> List<S> rank(@NotNull final Name target,
            @NotNull final Iterable<? extends S> candidates) {
        return rank(target, candidates, DEFAULT_LIMIT);
    }

    /**
     * Ranks candidates by bounded edit distance after deterministic exact-name sorting.
     *
     * <p>The method delegates typo thresholds, ASCII-case handling and sorted-word fallback to
     * {@link EditDistance#rank(String, Iterable, java.util.function.Function, int)} without applying another threshold.
     *
     * @param <S> the candidate symbol type
     * @param target the unresolved target name
     * @param candidates symbols eligible to be suggested
     * @param limit the maximum result count from zero to 64
     * @return an unmodifiable best-first list of at most {@code limit} distinct-name candidates
     * @throws NullPointerException if {@code target}, {@code candidates}, or a candidate is {@code null}
     * @throws IllegalArgumentException if {@code limit} is outside {@code 0..64}
     * @throws IllegalStateException if a candidate returns {@code null} from {@link Symbol#name()}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static <S extends Symbol> List<S> rank(@NotNull final Name target,
            @NotNull final Iterable<? extends S> candidates,
            @Range(from = 0, to = 64) final int limit) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(candidates, "candidates");
        if (limit < 0 || limit > 64) {
            throw new IllegalArgumentException("suggestion limit must be in 0..64: " + limit);
        }
        final List<Named<S>> named = new ArrayList<>();
        for (final S candidate : candidates) {
            Objects.requireNonNull(candidate, "candidate");
            final Name name = candidate.name();
            if (name == null) {
                throw new IllegalStateException(candidate.getClass().getName() + " returned null from name()");
            }
            named.add(new Named<>(name, candidate));
        }
        named.sort(Comparator.comparing(Named::name));
        final List<Named<S>> ranked = EditDistance.rank(
                target.text(), named, entry -> entry.name().text(), limit);
        final List<S> result = new ArrayList<>(ranked.size());
        for (final Named<S> entry : ranked) {
            result.add(entry.symbol());
        }
        return List.copyOf(result);
    }

    /**
     * Pairs a validated name with its symbol so sorting and ranking call the user accessor only once.
     *
     * @param <S> the symbol type
     * @param name the cached non-null symbol name
     * @param symbol the non-null candidate symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Named<S extends Symbol>(@NotNull Name name, @NotNull S symbol) {
    }
}
