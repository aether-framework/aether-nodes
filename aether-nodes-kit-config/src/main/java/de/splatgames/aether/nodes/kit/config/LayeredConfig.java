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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Stores normalized, sequenced definitions and resolves them into immutable configuration leaves.
 *
 * <h2>Usage</h2>
 * <p>Definitions are ordered by priority, layer rank, and insertion sequence. The default merge policy applies them in
 * ascending order, so a later definition with the greater order key wins.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configLayering :
 * final Layer system = Layer.of("system", 0);
 * final Layer user = Layer.of("user", 10);
 * final ResolvedConfig resolved = LayeredConfig.builder()
 *         .set(system, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
 *         .set(system, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
 *         .set(user, ConfigPath.of("server", "port"), IntegerValue.of(9090), null)
 *         .build()
 *         .resolve()
 *         .configOrThrow();
 * // resolved.string("server", "host")  -> localhost
 * // resolved.integer("server", "port") -> 9090
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Resolution contract</h2>
 * <p>Set tables are flattened into table markers and leaf definitions. Lists and deferred values remain leaves. Clears
 * remove lower-ordered candidates at their path and below it. Shape conflicts, incompatible values, unsupported append
 * operations, and resource-limit violations are diagnostics rather than malformed-input exceptions.
 *
 * <p>Policy prefixes are normalized like definition paths. If two prefixes normalize to the same path, the later
 * override wins. Resolution polls cancellation at entry, every 256 flattened records, and before leaf indexes 0, 256,
 * 512, and so on. Cancellation produces a partial result with {@link ConfigResolution.Completion#CANCELLED}. Exceptions
 * from a user normalizer or merge strategy propagate unchanged after the caller's diagnostic fork is joined.
 *
 * <p>The three-argument form emits through a child of the supplied collector. Its result retains what that child
 * accepted after lint policy but before parent deduplication and visibility limits. The collector must be open. Short
 * forms own and
 * finish their collector.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. Any number of independent resolutions may run concurrently when user
 * normalizers and strategies satisfy their thread-safety contracts. Builders are reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see ResolveOptions
 */
public final class LayeredConfig {

    /**
     * Key normalizer applied by the builder and every result lookup.
     */
    @NotNull
    private final KeyNormalizer normalizer;

    /**
     * Retained sequenced definitions in insertion order.
     */
    @NotNull
    private final List<Definition> definitions;

    /**
     * Number of definitions omitted by the builder's active count limit.
     */
    private final long droppedCount;

    /**
     * First definition omitted by the builder, as supplied by the caller.
     */
    @Nullable
    private final Definition firstDropped;

    /**
     * Definition limit active when the first definition was omitted, or {@code -1}.
     */
    private final int firstDroppedLimit;

    /**
     * Creates one immutable builder snapshot.
     *
     * @param normalizer the key normalizer
     * @param definitions retained definitions
     * @param droppedCount count omitted by the builder
     * @param firstDropped first omitted definition, or {@code null}
     * @param firstDroppedLimit definition limit active at the first omission, or {@code -1}
     */
    private LayeredConfig(@NotNull final KeyNormalizer normalizer,
            @NotNull final List<Definition> definitions,
            final long droppedCount,
            @Nullable final Definition firstDropped,
            final int firstDroppedLimit
    ) {
        this.normalizer = normalizer;
        this.definitions = List.copyOf(definitions);
        this.droppedCount = droppedCount;
        this.firstDropped = firstDropped;
        this.firstDroppedLimit = firstDroppedLimit;
    }

    /**
     * Creates a builder using exact, case-sensitive key identity.
     *
     * @return a new single-thread-confined builder
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Builder builder() {
        return new Builder(KeyNormalizer.exact());
    }

    /**
     * Creates a builder using a caller-supplied key normalizer.
     *
     * @param normalizer the deterministic thread-safe normalizer
     * @return a new single-thread-confined builder
     * @throws NullPointerException if {@code normalizer} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static Builder builder(@NotNull final KeyNormalizer normalizer) {
        return new Builder(Objects.requireNonNull(normalizer, "normalizer"));
    }

    /**
     * Returns retained definitions after normalization and sequencing.
     *
     * @return an unmodifiable insertion-order list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> definitions() {
        return this.definitions;
    }

    /**
     * Returns the key normalizer used by the builder and result lookups.
     *
     * @return the configured normalizer
     */
    @Contract(pure = true)
    @NotNull
    public KeyNormalizer normalizer() {
        return this.normalizer;
    }

    /**
     * Resolves with shared default options, no external cancellation, and an internally finished collector.
     *
     * @return a complete, limited, or cancelled immutable result
     * @throws NullPointerException if a deferred computation returns {@code null}
     * @throws RuntimeException if a user normalizer, strategy, or deferred computation aborts with another runtime
     * exception
     */
    @NotNull
    public ConfigResolution resolve() {
        return this.resolveOwned(ResolveOptions.defaults());
    }

    /**
     * Resolves with explicit options, no external cancellation, and an internally finished collector.
     *
     * @param options merge behavior and limits
     * @return a complete, limited, or cancelled immutable result
     * @throws NullPointerException if {@code options} is {@code null} or a deferred computation returns {@code null}
     * @throws RuntimeException if a user normalizer, strategy, or deferred computation aborts with another runtime
     * exception
     */
    @NotNull
    public ConfigResolution resolve(@NotNull final ResolveOptions options) {
        return this.resolveOwned(Objects.requireNonNull(options, "options"));
    }

    /**
     * Resolves through a fork of a caller-owned diagnostic collector.
     *
     * <p>A cancellation exception from polling or user code is converted to a cancelled result. Other user-code
     * exceptions propagate unchanged. The fork is joined on every path, including exceptional paths.
     *
     * @param options merge behavior and limits
     * @param diagnostics the open caller-owned collector
     * @param cancellation the cooperative cancellation signal
     * @return a result whose diagnostics snapshot contains this call's accepted emissions
     * @throws NullPointerException if an argument or a deferred computation result is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is not open
     * @throws RuntimeException if a user normalizer, strategy, or deferred computation aborts with another runtime
     * exception
     */
    @NotNull
    public ConfigResolution resolve(@NotNull final ResolveOptions options,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final Diagnostics fork = diagnostics.fork();
        final ConfigResolver resolver = new ConfigResolver(this, options, fork, cancellation);
        try {
            try {
                return resolver.resolve();
            } catch (final CancelledException ignored) {
                return resolver.cancelled();
            }
        } finally {
            diagnostics.join(fork);
        }
    }

    /**
     * Runs a short-form resolution and replaces the child snapshot with the finished root result.
     *
     * @param options validated resolution options
     * @return the finished owned result
     */
    @NotNull
    private ConfigResolution resolveOwned(@NotNull final ResolveOptions options) {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution = this.resolve(options, diagnostics, Cancellation.NONE);
        final DiagnosticList finished = diagnostics.finish();
        return new ConfigResolution(resolution.config(), finished, resolution.completion());
    }

    /**
     * Compares normalizer equality, retained definitions, and dropped-definition state.
     *
     * <p>Table insertion order participates because flattening preserves it for entry order and for normalized-key
     * precedence. General {@link TableValue} equality intentionally ignores that order, so this comparison examines
     * nested tables in their stored order.
     *
     * @param other the candidate value
     * @return {@code true} when both configurations have equal resolution-relevant stored state
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LayeredConfig config
                && this.droppedCount == config.droppedCount
                && this.firstDroppedLimit == config.firstDroppedLimit
                && this.normalizer.equals(config.normalizer)
                && definitionsResolveEqually(this.definitions, config.definitions)
                && definitionsResolveEqually(this.firstDropped, config.firstDropped));
    }

    /**
     * Returns a deterministic hash from all resolution-relevant stored state.
     *
     * <p>Nested table insertion order is included so configurations that can resolve to different entry orders or
     * winners do not systematically collide in hash-based caches.
     *
     * @return a hash consistent with resolution-sensitive structural equality
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.normalizer.hashCode();
        result = 31 * result + resolutionDefinitionsHash(this.definitions);
        result = 31 * result + Long.hashCode(this.droppedCount);
        result = 31 * result + this.firstDroppedLimit;
        return 31 * result + definitionResolutionHash(this.firstDropped);
    }

    /**
     * Compares two optional definitions using table-order-sensitive value equality.
     *
     * @param first the first definition, or {@code null}
     * @param second the second definition, or {@code null}
     * @return {@code true} when both definitions carry equal resolution-relevant state
     */
    private static boolean definitionsResolveEqually(@Nullable final Definition first,
            @Nullable final Definition second
    ) {
        if (first == second) {
            return true;
        }
        if (first == null || second == null) {
            return false;
        }
        return first.sequence() == second.sequence()
                && first.path().equals(second.path())
                && first.spelledPath().equals(second.spelledPath())
                && valuesResolveEqually(first.value(), second.value())
                && first.operation() == second.operation()
                && first.layer().equals(second.layer())
                && first.priority().equals(second.priority())
                && Objects.equals(first.site(), second.site())
                && Objects.equals(first.keySite(), second.keySite())
                && Objects.equals(first.valueSite(), second.valueSite())
                && Objects.equals(first.description(), second.description());
    }

    /**
     * Compares two definition lists in sequence order using table-order-sensitive value equality.
     *
     * @param first the first definition list
     * @param second the second definition list
     * @return {@code true} when every corresponding definition is resolution-equivalent
     */
    private static boolean definitionsResolveEqually(@NotNull final List<Definition> first,
            @NotNull final List<Definition> second
    ) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            if (!definitionsResolveEqually(first.get(index), second.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares value structure while retaining every table's insertion order.
     *
     * <p>The work lists avoid recursive calls for deeply nested lists and tables. List element and table-entry source
     * sites remain part of equality, matching the value model's structural equality contract.
     *
     * @param first the first value
     * @param second the second value
     * @return {@code true} when values are structurally equal with ordered table entries
     */
    private static boolean valuesResolveEqually(@NotNull final ConfigValue first,
            @NotNull final ConfigValue second
    ) {
        final Deque<ConfigValue> firstPending = new ArrayDeque<>();
        final Deque<ConfigValue> secondPending = new ArrayDeque<>();
        firstPending.push(first);
        secondPending.push(second);
        while (!firstPending.isEmpty()) {
            final ConfigValue left = firstPending.pop();
            final ConfigValue right = secondPending.pop();
            if (left instanceof final ListValue leftList) {
                if (!(right instanceof final ListValue rightList)
                        || leftList.elements().size() != rightList.elements().size()) {
                    return false;
                }
                for (int index = 0; index < leftList.elements().size(); index++) {
                    final ListValue.Element leftElement = leftList.elements().get(index);
                    final ListValue.Element rightElement = rightList.elements().get(index);
                    if (!Objects.equals(leftElement.site(), rightElement.site())) {
                        return false;
                    }
                    firstPending.push(leftElement.value());
                    secondPending.push(rightElement.value());
                }
            } else if (left instanceof final TableValue leftTable) {
                if (!(right instanceof final TableValue rightTable)
                        || leftTable.entries().size() != rightTable.entries().size()) {
                    return false;
                }
                for (int index = 0; index < leftTable.entries().size(); index++) {
                    final TableValue.Entry leftEntry = leftTable.entries().get(index);
                    final TableValue.Entry rightEntry = rightTable.entries().get(index);
                    if (!leftEntry.key().equals(rightEntry.key())
                            || !Objects.equals(leftEntry.keySite(), rightEntry.keySite())
                            || !Objects.equals(leftEntry.valueSite(), rightEntry.valueSite())) {
                        return false;
                    }
                    firstPending.push(leftEntry.value());
                    secondPending.push(rightEntry.value());
                }
            } else if (!left.equals(right)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes definition sequence order with table-order-sensitive value hashes.
     *
     * @param definitions the retained definitions
     * @return a deterministic list hash for resolution state
     */
    private static int resolutionDefinitionsHash(@NotNull final List<Definition> definitions) {
        int result = 1;
        for (final Definition definition : definitions) {
            result = 31 * result + definitionResolutionHash(definition);
        }
        return result;
    }

    /**
     * Hashes one optional definition with its table-order-sensitive value state.
     *
     * @param definition the definition, or {@code null}
     * @return a deterministic hash consistent with resolution-sensitive definition equality
     */
    private static int definitionResolutionHash(@Nullable final Definition definition) {
        return definition == null ? 0 : 31 * definition.hashCode() + resolutionValueHash(definition.value());
    }

    /**
     * Hashes one value structure while retaining every table's insertion order.
     *
     * <p>Hash parts are processed iteratively in prefix order. Ordinary value hashes already retain the scalar and
     * provenance data required by structural equality; container parts add the order that ordinary table hashes omit.
     *
     * @param value the non-null value to hash
     * @return a deterministic hash consistent with {@link #valuesResolveEqually(ConfigValue, ConfigValue)}
     */
    private static int resolutionValueHash(@NotNull final ConfigValue value) {
        final Deque<Object> pending = new ArrayDeque<>();
        pending.push(value);
        int result = 1;
        while (!pending.isEmpty()) {
            final Object part = pending.pop();
            if (part instanceof final Integer hashPart) {
                result = 31 * result + hashPart;
                continue;
            }
            final ConfigValue current = (ConfigValue) part;
            if (current instanceof final ListValue list) {
                result = 31 * result + 0x4C495354;
                result = 31 * result + list.elements().size();
                for (int index = list.elements().size() - 1; index >= 0; index--) {
                    final ListValue.Element element = list.elements().get(index);
                    pending.push(element.value());
                    pending.push(Objects.hashCode(element.site()));
                }
            } else if (current instanceof final TableValue table) {
                result = 31 * result + 0x5441424C;
                result = 31 * result + table.entries().size();
                for (int index = table.entries().size() - 1; index >= 0; index--) {
                    final TableValue.Entry entry = table.entries().get(index);
                    pending.push(entry.value());
                    pending.push(Objects.hashCode(entry.valueSite()));
                    pending.push(Objects.hashCode(entry.keySite()));
                    pending.push(entry.key().hashCode());
                }
            } else {
                result = 31 * result + (current == NullValue.INSTANCE ? 0x6E756C6C : current.hashCode());
            }
        }
        return result;
    }

    /**
     * Returns a bounded retained and dropped definition count.
     *
     * @return text such as {@code LayeredConfig[3 definitions]} or
     * {@code LayeredConfig[3 definitions, 2 dropped]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final String dropped = this.droppedCount == 0 ? "" : ", " + this.droppedCount + " dropped";
        return "LayeredConfig[" + this.definitions.size() + " definitions" + dropped + "]";
    }

    /**
     * Accumulates normalized and sequenced definitions before creating immutable configurations.
     *
     * <p>The builder starts with {@link ConfigLimits#defaults()}. A definition is retained only while its current
     * count is
     * below {@link ConfigLimits#maxDefinitions()}; later definitions are counted as dropped and consume no sequence.
     * Changing the limits affects only later calls. A replace is atomic with respect to that count: both its clear
     * and set
     * are retained or both are dropped.
     *
     * <p>{@link #defineAll(Collection)} iterates its input once. Definitions before a null element remain added.
     * Building
     * copies retained state, leaves the builder usable, and does not reset sequence numbering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see LayeredConfig
     */
    public static final class Builder {

        /**
         * Normalizer applied to each retained spelled path.
         */
        @NotNull
        private final KeyNormalizer normalizer;

        /**
         * Retained definitions in insertion order.
         */
        @NotNull
        private final List<Definition> definitions = new ArrayList<>();

        /**
         * Current count limit for future additions.
         */
        @NotNull
        private ConfigLimits limits = ConfigLimits.defaults();

        /**
         * Next sequence assigned to a retained definition.
         */
        private long nextSequence;

        /**
         * Saturating number of definitions omitted by the count limit.
         */
        private long droppedCount;

        /**
         * First omitted definition in caller-supplied form.
         */
        @Nullable
        private Definition firstDropped;

        /**
         * Definition limit active when the first omission occurred.
         */
        private int firstDroppedLimit = -1;

        /**
         * Creates an empty builder with a validated normalizer.
         *
         * @param normalizer the key normalizer
         */
        private Builder(@NotNull final KeyNormalizer normalizer) {
            this.normalizer = normalizer;
        }

        /**
         * Adds a normal-priority set definition without key/value-specific metadata.
         *
         * @param layer the source layer
         * @param path the spelled path
         * @param value the value to set
         * @param site the complete source site, or {@code null}
         * @return this builder
         * @throws NullPointerException if a non-null argument is {@code null}
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_, _, _, _ -> this")
        @NotNull
        public Builder set(@NotNull final Layer layer,
                @NotNull final ConfigPath path,
                @NotNull final ConfigValue value,
                @Nullable final Span site
        ) {
            return this.define(simpleDefinition(layer, path, value, Operation.SET, site));
        }

        /**
         * Adds a normal-priority append definition without key/value-specific metadata.
         *
         * @param layer the source layer
         * @param path the spelled path
         * @param value the value to append
         * @param site the complete source site, or {@code null}
         * @return this builder
         * @throws NullPointerException if a non-null argument is {@code null}
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_, _, _, _ -> this")
        @NotNull
        public Builder append(@NotNull final Layer layer,
                @NotNull final ConfigPath path,
                @NotNull final ConfigValue value,
                @Nullable final Span site
        ) {
            return this.define(simpleDefinition(layer, path, value, Operation.APPEND, site));
        }

        /**
         * Adds a normal-priority clear definition.
         *
         * @param layer the source layer
         * @param path the spelled path
         * @param site the complete source site, or {@code null}
         * @return this builder
         * @throws NullPointerException if {@code layer} or {@code path} is {@code null}
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_, _, _ -> this")
        @NotNull
        public Builder clear(@NotNull final Layer layer,
                @NotNull final ConfigPath path,
                @Nullable final Span site
        ) {
            return this.define(simpleDefinition(layer, path, NullValue.INSTANCE, Operation.CLEAR, site));
        }

        /**
         * Adds a consecutive clear and set as one count-limit-atomic replacement.
         *
         * @param layer the source layer
         * @param path the spelled path
         * @param value the replacement value
         * @param site the complete source site, or {@code null}
         * @return this builder
         * @throws NullPointerException if a non-null argument is {@code null}
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_, _, _, _ -> this")
        @NotNull
        public Builder replace(@NotNull final Layer layer,
                @NotNull final ConfigPath path,
                @NotNull final ConfigValue value,
                @Nullable final Span site
        ) {
            final Definition clear = simpleDefinition(layer, path, NullValue.INSTANCE, Operation.CLEAR, site);
            final Definition set = simpleDefinition(layer, path, value, Operation.SET, site);
            final int remaining = this.limits.maxDefinitions() - this.definitions.size();
            if (remaining < 2) {
                this.recordDropped(clear);
                this.recordDropped(set);
                return this;
            }
            this.retain(clear);
            this.retain(set);
            return this;
        }

        /**
         * Adds one definition after normalizing its original spelled path and assigning the next sequence.
         *
         * <p>An already sequenced definition is accepted and resequenced from {@link Definition#spelledPath()}.
         *
         * @param definition the caller-supplied definition
         * @return this builder
         * @throws NullPointerException if {@code definition} is {@code null}
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_ -> this")
        @NotNull
        public Builder define(@NotNull final Definition definition) {
            Objects.requireNonNull(definition, "definition");
            if (this.definitions.size() >= this.limits.maxDefinitions()) {
                this.recordDropped(definition);
                return this;
            }
            this.retain(definition);
            return this;
        }

        /**
         * Adds definitions in collection iteration order without indexing the caller's collection.
         *
         * @param definitions the definitions to add
         * @return this builder
         * @throws NullPointerException if {@code definitions} is {@code null}, or with message
         * {@code definitions contains null at index i} when an element is null
         * @throws IllegalStateException if the normalizer returns an invalid segment for a retained definition
         */
        @Contract("_ -> this")
        @NotNull
        public Builder defineAll(@NotNull final Collection<Definition> definitions) {
            Objects.requireNonNull(definitions, "definitions");
            int index = 0;
            for (final Definition definition : definitions) {
                if (definition == null) {
                    throw new NullPointerException("definitions contains null at index " + index);
                }
                this.define(definition);
                index++;
            }
            return this;
        }

        /**
         * Selects the count limit applied to future additions and retained by no built configuration.
         *
         * @param limits the limits whose definition count is used
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder limits(@NotNull final ConfigLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Copies retained state into a new immutable configuration.
         *
         * @return a new configuration snapshot
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public LayeredConfig build() {
            return new LayeredConfig(
                    this.normalizer,
                    this.definitions,
                    this.droppedCount,
                    this.firstDropped,
                    this.firstDroppedLimit);
        }

        /**
         * Builds the common definition shape used by convenience operations.
         *
         * @param layer the source layer
         * @param path the spelled path
         * @param value the value
         * @param operation the operation
         * @param site the complete site, or {@code null}
         * @return a new unsequenced definition
         * @throws NullPointerException if a required argument is {@code null}
         */
        @NotNull
        private static Definition simpleDefinition(@NotNull final Layer layer,
                @NotNull final ConfigPath path,
                @NotNull final ConfigValue value,
                @NotNull final Operation operation,
                @Nullable final Span site
        ) {
            return Definition.builder(
                            Objects.requireNonNull(path, "path"),
                            Objects.requireNonNull(value, "value"))
                    .operation(Objects.requireNonNull(operation, "operation"))
                    .layer(Objects.requireNonNull(layer, "layer"))
                    .priority(Priority.NORMAL)
                    .site(site)
                    .build();
        }

        /**
         * Normalizes and sequences one definition known to fit the active count limit.
         *
         * @param definition the caller-supplied definition
         */
        private void retain(@NotNull final Definition definition) {
            final ConfigPath normalized = this.normalizer.normalizePath(definition.spelledPath());
            this.definitions.add(definition.sequenced(normalized, this.nextSequence));
            this.nextSequence++;
        }

        /**
         * Records one omitted definition without assigning a sequence.
         *
         * @param definition the omitted caller-supplied definition
         */
        private void recordDropped(@NotNull final Definition definition) {
            if (this.firstDropped == null) {
                this.firstDropped = definition;
                this.firstDroppedLimit = this.limits.maxDefinitions();
            }
            if (this.droppedCount != Long.MAX_VALUE) {
                this.droppedCount++;
            }
        }
    }

    /**
     * Returns the number of definitions omitted by the builder.
     *
     * @return a non-negative saturating count
     */
    long droppedCount() {
        return this.droppedCount;
    }

    /**
     * Returns the first builder-omitted definition.
     *
     * @return the caller-supplied definition, or {@code null}
     */
    @Nullable
    Definition firstDropped() {
        return this.firstDropped;
    }

    /**
     * Returns the definition limit active at the first builder omission.
     *
     * @return the positive limit, or {@code -1} when no definition was dropped
     */
    int firstDroppedLimit() {
        return this.firstDroppedLimit;
    }
}
