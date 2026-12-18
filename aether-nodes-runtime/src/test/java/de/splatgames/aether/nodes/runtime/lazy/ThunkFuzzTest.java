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

package de.splatgames.aether.nodes.runtime.lazy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.runtime.internal.ContextAccess;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Compares byte-directed thunk graphs with an independent explicit-state reference evaluator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ThunkFuzzTest {

    /**
     * Resource directory replayed by both Jazzer and the named seed test.
     */
    @NotNull
    private static final String SEED_ROOT = "/de/splatgames/aether/nodes/runtime/lazy/"
            + "ThunkFuzzTestInputs/forcingMatchesReference/";

    @FuzzTest
    @DisplayName("forcing a bounded graph matches the explicit-state reference")
    void forcingMatchesReference(@NotNull final byte[] data) {
        runCase(data);
    }

    @Test
    @DisplayName("committed seeds reach their intended graph outcomes")
    void seededGraphsMatchReference() {
        final Observation empty = runCase(seed("empty"));
        final Observation selfCycle = runCase(seed("self-cycle"));
        final Observation mutualCycle = runCase(seed("mutual-cycle"));
        final Observation stepLimit = runCase(seed("step-limit"));
        final Observation diamond = runCase(seed("diamond"));

        assertAll(
                () -> assertThat(empty).isEqualTo(new Observation(OutcomeKind.VALUE, 0)),
                () -> assertThat(selfCycle.kind()).isEqualTo(OutcomeKind.CYCLE),
                () -> assertThat(mutualCycle.kind()).isEqualTo(OutcomeKind.CYCLE),
                () -> assertThat(stepLimit.kind()).isEqualTo(OutcomeKind.STEP_LIMIT),
                () -> assertThat(diamond).isEqualTo(new Observation(OutcomeKind.VALUE, 9)));
    }

    /**
     * Decodes and compares one bounded graph, then checks all cleanup invariants.
     *
     * @param data front-consumed graph bytes
     * @return the production observation
     */
    @NotNull
    private static Observation runCase(@NotNull final byte[] data) {
        final Input input = new Input(data);
        final int nodeCount = 1 + input.next() % 16;
        final long maxSteps = input.next() % 64;
        final int maxDepth = 1 + input.next() % 16;
        final int root = input.next() % nodeCount;
        final List<NodeSpec> specs = new ArrayList<>(nodeCount);
        for (int node = 0; node < nodeCount; node++) {
            final int steps = input.next() % 4;
            final int dependencyCount = input.next() % 5;
            final int[] dependencies = new int[dependencyCount];
            for (int index = 0; index < dependencyCount; index++) {
                dependencies[index] = input.next() % nodeCount;
            }
            specs.add(new NodeSpec(steps, dependencies));
        }

        final Observation expected = new Reference(specs, maxSteps, maxDepth).force(root);
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS
                .withMaxSteps(maxSteps)
                .withMaxCallDepth(maxDepth)
                .withCheckWindow(1);
        final ExecutionContext context = ExecutionContext.builder().limits(limits).build();
        final List<Thunk<Integer>> thunks = new ArrayList<>(nodeCount);
        for (int node = 0; node < nodeCount; node++) {
            final int nodeIndex = node;
            final NodeSpec spec = specs.get(node);
            thunks.add(Thunk.of("n" + node, null, forcingContext -> {
                for (int step = 0; step < spec.steps(); step++) {
                    forcingContext.step();
                }
                final int[] value = {nodeIndex};
                for (final int dependency : spec.dependencies()) {
                    value[0] += thunks.get(dependency).force(forcingContext);
                }
                return value[0];
            }));
        }

        final Observation actual = forceProduction(thunks, root, context);

        assertAll(
                () -> assertThat(actual).isEqualTo(expected),
                () -> assertThat(thunks).allSatisfy(thunk -> {
                    assertThat(thunk.isForcing()).isFalse();
                    assertThat(thunk.hasFailed()).isFalse();
                }),
                () -> assertThat(ContextAccess.forcing(context)).isNull(),
                () -> assertThat(context.depth()).isZero());
        return actual;
    }

    /**
     * Forces the production root and classifies the bounded abort types.
     *
     * @param thunks decoded production thunks
     * @param root root thunk index
     * @param context bounded execution context
     * @return the production observation
     */
    @NotNull
    private static Observation forceProduction(@NotNull final List<Thunk<Integer>> thunks, final int root,
                                               @NotNull final ExecutionContext context) {
        try {
            return new Observation(OutcomeKind.VALUE, thunks.get(root).force(context));
        } catch (final ThunkCycleDetected ignored) {
            return new Observation(OutcomeKind.CYCLE, 0);
        } catch (final StepLimitExceeded ignored) {
            return new Observation(OutcomeKind.STEP_LIMIT, 0);
        } catch (final CallDepthExceeded ignored) {
            return new Observation(OutcomeKind.DEPTH_LIMIT, 0);
        }
    }

    /**
     * Loads one committed raw seed without initializing Jazzer's driver implementation.
     *
     * @param name the seed file name
     * @return the seed bytes
     * @throws AssertionError if the resource is absent or unreadable
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) {
        try (InputStream stream = ThunkFuzzTest.class.getResourceAsStream(SEED_ROOT + name)) {
            if (stream == null) {
                throw new AssertionError("missing thunk fuzz seed: " + name);
            }
            return stream.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("could not read thunk fuzz seed: " + name, exception);
        }
    }

    /**
     * Front-consumes unsigned bytes and supplies zero after input exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Input {

        /**
         * Owned immutable byte snapshot.
         */
        @NotNull
        private final byte[] data;

        /**
         * Index of the next unread byte.
         */
        private int index;

        /**
         * Copies input so decoder observations cannot change during a run.
         *
         * @param data the fuzz bytes
         */
        private Input(@NotNull final byte[] data) {
            this.data = data.clone();
        }

        /**
         * Reads one unsigned byte or zero after exhaustion.
         *
         * @return a value in {@code [0, 255]}
         */
        private int next() {
            if (this.index >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.index++]);
        }
    }

    /**
     * Holds the bounded work and dependency list of one decoded graph node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeSpec {

        /**
         * Steps charged before dependencies.
         */
        private final int steps;

        /**
         * Owned dependency node indices.
         */
        @NotNull
        private final int[] dependencies;

        /**
         * Creates one immutable node specification.
         *
         * @param steps steps charged before dependencies
         * @param dependencies dependency node indices to copy
         */
        private NodeSpec(final int steps, @NotNull final int[] dependencies) {
            this.steps = steps;
            this.dependencies = dependencies.clone();
        }

        /**
         * Returns the work charged before dependencies.
         *
         * @return the step count
         */
        private int steps() {
            return this.steps;
        }

        /**
         * Returns a defensive copy of dependency indices.
         *
         * @return the copied indices
         */
        @NotNull
        private int[] dependencies() {
            return this.dependencies.clone();
        }
    }

    /**
     * Classifies the four possible bounded graph outcomes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum OutcomeKind {

        /**
         * A value completed normally.
         */
        VALUE,

        /**
         * A forcing cycle was detected.
         */
        CYCLE,

        /**
         * The explicit step limit was crossed.
         */
        STEP_LIMIT,

        /**
         * The active-call depth limit was crossed.
         */
        DEPTH_LIMIT
    }

    /**
     * Stores an outcome kind and its value when completed.
     *
     * @param kind the outcome classification
     * @param value the completed value, or zero for an abort
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Observation(@NotNull OutcomeKind kind, int value) {
    }

    /**
     * Evaluates the same graph with explicit states, depth and step counters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reference {

        /**
         * Decoded graph.
         */
        @NotNull
        private final List<NodeSpec> specs;

        /**
         * Explicit per-node state using zero pending, one forcing and two done.
         */
        @NotNull
        private final int[] states;

        /**
         * Memoized values parallel to the graph.
         */
        @NotNull
        private final int[] values;

        /**
         * Inclusive step maximum.
         */
        private final long maxSteps;

        /**
         * Active-call maximum.
         */
        private final int maxDepth;

        /**
         * Accepted explicit steps.
         */
        private long steps;

        /**
         * Active pending computations.
         */
        private int depth;

        /**
         * Creates a fresh reference evaluation.
         *
         * @param specs decoded graph
         * @param maxSteps inclusive step maximum
         * @param maxDepth active-call maximum
         */
        private Reference(@NotNull final List<NodeSpec> specs, final long maxSteps, final int maxDepth) {
            this.specs = List.copyOf(specs);
            this.states = new int[specs.size()];
            this.values = new int[specs.size()];
            this.maxSteps = maxSteps;
            this.maxDepth = maxDepth;
        }

        /**
         * Forces one root and converts the explicit abort signal to an observation.
         *
         * @param root the root node index
         * @return the reference observation
         */
        @NotNull
        private Observation force(final int root) {
            try {
                return new Observation(OutcomeKind.VALUE, this.forceNode(root));
            } catch (final ReferenceAbort abort) {
                return new Observation(abort.kind, 0);
            }
        }

        /**
         * Forces one node with explicit blackholing and finally-based unwind.
         *
         * @param node the node index
         * @return the completed value
         * @throws ReferenceAbort when cycle, step or depth limits abort evaluation
         */
        private int forceNode(final int node) {
            if (this.states[node] == 2) {
                this.step();
                return this.values[node];
            }
            if (this.states[node] == 1) {
                throw new ReferenceAbort(OutcomeKind.CYCLE);
            }
            if (this.depth >= this.maxDepth) {
                throw new ReferenceAbort(OutcomeKind.DEPTH_LIMIT);
            }
            this.depth++;
            this.states[node] = 1;
            try {
                final NodeSpec spec = this.specs.get(node);
                for (int step = 0; step < spec.steps(); step++) {
                    this.step();
                }
                final int[] value = {node};
                for (final int dependency : spec.dependencies()) {
                    value[0] += this.forceNode(dependency);
                }
                this.values[node] = value[0];
                this.states[node] = 2;
                return value[0];
            } catch (final ReferenceAbort abort) {
                this.states[node] = 0;
                throw abort;
            } finally {
                this.depth--;
            }
        }

        /**
         * Charges one explicit reference step.
         *
         * @throws ReferenceAbort when the inclusive maximum is exhausted
         */
        private void step() {
            if (this.steps >= this.maxSteps) {
                throw new ReferenceAbort(OutcomeKind.STEP_LIMIT);
            }
            this.steps++;
        }
    }

    /**
     * Carries one stackless reference abort classification.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReferenceAbort extends RuntimeException {

        /**
         * Preserves the test-only exception form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Reference outcome classification.
         */
        @NotNull
        private final OutcomeKind kind;

        /**
         * Creates one stackless control signal.
         *
         * @param kind the reference outcome
         */
        private ReferenceAbort(@NotNull final OutcomeKind kind) {
            super(null, null, false, false);
            this.kind = kind;
        }
    }
}
