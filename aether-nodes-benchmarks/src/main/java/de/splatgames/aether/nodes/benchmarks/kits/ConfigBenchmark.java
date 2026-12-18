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

package de.splatgames.aether.nodes.benchmarks.kits;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.schema.ConfigSchema;
import de.splatgames.aether.nodes.kit.config.schema.ValidationResult;
import de.splatgames.aether.nodes.kit.config.schema.ValueType;
import de.splatgames.aether.nodes.kit.config.schema.ValueTypes;
import de.splatgames.aether.nodes.kit.config.suggest.NameSuggester;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures configuration layering, deferred forcing, schema validation and name suggestion.
 * Each nested state prepares only the workload consumed by its benchmark method, so fixture construction remains
 * outside the measured operation. The scores are microseconds per operation. Dividing the
 * {@link #resolveLastWins(LastWins)} score by {@link LastWins#lastWinsDefinitions} gives microseconds per definition;
 * dividing the
 * {@link #validateExhaustive(Validation)} score by {@code tables * 100} gives microseconds per checked entry.
 *
 * <p>Prepared states are read-only after their setup methods complete and are safe for concurrent benchmark
 * invocations. Setup itself is confined to the JMH lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayeredConfig
 * @see ConfigSchema
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ConfigBenchmark {

    /**
     * Layers used cyclically by the deterministic resolution workloads.
     */
    @NotNull
    private static final Layer[] LAYERS = {
            Layer.of("system", 0),
            Layer.of("user", 10),
            Layer.of("project", 20)
    };

    /**
     * Enumeration spellings used by the exhaustive schema workload.
     */
    @NotNull
    private static final String[] CHOICES = {"red", "green", "blue"};

    /**
     * Creates benchmark state for JMH.
     */
    public ConfigBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Resolves a three-layer workload through the default last-wins merge policy.
     *
     * @param state prepared layered definitions
     * @return complete configuration resolution
     */
    @Benchmark
    @NotNull
    public ConfigResolution resolveLastWins(@NotNull final LastWins state) {
        return state.config().resolve();
    }

    /**
     * Resolves agreeing layers through the unify merge policy without constructing conflict diagnostics.
     *
     * @param state prepared agreeing definitions and resolve options
     * @return complete configuration resolution
     */
    @Benchmark
    @NotNull
    public ConfigResolution resolveUnify(@NotNull final Unify state) {
        return state.config().resolve(state.options());
    }

    /**
     * Resolves and forces the longest deferred chain accepted by the default configuration limits.
     *
     * @param state prepared deferred chain
     * @return complete configuration resolution
     */
    @Benchmark
    @NotNull
    public ConfigResolution forceDeferredChain(@NotNull final DeferredChain state) {
        return state.config().resolve();
    }

    /**
     * Validates every value in a complete table schema.
     *
     * @param state prepared schema and resolved configuration
     * @return validation result that accounts for every declared entry
     */
    @Benchmark
    @NotNull
    public ValidationResult validateExhaustive(@NotNull final Validation state) {
        return state.schema().validate(state.config());
    }

    /**
     * Searches a fixed candidate set for either a close name or an unrelated miss.
     *
     * @param state prepared candidates and lookup spelling
     * @return the closest candidate, or {@code null} when no candidate is sufficiently similar
     */
    @Benchmark
    @Nullable
    public String suggest(@NotNull final Suggestion state) {
        return NameSuggester.bestMatch(state.lookup, state.candidates());
    }

    /**
     * Builds three layers whose repeated paths either agree or carry increasing values.
     *
     * @param definitions number of definitions spread cyclically over the layers
     * @param agreeing whether each occurrence of a repeated path receives the same value
     * @return immutable layered configuration
     * @throws IllegalArgumentException if {@code definitions} is negative
     */
    @NotNull
    static LayeredConfig layered(final int definitions, final boolean agreeing) {
        requireNonNegative("definitions", definitions);
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < definitions; index++) {
            final int leaf = index / 3;
            final ConfigPath path = ConfigPath.of("section_" + leaf % 100, "key_" + leaf);
            final long value = agreeing ? leaf : index;
            builder.set(LAYERS[index % LAYERS.length], path, IntegerValue.of(value), null);
        }
        return builder.build();
    }

    /**
     * Builds an ascending chain of deferred leaves ending in one integer literal.
     * Target paths are allocated while the fixture is built rather than while it is forced.
     *
     * @param depth number of deferred links before the terminal literal
     * @return immutable layered configuration containing {@code depth + 1} leaves
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    static LayeredConfig chain(final int depth) {
        requireNonNegative("depth", depth);
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < depth; index++) {
            final ConfigPath path = ConfigPath.of("chain", "k" + index);
            final ConfigPath target = ConfigPath.of("chain", "k" + (index + 1));
            builder.set(
                    Layer.DEFAULT,
                    path,
                    DeferredValue.of(context -> {
                        final ConfigValue value = context.lookup(target);
                        return value == null ? UnknownValue.of("missing chain link") : value;
                    }),
                    null);
        }
        builder.set(
                Layer.DEFAULT,
                ConfigPath.of("chain", "k" + depth),
                IntegerValue.of(42),
                null);
        return builder.build();
    }

    /**
     * Builds a schema containing one hundred typed keys in each named table.
     *
     * @param tables number of tables to declare
     * @return immutable exhaustive schema
     * @throws IllegalArgumentException if {@code tables} is negative
     */
    @NotNull
    static ConfigSchema schema(final int tables) {
        requireNonNegative("tables", tables);
        final ConfigSchema.Builder builder = ConfigSchema.builder();
        for (int tableIndex = 0; tableIndex < tables; tableIndex++) {
            builder.table("section_" + tableIndex, table -> {
                for (int keyIndex = 0; keyIndex < 100; keyIndex++) {
                    final ValueType type = switch (keyIndex % 4) {
                        case 0 -> ValueTypes.integer(0, 1_000_000);
                        case 1 -> ValueTypes.string();
                        case 2 -> ValueTypes.bool();
                        default -> ValueTypes.oneOf("red", "green", "blue");
                    };
                    table.key("key_" + keyIndex, type);
                }
            });
        }
        return builder.build();
    }

    /**
     * Builds a resolved configuration with one matching value for every key produced by {@link #schema(int)}.
     *
     * @param tables number of complete tables to populate
     * @return resolved configuration with no diagnostics
     * @throws IllegalArgumentException if {@code tables} is negative
     */
    @NotNull
    static ResolvedConfig valid(final int tables) {
        requireNonNegative("tables", tables);
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int tableIndex = 0; tableIndex < tables; tableIndex++) {
            for (int keyIndex = 0; keyIndex < 100; keyIndex++) {
                final ConfigValue value = switch (keyIndex % 4) {
                    case 0 -> IntegerValue.of(tableIndex * 100L + keyIndex);
                    case 1 -> StringValue.of("value_" + keyIndex);
                    case 2 -> BooleanValue.of((tableIndex + keyIndex) % 2 == 0);
                    default -> StringValue.of(CHOICES[(tableIndex + keyIndex) % CHOICES.length]);
                };
                builder.set(
                        Layer.DEFAULT,
                        ConfigPath.of("section_" + tableIndex, "key_" + keyIndex),
                        value,
                        null);
            }
        }
        return builder.build().resolve().configOrThrow();
    }

    /**
     * Produces the deterministic candidate corpus also generated by
     * {@code NameSuggesterTest.generatedName} in the configuration kit tests. The cross-reference keeps the duplicated
     * formula discoverable without exposing a test-only generator as framework API.
     *
     * @return one thousand distinct candidate names in generation order
     */
    @NotNull
    static @Unmodifiable List<String> names() {
        final List<String> names = new ArrayList<>(1_000);
        for (int index = 0; index < 1_000; index++) {
            long value = (index * 2_654_435_761L + 12_345L) & 0xFFFF_FFFFL;
            final StringBuilder name = new StringBuilder("key_");
            for (int character = 0; character < 8; character++) {
                name.append((char) ('a' + value % 26));
                value /= 26;
            }
            names.add(name.toString());
        }
        return List.copyOf(names);
    }

    /**
     * Rejects a negative fixture size with its parameter name and value.
     *
     * @param name parameter name for the failure message
     * @param value candidate fixture size
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
    }

    /**
     * Holds the last-wins layered-resolution workload.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #resolveLastWins(LastWins)
     */
    @State(Scope.Benchmark)
    public static class LastWins {

        /**
         * Number of definitions spread over three layers.
         */
        @Param({"100000"})
        public int lastWinsDefinitions;

        /**
         * Layered configuration prepared for resolution.
         */
        @NotNull
        private LayeredConfig config = layered(0, false);

        /**
         * Creates benchmark state for JMH.
         */
        public LastWins() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the configured last-wins workload.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.config = layered(this.lastWinsDefinitions, false);
        }

        /**
         * Returns the prepared layered configuration for the benchmark and smoke test.
         *
         * @return prepared layered configuration
         */
        @NotNull
        LayeredConfig config() {
            return this.config;
        }
    }

    /**
     * Holds the agreeing-layer workload and its unify policy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #resolveUnify(Unify)
     */
    @State(Scope.Benchmark)
    public static class Unify {

        /**
         * Number of agreeing definitions spread over three layers.
         */
        @Param({"10000"})
        public int unifyDefinitions;

        /**
         * Layered configuration prepared for resolution.
         */
        @NotNull
        private LayeredConfig config = layered(0, true);

        /**
         * Resolve options carrying the unify policy.
         */
        @NotNull
        private ResolveOptions options = ResolveOptions.defaults();

        /**
         * Creates benchmark state for JMH.
         */
        public Unify() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the agreeing workload and its unify options.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.config = layered(this.unifyDefinitions, true);
            this.options = ResolveOptions.builder()
                    .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                    .build();
        }

        /**
         * Returns the prepared layered configuration.
         *
         * @return prepared agreeing layered configuration
         */
        @NotNull
        LayeredConfig config() {
            return this.config;
        }

        /**
         * Returns the unify options used by the measured resolution.
         *
         * @return prepared resolve options
         */
        @NotNull
        ResolveOptions options() {
            return this.options;
        }
    }

    /**
     * Holds the bounded deferred-forcing workload.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #forceDeferredChain(DeferredChain)
     */
    @State(Scope.Benchmark)
    public static class DeferredChain {

        /**
         * Number of deferred links before the terminal literal.
         */
        @Param({"128"})
        public int depth;

        /**
         * Layered chain prepared for resolution.
         */
        @NotNull
        private LayeredConfig config = chain(0);

        /**
         * Creates benchmark state for JMH.
         */
        public DeferredChain() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the configured deferred chain.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.config = chain(this.depth);
        }

        /**
         * Returns the prepared deferred chain.
         *
         * @return prepared layered configuration
         */
        @NotNull
        LayeredConfig config() {
            return this.config;
        }
    }

    /**
     * Holds a complete schema and matching resolved values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #validateExhaustive(Validation)
     */
    @State(Scope.Benchmark)
    public static class Validation {

        /**
         * Number of tables, each containing one hundred keys.
         */
        @Param({"100"})
        public int tables;

        /**
         * Schema prepared for validation.
         */
        @NotNull
        private ConfigSchema schema = ConfigBenchmark.schema(0);

        /**
         * Resolved configuration prepared for validation.
         */
        @NotNull
        private ResolvedConfig config = valid(0);

        /**
         * Creates benchmark state for JMH.
         */
        public Validation() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Builds the configured schema and its complete matching configuration.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.schema = ConfigBenchmark.schema(this.tables);
            this.config = valid(this.tables);
        }

        /**
         * Returns the prepared schema.
         *
         * @return complete schema
         */
        @NotNull
        ConfigSchema schema() {
            return this.schema;
        }

        /**
         * Returns the matching resolved configuration.
         *
         * @return complete resolved configuration
         */
        @NotNull
        ResolvedConfig config() {
            return this.config;
        }
    }

    /**
     * Holds one suggestion query and the fixed candidate corpus.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see #suggest(Suggestion)
     */
    @State(Scope.Benchmark)
    public static class Suggestion {

        /**
         * Lookup spelling, covering a close match and an unrelated miss.
         */
        @Param({"key_aclfjufa", "zzzzzzzzzzzz"})
        @NotNull
        public String lookup = "";

        /**
         * Candidate names prepared once per trial.
         */
        @NotNull
        private List<String> candidates = List.of();

        /**
         * Creates benchmark state for JMH.
         */
        public Suggestion() {
            // JMH creates benchmark state through the public no-argument constructor.
        }

        /**
         * Copies the deterministic candidate corpus for this trial.
         */
        @Setup(Level.Trial)
        public void setUp() {
            this.candidates = List.copyOf(names());
        }

        /**
         * Returns the immutable suggestion candidates.
         *
         * @return immutable candidate names
         */
        @NotNull
        @Unmodifiable
        List<String> candidates() {
            return this.candidates;
        }
    }
}
