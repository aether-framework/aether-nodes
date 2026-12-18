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

/**
 * Defines an identity-addressed source of externally supplied query inputs.
 *
 * <p>Two definitions remain distinct even when they have the same name. Inputs are normally constants and values are
 * seeded on a {@link QueryEvaluator.Builder} or loaded lazily from a stable snapshot. The batch evaluator fixes all
 * values for its lifetime and memoizes both loaded values and absence.
 *
 * <h2>Thread safety</h2>
 * Definitions are immutable and thread-safe. Their dense indices are process-wide internal details, so definitions
 * are best declared early as constants.
 *
 * @param <K> the structural input key type
 * @param <V> the input value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryEvaluator.Builder#input(InputDef, Object, Object)
 */
public final class InputDef<K, V> {

    /**
     * Process-wide dense input-definition index source.
     */
    private static final AtomicInteger NEXT_INDEX = new AtomicInteger();

    /**
     * Stable display name.
     */
    @NotNull
    private final String name;

    /**
     * Optional lazy loader.
     */
    @Nullable
    private final InputLoader<K, V> loader;

    /**
     * Incremental equivalence relation.
     */
    @NotNull
    private final BiPredicate<? super V, ? super V> equivalence;

    /**
     * Dense process-wide storage index.
     */
    private final int index;

    /**
     * Creates one definition from a validated builder snapshot.
     *
     * @param builder the reusable builder to snapshot
     */
    private InputDef(@NotNull final Builder<K, V> builder) {
        this.name = builder.name;
        this.loader = builder.loader;
        this.equivalence = builder.equivalence;
        this.index = nextIndex();
    }

    /**
     * Creates an input definition with no loader and structural equality.
     *
     * @param <K> the structural key type
     * @param <V> the input value type
     * @param name the non-blank display name, retained without trimming
     * @return a new identity-addressed input definition
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws IllegalStateException if the process has exhausted non-negative definition indices
     */
    @NotNull
    @Contract("_ -> new")
    public static <K, V> InputDef<K, V> of(@NotNull final String name) {
        return InputDef.<K, V>builder(name).build();
    }

    /**
     * Starts a reusable builder with no loader and structural equality.
     *
     * @param <K> the structural key type
     * @param <V> the input value type
     * @param name the non-blank display name, retained without trimming
     * @return a new reusable builder
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <K, V> Builder<K, V> builder(@NotNull final String name) {
        return new Builder<>(name);
    }

    /**
     * Returns the stable display name used in input errors and debugger views.
     *
     * @return the original non-blank name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the optional lazy loader.
     *
     * @return the configured loader, or {@code null} when absent keys stay absent
     */
    @Nullable
    @Contract(pure = true)
    public InputLoader<K, V> loader() {
        return this.loader;
    }

    /**
     * Compares two non-null values for incremental early cutoff.
     *
     * <p>The batch evaluator never invokes the predicate.
     *
     * @param previous the value from the earlier revision
     * @param next the newly loaded value
     * @return the configured predicate result
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public boolean equivalent(@NotNull final V previous, @NotNull final V next) {
        return this.equivalence.test(
                Objects.requireNonNull(previous, "previous"),
                Objects.requireNonNull(next, "next"));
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
     * Returns a bounded display form without invoking the loader.
     *
     * @return the input definition name
     */
    @NotNull
    @Override
    public String toString() {
        return "InputDef[" + this.name + "]";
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
            throw new IllegalStateException("too many input definitions");
        }
        return result;
    }

    /**
     * Configures one immutable input definition and may build independent definitions repeatedly.
     *
     * <p>A builder is mutable and confined to one thread. Each {@link #build()} snapshots its current settings and
     * allocates a distinct identity and index.
     *
     * @param <K> the structural key type
     * @param <V> the input value type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see InputDef#builder(String)
     */
    public static final class Builder<K, V> {

        /**
         * Validated display name.
         */
        @NotNull
        private final String name;

        /**
         * Mutable optional loader setting.
         */
        @Nullable
        private InputLoader<K, V> loader;

        /**
         * Mutable incremental equivalence setting.
         */
        @NotNull
        private BiPredicate<? super V, ? super V> equivalence = Objects::equals;

        /**
         * Starts one reusable builder.
         *
         * @param name the non-blank display name
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        private Builder(@NotNull final String name) {
            final String checked = Objects.requireNonNull(name, "name");
            if (checked.isBlank()) {
                throw new IllegalArgumentException("an input name must not be blank");
            }
            this.name = checked;
        }

        /**
         * Selects the value relation used by an incremental evaluator for early cutoff.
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
         * Selects the lazy loader used after seeded values have been consulted.
         *
         * @param loader the non-null stable-snapshot loader
         * @return this reusable builder
         * @throws NullPointerException if {@code loader} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<K, V> loader(@NotNull final InputLoader<K, V> loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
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
        public InputDef<K, V> build() {
            return new InputDef<>(this);
        }
    }
}
