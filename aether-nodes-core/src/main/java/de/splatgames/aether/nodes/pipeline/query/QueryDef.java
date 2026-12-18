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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Defines an identity-addressed memoized function from structural keys to immutable values.
 *
 * <p>Two definitions remain distinct even when they have the same name and provider. A definition is normally a
 * {@code static final} constant initialized with a method reference; a lambda cannot name the constant being
 * initialized.
 * Every dependency read inside the provider goes through its {@link QueryContext} so the evaluator records it.
 *
 * <p>Keys must not themselves be arrays. A record containing an array is accepted, but record equality then compares
 * that component by array identity; a structural collection such as {@link java.util.List} is normally preferable.
 * Descriptions are bounded and used in cycle and failure reports. The default description invokes the key's
 * {@link Object#toString()} method and therefore propagates a throwable from a broken implementation.
 *
 * <h2>Value equivalence</h2>
 * Incremental evaluators use {@link #equivalent(Object, Object)} for early cutoff when {@link #backdates()} is true.
 * {@link Builder#noBackdate()} always makes values non-equivalent for that purpose and is required for span-bearing or
 * otherwise revision-specific values. The configured relation separately decides fixpoint convergence in the batch and
 * incremental engines, including after backdating is disabled.
 *
 * <h2>Thread safety</h2>
 * Definitions are immutable and thread-safe. Their dense indices are process-wide internal details. Creating a
 * definition late with a large index can make a newly used evaluator grow a proportionally large table array, which is
 * another reason to declare definitions as constants.
 *
 * @param <K> the structural key type
 * @param <V> the immutable result type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator
 */
public final class QueryDef<K, V> {

    /**
     * Maximum UTF-16 units copied from a default key rendering.
     */
    private static final int KEY_TEXT_LIMIT = 200;

    /**
     * Maximum UTF-16 units copied from the complete description.
     */
    private static final int DESCRIPTION_LIMIT = 512;

    /**
     * Process-wide dense query-definition index source.
     */
    private static final AtomicInteger NEXT_INDEX = new AtomicInteger();

    /**
     * Stable display name.
     */
    @NotNull
    private final String name;

    /**
     * Provider invoked on a cache miss.
     */
    @NotNull
    private final QueryFunction<K, V> function;

    /**
     * Strategy selected when this definition heads a cycle.
     */
    @NotNull
    private final CycleStrategy<K, V> cycleStrategy;

    /**
     * Incremental equivalence relation.
     */
    @NotNull
    private final BiPredicate<? super V, ? super V> equivalence;

    /**
     * Whether an equivalent value may be backdated by an incremental evaluator.
     */
    private final boolean backdates;

    /**
     * Optional bounded-description source.
     */
    @Nullable
    private final Function<? super K, String> description;

    /**
     * Dense process-wide storage index.
     */
    private final int index;

    /**
     * Creates one definition from a validated builder snapshot.
     *
     * @param builder the reusable builder to snapshot
     */
    private QueryDef(@NotNull final Builder<K, V> builder) {
        this.name = builder.name;
        this.function = builder.function;
        this.cycleStrategy = builder.cycleStrategy;
        this.equivalence = builder.equivalence;
        this.backdates = builder.backdates;
        this.description = builder.description;
        this.index = nextIndex();
    }

    /**
     * Creates a definition with failing cycle handling, structural equality and backdating enabled.
     *
     * @param <K> the structural key type
     * @param <V> the immutable result type
     * @param name the non-blank display name, retained without trimming
     * @param function the provider invoked on a memo miss
     * @return a new identity-addressed definition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws IllegalStateException if the process has exhausted non-negative definition indices
     */
    @NotNull
    @Contract("_, _ -> new")
    public static <K, V> QueryDef<K, V> of(@NotNull final String name,
                                           @NotNull final QueryFunction<K, V> function) {
        return QueryDef.<K, V>builder(name, function).build();
    }

    /**
     * Starts a reusable builder with failing cycle handling, structural equality and backdating enabled.
     *
     * @param <K> the structural key type
     * @param <V> the immutable result type
     * @param name the non-blank display name, retained without trimming
     * @param function the provider invoked on a memo miss
     * @return a new reusable builder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static <K, V> Builder<K, V> builder(@NotNull final String name,
                                               @NotNull final QueryFunction<K, V> function) {
        return new Builder<>(name, function);
    }

    /**
     * Returns the stable display name used in descriptions and diagnostics.
     *
     * @return the original non-blank name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the provider invoked for a key without a published memo.
     *
     * @return the configured provider
     */
    @NotNull
    @Contract(pure = true)
    public QueryFunction<K, V> function() {
        return this.function;
    }

    /**
     * Returns the strategy selected when the definition heads a dependency cycle.
     *
     * @return the configured strategy, failing by default
     */
    @NotNull
    @Contract(pure = true)
    public CycleStrategy<K, V> cycleStrategy() {
        return this.cycleStrategy;
    }

    /**
     * Reports whether an incremental evaluator may reuse the earlier revision of an equivalent value.
     *
     * @return {@code true} by default; {@code false} after {@link Builder#noBackdate()}
     */
    @Contract(pure = true)
    public boolean backdates() {
        return this.backdates;
    }

    /**
     * Compares two non-null values for incremental early cutoff.
     *
     * <p>A non-backdating definition returns {@code false} for every pair, even when its configured predicate would
     * return {@code true}. The configured relation still decides fixpoint convergence in the batch evaluator, including
     * after {@link Builder#noBackdate()}.
     *
     * @param previous the value from the earlier revision
     * @param next the newly computed value
     * @return the configured predicate result when backdating is enabled; otherwise {@code false}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public boolean equivalent(@NotNull final V previous, @NotNull final V next) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(next, "next");
        return this.backdates && this.equivalence.test(previous, next);
    }

    /**
     * Applies the configured value relation to fixpoint assumptions regardless of incremental backdating.
     * Incremental query engines use this relation to decide fixpoint convergence; providers and hosts never call it.
     *
     * @param assumed the assumption used for the completed iteration
     * @param next the assumption selected for the next iteration
     * @return the configured predicate result
     * @throws NullPointerException if an argument is {@code null}
     */
    @ApiStatus.Internal
    public boolean fixpointEquivalent(@NotNull final V assumed, @NotNull final V next) {
        Objects.requireNonNull(assumed, "assumed");
        Objects.requireNonNull(next, "next");
        return this.equivalence.test(assumed, next);
    }

    /**
     * Produces the bounded description used by cycle reports, traces and failures.
     *
     * <p>A configured function is truncated after 512 UTF-16 units. The default is {@code name(keyText)}, with key
     * text truncated after 200 UTF-16 units. Cuts never split a surrogate pair, and an overlong value gains
     * {@code "..."}. A key whose {@code toString()} returns {@code null} is rendered as {@code "?"}.
     *
     * @param key the non-null key to describe
     * @return a non-null description of at most 515 UTF-16 units
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalStateException if a configured description function returns {@code null}
     * @throws RuntimeException if key rendering or the configured function throws
     */
    @NotNull
    public String describe(@NotNull final K key) {
        Objects.requireNonNull(key, "key");
        final String result;
        if (this.description == null) {
            final String raw = key.toString();
            final String text = raw == null ? "?" : truncate(raw, KEY_TEXT_LIMIT);
            result = this.name + "(" + text + ")";
        } else {
            result = this.description.apply(key);
            if (result == null) {
                throw new IllegalStateException(
                        "the description function of query \"" + this.name + "\" returned null");
            }
        }
        return truncate(result, DESCRIPTION_LIMIT);
    }

    /**
     * Returns the dense process-wide storage index.
     *
     * <p>The value is internal and has no stable meaning across process runs.
     *
     * @return a non-negative storage index
     */
    @ApiStatus.Internal
    @Contract(pure = true)
    public int index() {
        return this.index;
    }

    /**
     * Returns a bounded display form without invoking the provider.
     *
     * @return the definition name
     */
    @NotNull
    @Override
    public String toString() {
        return "QueryDef[" + this.name + "]";
    }

    /**
     * Truncates text without leaving an unmatched high surrogate at the cut.
     *
     * @param text the source text
     * @param limit the maximum retained UTF-16 units
     * @return the original value when it fits, otherwise a bounded value ending in an ellipsis
     */
    @NotNull
    private static String truncate(@NotNull final String text, final int limit) {
        if (text.length() <= limit) {
            return text;
        }
        int cut = limit;
        if (Character.isHighSurrogate(text.charAt(limit - 1))
                && Character.isLowSurrogate(text.charAt(limit))) {
            cut--;
        }
        return text.substring(0, cut) + "...";
    }

    /**
     * Allocates one non-negative dense process-wide index.
     *
     * @return the allocated index
     * @throws IllegalStateException if the process has exhausted non-negative indices
     */
    private static int nextIndex() {
        final int result = NEXT_INDEX.getAndIncrement();
        if (result < 0) {
            throw new IllegalStateException("too many query definitions");
        }
        return result;
    }

    /**
     * Configures one immutable query definition and may build independent definitions repeatedly.
     *
     * <p>A builder is mutable and confined to one thread. Each {@link #build()} snapshots its current settings and
     * allocates a distinct identity and index.
     *
     * @param <K> the structural key type
     * @param <V> the immutable result type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see QueryDef#builder(String, QueryFunction)
     */
    public static final class Builder<K, V> {

        /**
         * Validated display name.
         */
        @NotNull
        private final String name;

        /**
         * Validated provider.
         */
        @NotNull
        private final QueryFunction<K, V> function;

        /**
         * Mutable cycle strategy setting.
         */
        @NotNull
        private CycleStrategy<K, V> cycleStrategy = CycleStrategy.fail();

        /**
         * Mutable incremental equivalence setting.
         */
        @NotNull
        private BiPredicate<? super V, ? super V> equivalence = Objects::equals;

        /**
         * Mutable backdating setting.
         */
        private boolean backdates = true;

        /**
         * Mutable optional description setting.
         */
        @Nullable
        private Function<? super K, String> description;

        /**
         * Starts one reusable builder.
         *
         * @param name the non-blank display name
         * @param function the non-null provider
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        private Builder(@NotNull final String name, @NotNull final QueryFunction<K, V> function) {
            this.name = requireName(name);
            this.function = Objects.requireNonNull(function, "function");
        }

        /**
         * Selects cycle handling for cycles headed by the built definition.
         *
         * @param strategy the non-null cycle strategy
         * @return this reusable builder
         * @throws NullPointerException if {@code strategy} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<K, V> cycleStrategy(@NotNull final CycleStrategy<K, V> strategy) {
            this.cycleStrategy = Objects.requireNonNull(strategy, "strategy");
            return this;
        }

        /**
         * Selects the value relation used for incremental early cutoff and fixpoint convergence.
         *
         * <p>{@link #noBackdate()} disables only incremental equivalence; fixpoint iteration continues to apply the
         * configured relation.
         *
         * @param equivalence the non-null relation
         * @return this reusable builder
         * @throws NullPointerException if {@code equivalence} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<K, V> equivalence(@NotNull final BiPredicate<? super V, ? super V> equivalence) {
            this.equivalence = Objects.requireNonNull(equivalence, "equivalence");
            return this;
        }

        /**
         * Disables revision backdating and incremental equivalence without changing fixpoint convergence.
         *
         * @return this reusable builder
         */
        @NotNull
        @Contract("-> this")
        public Builder<K, V> noBackdate() {
            this.backdates = false;
            return this;
        }

        /**
         * Selects the description source used in reports and tracing.
         *
         * @param description the non-null description function
         * @return this reusable builder
         * @throws NullPointerException if {@code description} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<K, V> describe(@NotNull final Function<? super K, String> description) {
            this.description = Objects.requireNonNull(description, "description");
            return this;
        }

        /**
         * Creates a new identity-addressed definition from the current settings.
         *
         * @return a new immutable definition
         * @throws IllegalStateException if the process has exhausted non-negative definition indices
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public QueryDef<K, V> build() {
            return new QueryDef<>(this);
        }

        /**
         * Validates a definition name without normalizing whitespace.
         *
         * @param name the candidate name
         * @return the original non-blank name
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        @NotNull
        private static String requireName(@NotNull final String name) {
            final String checked = Objects.requireNonNull(name, "name");
            if (checked.isBlank()) {
                throw new IllegalArgumentException("a query name must not be blank");
            }
            return checked;
        }
    }
}
