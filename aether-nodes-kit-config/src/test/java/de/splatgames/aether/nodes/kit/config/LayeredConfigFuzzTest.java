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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredComputation;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ForceContext;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded definition decoding, layered resolution, provenance partitions, and repeatability.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LayeredConfigFuzzTest {

    /**
     * Small path-segment vocabulary.
     */
    @NotNull
    private static final String[] SEGMENTS = {"a", "b", "c", "Server", "Port", "plugins"};

    /**
     * Empty-configuration replay seed.
     */
    private static final byte[] EMPTY_SEED = {0, 0, 0};

    /**
     * Replay seed containing one set table.
     */
    private static final byte[] TABLE_SEED = {1, 0, 0, 0, 0, 0, 1, 6, 0, 1, 2, 5, 0, 0};

    /**
     * Replay seed selecting unify over two conflicting integers.
     */
    private static final byte[] CONFLICT_SEED = {
            2,
            0, 0, 0, 0, 0, 1, 2, 1,
            0, 0, 0, 0, 0, 1, 2, 2,
            3, 0
    };

    /**
     * Replay seed containing two deferred definitions that look each other up.
     */
    private static final byte[] DEFERRED_CYCLE_SEED = {
            2,
            0, 0, 0, 0, 0, 0, 7, 0, 1, 1, 0,
            0, 0, 1, 0, 0, 0, 7, 0, 0, 2, 0,
            0, 0
    };

    @FuzzTest
    void resolvesArbitraryDefinitions(@NotNull final byte[] input) {
        final Decoded decoded = decode(input);
        verify(decoded);
    }

    @Test
    @DisplayName("replay seed recipes reach empty table unify-conflict and deferred-cycle shapes")
    void seedRecipesReachExpectedShapes() {
        final Decoded empty = decode(EMPTY_SEED);
        final Decoded table = decode(TABLE_SEED);
        final Decoded conflict = decode(CONFLICT_SEED);
        final Decoded deferredCycle = decode(DEFERRED_CYCLE_SEED);
        final ConfigResolution tableResult = table.config().resolve(table.options());
        final ConfigResolution conflictResult = conflict.config().resolve(conflict.options());
        final ConfigResolution cycleResult = deferredCycle.config().resolve(deferredCycle.options());

        assertAll(
                () -> assertThat(empty.config().definitions()).isEmpty(),
                () -> assertThat(table.config().definitions().getFirst().value()).isInstanceOf(TableValue.class),
                () -> assertThat(tableResult.config().entries()).isNotEmpty(),
                () -> assertThat(conflictResult.diagnostics().codeIds()).containsExactly("AN1020"),
                () -> assertThat(conflictResult.config().value(ConfigPath.of("a")))
                        .isInstanceOf(UnknownValue.class),
                () -> assertThat(cycleResult.diagnostics().codeIds()).containsExactly("AN1023"));
        verify(empty);
        verify(table);
        verify(conflict);
        verify(deferredCycle);
    }

    /**
     * Resolves one decoded case twice and checks bounded invariants.
     *
     * @param decoded fuzz-decoded configuration and options
     */
    private static void verify(@NotNull final Decoded decoded) {
        decoded.tracker().reset();
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final ConfigResolution first = decoded.config().resolve(
                decoded.options(), firstDiagnostics, Cancellation.NONE);
        final DiagnosticList firstFinished = firstDiagnostics.finish();
        assertInvocationContracts(first, decoded.tracker());

        decoded.tracker().reset();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final ConfigResolution second = decoded.config().resolve(
                decoded.options(), secondDiagnostics, Cancellation.NONE);
        final DiagnosticList secondFinished = secondDiagnostics.finish();
        assertInvocationContracts(second, decoded.tracker());

        assertThat(first.config()).isEqualTo(second.config());
        assertThat(first.diagnostics().all()).containsExactlyElementsOf(second.diagnostics().all());
        assertThat(firstFinished.all()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG);
        assertThat(secondFinished.all()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG);

        final java.util.HashSet<ConfigPath> paths = new java.util.HashSet<>();
        for (final ResolvedEntry entry : first.config().entries()) {
            assertThat(paths.add(entry.path())).isTrue();
            final ConfigProvenance provenance = entry.provenance();
            final IdentityHashMap<Definition, Boolean> contributors = new IdentityHashMap<>();
            for (final Definition contributor : provenance.contributors()) {
                assertThat(contributors.put(contributor, Boolean.TRUE)).isNull();
            }
            assertThat(contributors).containsKey(provenance.winner());
            for (final Definition overridden : provenance.overridden()) {
                assertThat(contributors).doesNotContainKey(overridden);
            }
        }
    }

    /**
     * Checks that tracked computations ran once at most and never belonged only to overridden provenance.
     *
     * @param resolution completed fuzz resolution
     * @param tracker per-resolution invocation tracker
     */
    private static void assertInvocationContracts(@NotNull final ConfigResolution resolution,
            @NotNull final InvocationTracker tracker
    ) {
        tracker.assertAtMostOnce();
        for (final ResolvedEntry entry : resolution.config().entries()) {
            for (final Definition overridden : entry.provenance().overridden()) {
                assertThat(tracker.wasDefinitionInvoked(overridden)).isFalse();
            }
        }
    }

    /**
     * Decodes bounded input front-first without a fuzz-provider implementation.
     *
     * @param bytes arbitrary input bytes
     * @return a bounded configuration and policy
     */
    @NotNull
    private static Decoded decode(@NotNull final byte[] bytes) {
        final InvocationTracker tracker = new InvocationTracker();
        final FuzzInput input = new FuzzInput(bytes, tracker);
        final LayeredConfig.Builder builder = LayeredConfig.builder(KeyNormalizer.asciiLowerCase());
        final int count = input.unsigned() % 65;
        for (int index = 0; index < count; index++) {
            final Operation operation = operation(input.unsigned());
            final ConfigPath path = input.path();
            final Layer layer = Layer.of("layer-" + input.unsigned() % 3, input.signed() % 3);
            final Priority priority = priority(input.unsigned());
            final ConfigValue value = operation == Operation.CLEAR ? NullValue.INSTANCE : input.value();
            builder.define(Definition.builder(path, value)
                    .operation(operation)
                    .layer(layer)
                    .priority(priority)
                    .build());
        }
        MergePolicy policy = MergePolicy.of(strategy(input.unsigned()));
        final int overrides = input.unsigned() % 4;
        for (int index = 0; index < overrides; index++) {
            policy = policy.with(input.path(), strategy(input.unsigned()));
        }
        final boolean forceDeferred = (input.unsigned() & 1) == 0;
        return new Decoded(builder.build(), ResolveOptions.builder()
                .mergePolicy(policy)
                .forceDeferred(forceDeferred)
                .build(), tracker);
    }

    /**
     * Selects an operation from one byte without depending on enum declaration order.
     *
     * @param choice unsigned selector
     * @return a set, append, or clear operation
     */
    @NotNull
    private static Operation operation(final int choice) {
        return switch (choice % 3) {
            case 0 -> Operation.SET;
            case 1 -> Operation.APPEND;
            default -> Operation.CLEAR;
        };
    }

    /**
     * Selects a priority from one byte.
     *
     * @param choice unsigned selector
     * @return a built-in or normal priority
     */
    @NotNull
    private static Priority priority(final int choice) {
        return switch (choice % 4) {
            case 0 -> Priority.LOWEST;
            case 1 -> Priority.NORMAL;
            case 2 -> Priority.FORCE;
            default -> Priority.of(choice % 7 - 3);
        };
    }

    /**
     * Selects one built-in strategy.
     *
     * @param choice unsigned selector
     * @return shared strategy singleton
     */
    @NotNull
    private static MergeStrategy strategy(final int choice) {
        return switch (choice % 4) {
            case 0 -> MergeStrategy.lastWins();
            case 1 -> MergeStrategy.accumulate();
            case 2 -> MergeStrategy.priorities();
            default -> MergeStrategy.unify();
        };
    }

    /**
     * Holds one decoded case.
     *
     * @param config bounded layered configuration
     * @param options bounded merge options
     * @param tracker deferred-computation invocation tracker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decoded(@NotNull LayeredConfig config,
            @NotNull ResolveOptions options,
            @NotNull InvocationTracker tracker
    ) {

        /**
         * Validates decoded state.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Decoded {
            Objects.requireNonNull(config, "config");
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(tracker, "tracker");
        }
    }

    /**
     * Tracks each generated computation by definition and computation identity for one resolution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InvocationTracker {

        /**
         * Invocation counts grouped by definition identity and then computation identity.
         */
        @NotNull
        private final IdentityHashMap<Definition, IdentityHashMap<DeferredComputation, Integer>> invocations =
                new IdentityHashMap<>();

        /**
         * Creates an empty tracker.
         */
        private InvocationTracker() {
        }

        /**
         * Clears state before another resolution of the decoded configuration.
         */
        private void reset() {
            this.invocations.clear();
        }

        /**
         * Records one generated computation invocation.
         *
         * @param definition active definition identity
         * @param computation active computation identity
         */
        private void record(@NotNull final Definition definition,
                @NotNull final DeferredComputation computation
        ) {
            final IdentityHashMap<DeferredComputation, Integer> byComputation =
                    this.invocations.computeIfAbsent(definition, ignored -> new IdentityHashMap<>());
            byComputation.merge(computation, 1, Integer::sum);
        }

        /**
         * Checks that no generated computation ran twice for one definition.
         */
        private void assertAtMostOnce() {
            for (final IdentityHashMap<DeferredComputation, Integer> byComputation : this.invocations.values()) {
                assertThat(byComputation.values()).allMatch(count -> count == 1);
            }
        }

        /**
         * Reports whether any generated computation ran for a definition.
         *
         * @param definition exact definition identity
         * @return {@code true} when an invocation was recorded
         */
        private boolean wasDefinitionInvoked(@NotNull final Definition definition) {
            return this.invocations.containsKey(definition);
        }
    }

    /**
     * Wraps one generated computation and records its invocation identity.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackedComputation implements DeferredComputation {

        /**
         * Shared per-resolution tracker.
         */
        @NotNull
        private final InvocationTracker tracker;

        /**
         * Bounded generated computation body.
         */
        @NotNull
        private final Function<ForceContext, ConfigValue> body;

        /**
         * Creates a tracked generated computation.
         *
         * @param tracker invocation tracker
         * @param body generated body
         * @throws NullPointerException if an argument is {@code null}
         */
        private TrackedComputation(@NotNull final InvocationTracker tracker,
                @NotNull final Function<ForceContext, ConfigValue> body
        ) {
            this.tracker = Objects.requireNonNull(tracker, "tracker");
            this.body = Objects.requireNonNull(body, "body");
        }

        /**
         * Records and runs the generated body.
         *
         * @param context active forcing context
         * @return generated non-null value
         * @throws NullPointerException if {@code context} or the generated result is {@code null}
         */
        @Override
        @NotNull
        public ConfigValue compute(@NotNull final ForceContext context) {
            Objects.requireNonNull(context, "context");
            this.tracker.record(context.definition(), this);
            return Objects.requireNonNull(this.body.apply(context), "generated computation returned null");
        }
    }

    /**
     * Consumes arbitrary bytes in forward order and returns zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzInput {

        /**
         * Immutable input bytes.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Per-resolution deferred-computation invocation tracker.
         */
        @NotNull
        private final InvocationTracker tracker;

        /**
         * Next unread offset.
         */
        private int offset;

        /**
         * Snapshots input bytes.
         *
         * @param bytes arbitrary input
         * @param tracker deferred-computation tracker
         */
        private FuzzInput(@NotNull final byte[] bytes, @NotNull final InvocationTracker tracker) {
            this.bytes = bytes.clone();
            this.tracker = Objects.requireNonNull(tracker, "tracker");
        }

        /**
         * Consumes an unsigned byte.
         *
         * @return a value from zero through 255, or zero after exhaustion
         */
        private int unsigned() {
            return Byte.toUnsignedInt(this.next());
        }

        /**
         * Consumes a signed byte.
         *
         * @return a value from -128 through 127, or zero after exhaustion
         */
        private int signed() {
            return this.next();
        }

        /**
         * Builds a path of one through four vocabulary segments.
         *
         * @return a non-empty configuration path
         */
        @NotNull
        private ConfigPath path() {
            final int depth = 1 + this.unsigned() % 4;
            final List<String> segments = new ArrayList<>(depth);
            for (int index = 0; index < depth; index++) {
                segments.add(SEGMENTS[this.unsigned() % SEGMENTS.length]);
            }
            return ConfigPath.of(segments);
        }

        /**
         * Builds one shallow value, including lists and tables.
         *
         * @return a bounded immutable value
         */
        @NotNull
        private ConfigValue value() {
            return switch (this.unsigned() % 8) {
                case 0 -> NullValue.INSTANCE;
                case 1 -> BooleanValue.of((this.unsigned() & 1) != 0);
                case 2 -> IntegerValue.of(this.signed());
                case 3 -> StringValue.of("v" + this.unsigned());
                case 4 -> UnknownValue.of("unknown-" + this.unsigned());
                case 5 -> this.list();
                case 6 -> this.table();
                default -> this.deferred();
            };
        }

        /**
         * Builds a tracked deferred lookup with an optional second deferred frame.
         *
         * @return a bounded deferred value
         */
        @NotNull
        private DeferredValue deferred() {
            final ConfigPath path = this.path();
            final long fallback = this.signed();
            final boolean nested = (this.unsigned() & 1) != 0;
            final DeferredComputation terminal = new TrackedComputation(this.tracker, context -> {
                final ConfigValue lookedUp = context.lookup(path);
                return lookedUp == null ? IntegerValue.of(fallback) : lookedUp;
            });
            final DeferredComputation computation = nested
                    ? new TrackedComputation(this.tracker, context -> DeferredValue.of(terminal))
                    : terminal;
            return DeferredValue.of(computation);
        }

        /**
         * Builds a list with up to three scalar elements.
         *
         * @return a shallow list
         */
        @NotNull
        private ListValue list() {
            final int count = this.unsigned() % 4;
            final List<ConfigValue> values = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                values.add(this.scalar());
            }
            return ListValue.of(values.toArray(ConfigValue[]::new));
        }

        /**
         * Builds a table with one through three unique keys.
         *
         * @return a shallow table
         */
        @NotNull
        private TableValue table() {
            final int count = 1 + this.unsigned() % 3;
            final TableValue.Builder builder = TableValue.builder();
            for (int index = 0; index < count; index++) {
                final String key = SEGMENTS[this.unsigned() % SEGMENTS.length] + index;
                builder.put(key, this.scalar());
            }
            return builder.build();
        }

        /**
         * Builds a scalar value for a shallow container.
         *
         * @return an immutable scalar
         */
        @NotNull
        private ConfigValue scalar() {
            return switch (this.unsigned() % 5) {
                case 0 -> NullValue.INSTANCE;
                case 1 -> BooleanValue.of((this.unsigned() & 1) != 0);
                case 2 -> IntegerValue.of(this.signed());
                case 3 -> StringValue.of("v" + this.unsigned());
                default -> UnknownValue.of("unknown-" + this.unsigned());
            };
        }

        /**
         * Consumes one byte or returns zero at end of input.
         *
         * @return the next byte
         */
        private byte next() {
            if (this.offset >= this.bytes.length) {
                return 0;
            }
            final byte value = this.bytes[this.offset];
            this.offset++;
            return value;
        }
    }
}
