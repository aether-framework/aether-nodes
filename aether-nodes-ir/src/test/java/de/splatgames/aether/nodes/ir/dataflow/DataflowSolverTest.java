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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.Edge;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies forward, backward, bounded, cancellable and malformed-CFG dataflow solving.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowSolverTest {

    @Test
    @DisplayName("backward liveness maps live block parameters to both predecessor arguments")
    void solvesBackwardLivenessOnDiamond() {
        final Cfg<DfInst> cfg = DfPrograms.diamond();

        final DataflowResult<DenseBits> result = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertAll(
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(result.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(new BlockId(0))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockStart(new BlockId(1))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(new BlockId(1))).isEqualTo(DenseBits.of(2)),
                () -> assertThat(result.atBlockStart(new BlockId(2))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(new BlockId(2))).isEqualTo(DenseBits.of(3)),
                () -> assertThat(result.atBlockStart(new BlockId(3))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(new BlockId(3))).isEqualTo(DenseBits.empty()));
    }

    @Test
    @DisplayName("liveness substitutes simultaneously live parameters as a parallel copy")
    void substitutesLiveParametersAsParallelCopy() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId target = cfg.addBlock();
        final ValueId firstParameter = cfg.addParameter(target);
        final ValueId secondParameter = cfg.addParameter(target);
        final ValueId argument = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Jump(new BlockCall(target, List.of(secondParameter, argument))));
        cfg.append(target, new DfInst.Return(firstParameter));

        final DenseBits contribution = new LivenessAnalysis().edge(
                cfg,
                new Edge(cfg.entry(), 0, target),
                DenseBits.of(firstParameter.index(), secondParameter.index()));

        assertThat(contribution).isEqualTo(DenseBits.of(secondParameter.index(), argument.index()));
    }

    @Test
    @DisplayName("backward block-start hooks report a post-hook state without changing predecessor edge input")
    void retainsPreHookStateForBackwardEdges() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        final ValueId source = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Jump(new BlockCall(target, List.of(source))));
        cfg.append(target, new DfInst.Return(parameter));

        final DataflowResult<DenseBits> result = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertAll(
                () -> assertThat(result.atBlockStart(target)).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(cfg.entry())).isEqualTo(DenseBits.of(source.index())));
    }

    @Test
    @DisplayName("forward reaching definitions join both diamond arms in deterministic order")
    void solvesForwardReachingDefinitionsOnDiamond() {
        final Cfg<DfInst> cfg = DfPrograms.diamond();

        final DataflowResult<DenseBits> result = DataflowSolver.solve(cfg, new ReachingDefinitions());

        assertAll(
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(result.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.empty()),
                () -> assertThat(result.atBlockEnd(new BlockId(0))).isEqualTo(DenseBits.of(1)),
                () -> assertThat(result.atBlockStart(new BlockId(1))).isEqualTo(DenseBits.of(1)),
                () -> assertThat(result.atBlockEnd(new BlockId(1))).isEqualTo(DenseBits.of(1, 2)),
                () -> assertThat(result.atBlockStart(new BlockId(2))).isEqualTo(DenseBits.of(1)),
                () -> assertThat(result.atBlockEnd(new BlockId(2))).isEqualTo(DenseBits.of(1, 3)),
                () -> assertThat(result.atBlockStart(new BlockId(3))).isEqualTo(DenseBits.of(1, 2, 3)),
                () -> assertThat(result.atBlockEnd(new BlockId(3))).isEqualTo(DenseBits.of(0, 1, 2, 3)));
    }

    @Test
    @DisplayName("constant propagation makes the loop-carried value non-constant and preserves the invariant one")
    void solvesConstantPropagationOnLoop() {
        final Cfg<DfInst> cfg = DfPrograms.loop();

        final DataflowResult<ConstantPropagation.State> result =
                DataflowSolver.solve(cfg, new ConstantPropagation());
        final ConstantPropagation.State header = result.atBlockStart(new BlockId(1));

        assertAll(
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(header.isOverdefined(new ValueId(0))).isTrue(),
                () -> assertThat(header.constant(new ValueId(3))).isEqualTo(1));
    }

    @Test
    @DisplayName("effective widening converges while the identity widening reaches the visit cap")
    void appliesWideningAtLoopHeaders() {
        final Cfg<DfInst> cfg = DfPrograms.selfLoop();
        final DataflowOptions options = DataflowOptions.defaults()
                .withWidenAfter(3)
                .withMaxBlockVisits(50);

        final DataflowResult<Integer> widened = DataflowSolver.solve(cfg, new CounterAnalysis(true), options);
        final DataflowResult<Integer> unbounded = DataflowSolver.solve(cfg, new CounterAnalysis(false), options);

        assertAll(
                () -> assertThat(widened.converged()).isTrue(),
                () -> assertThat(widened.blockVisits()).isLessThan(50L),
                () -> assertThat(unbounded.converged()).isFalse(),
                () -> assertThat(unbounded.blockVisits()).isEqualTo(50L));
    }

    @Test
    @DisplayName("widening starts after the configured number of header visits")
    void startsWideningAfterConfiguredHeaderVisits() {
        final CounterAnalysis analysis = new CounterAnalysis(false);
        final DataflowOptions options = DataflowOptions.defaults()
                .withWidenAfter(3)
                .withMaxBlockVisits(10);

        DataflowSolver.solve(DfPrograms.selfLoop(), analysis, options);

        assertThat(analysis.widenedNextStates()).startsWith(6);
    }

    @Test
    @DisplayName("visit cap stops before a second block visit")
    void stopsExactlyAtVisitCap() {
        final DataflowResult<DenseBits> result = DataflowSolver.solve(
                DfPrograms.diamond(),
                new ReachingDefinitions(),
                DataflowOptions.defaults().withMaxBlockVisits(1));

        assertAll(
                () -> assertThat(result.converged()).isFalse(),
                () -> assertThat(result.blockVisits()).isOne(),
                () -> assertThat(result.blockVisitLimit()).isOne());
    }

    @Test
    @DisplayName("unreachable blocks are not transferred and return the bottom identity")
    void excludesUnreachableBlocks() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final BlockId unreachable = cfg.addBlock();
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new DfInst.Const(1)));
        cfg.append(cfg.entry(), new DfInst.Return(value));
        cfg.append(unreachable, new DfInst.Use(value));
        final DenseBits bottom = DenseBits.empty();

        final DataflowResult<DenseBits> result = DataflowSolver.solve(cfg, new ReachingDefinitions());

        assertAll(
                () -> assertThat(result.isReachable(unreachable)).isFalse(),
                () -> assertThat(result.atBlockStart(unreachable)).isSameAs(bottom),
                () -> assertThat(result.atBlockEnd(unreachable)).isSameAs(bottom));
    }

    @Test
    @DisplayName("a reachable removed target is analysed as an empty block")
    void acceptsReachableRemovedTarget() {
        final Cfg<DfInst> cfg = DfPrograms.deadTarget();
        final BlockId removed = new BlockId(1);

        final DataflowResult<DenseBits> forward = DataflowSolver.solve(cfg, new ReachingDefinitions());
        final DataflowResult<DenseBits> backward = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertAll(
                () -> assertThat(forward.isReachable(removed)).isTrue(),
                () -> assertThat(forward.atBlockStart(removed)).isEqualTo(DenseBits.of(0)),
                () -> assertThat(forward.atBlockEnd(removed)).isEqualTo(DenseBits.of(0)),
                () -> assertThat(backward.atBlockEnd(removed)).isEqualTo(DenseBits.empty()));
    }

    @Test
    @DisplayName("open blocks act as forward sinks and backward boundary blocks")
    void acceptsOpenBlock() {
        final Cfg<DfInst> cfg = DfPrograms.open();

        final DataflowResult<DenseBits> forward = DataflowSolver.solve(cfg, new ReachingDefinitions());
        final DataflowResult<DenseBits> backward = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertAll(
                () -> assertThat(forward.converged()).isTrue(),
                () -> assertThat(forward.blockVisits()).isOne(),
                () -> assertThat(forward.atBlockStart(cfg.entry())).isEqualTo(DenseBits.empty()),
                () -> assertThat(backward.atBlockEnd(cfg.entry())).isEqualTo(DenseBits.empty()));
    }

    @Test
    @DisplayName("parallel arms to one target invoke edge hooks with both successor indices")
    void preservesParallelEdgeOccurrences() {
        final CountingAnalysis analysis = new CountingAnalysis(Direction.BACKWARD);

        DataflowSolver.solve(DfPrograms.parallelEdges(), analysis);
        final List<String> edges = analysis.events().stream()
                .filter(event -> event.startsWith("edge "))
                .toList();

        assertThat(edges).contains(
                "edge bb0:0->bb1",
                "edge bb0:1->bb1");
    }

    @Test
    @DisplayName("a back edge into entry is joined with the forward boundary")
    void joinsEntryBackEdgeWithBoundary() {
        final DataflowResult<DenseBits> result =
                DataflowSolver.solve(DfPrograms.selfLoop(), new ReachingDefinitions());

        assertAll(
                () -> assertThat(result.converged()).isTrue(),
                () -> assertThat(result.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.of(0)));
    }

    @Test
    @DisplayName("irreducible and nested loops converge with deterministic literal entry states")
    void solvesLoopShapes() {
        final DataflowResult<DenseBits> irreducible =
                DataflowSolver.solve(DfPrograms.irreducible(), new LivenessAnalysis());
        final DataflowResult<DenseBits> nested =
                DataflowSolver.solve(DfPrograms.nestedLoop(), new LivenessAnalysis());

        assertAll(
                () -> assertThat(irreducible.converged()).isTrue(),
                () -> assertThat(irreducible.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.empty()),
                () -> assertThat(irreducible.atBlockEnd(new BlockId(0))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(irreducible.atBlockStart(new BlockId(1))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(irreducible.atBlockEnd(new BlockId(1))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(irreducible.atBlockStart(new BlockId(2))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(irreducible.atBlockEnd(new BlockId(2))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.converged()).isTrue(),
                () -> assertThat(nested.atBlockStart(new BlockId(0))).isEqualTo(DenseBits.empty()),
                () -> assertThat(nested.atBlockEnd(new BlockId(0))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockStart(new BlockId(1))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockEnd(new BlockId(1))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockStart(new BlockId(2))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockEnd(new BlockId(2))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockStart(new BlockId(3))).isEqualTo(DenseBits.of(0)),
                () -> assertThat(nested.atBlockEnd(new BlockId(3))).isEqualTo(DenseBits.of(0)));
    }

    @Test
    @DisplayName("instruction states name the same program point in both directions")
    void retainsBeforeInstructionStates() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        final InstId constant = cfg.append(cfg.entry(), new DfInst.Const(1));
        final ValueId value = cfg.result(constant);
        final InstId use = cfg.append(cfg.entry(), new DfInst.Use(value));
        final InstId returned = cfg.append(cfg.entry(), new DfInst.Return(value));
        final DataflowOptions options = DataflowOptions.defaults().withInstructionStates(true);

        final DataflowResult<DenseBits> forward =
                DataflowSolver.solve(cfg, new ReachingDefinitions(), options);
        final DataflowResult<DenseBits> backward =
                DataflowSolver.solve(cfg, new LivenessAnalysis(), options);

        assertAll(
                () -> assertThat(forward.beforeInstruction(constant)).isEqualTo(DenseBits.empty()),
                () -> assertThat(forward.beforeInstruction(use)).isEqualTo(DenseBits.of(0)),
                () -> assertThat(forward.beforeInstruction(returned)).isEqualTo(DenseBits.of(0)),
                () -> assertThat(backward.beforeInstruction(constant)).isEqualTo(DenseBits.empty()),
                () -> assertThat(backward.beforeInstruction(use)).isEqualTo(DenseBits.of(0)),
                () -> assertThat(backward.beforeInstruction(returned)).isEqualTo(DenseBits.of(0)));
    }

    @Test
    @DisplayName("instruction state queries explain how to enable retention")
    void omitsInstructionStatesByDefault() {
        final Cfg<DfInst> cfg = DfPrograms.diamond();
        final DataflowResult<DenseBits> result = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertThatThrownBy(() -> result.beforeInstruction(new InstId(0)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("instruction states were not kept; use DataflowOptions.withInstructionStates(true)");
    }

    @Test
    @DisplayName("once-per-solve hooks and the empty-CFG sequence are exact")
    void callsInitialHooksExactlyOnce() {
        final CountingAnalysis analysis = new CountingAnalysis(Direction.FORWARD);

        DataflowSolver.solve(DfPrograms.open(), analysis);

        assertAll(
                () -> assertThat(analysis.nameCalls()).isOne(),
                () -> assertThat(analysis.directionCalls()).isOne(),
                () -> assertThat(analysis.bottomCalls()).isOne(),
                () -> assertThat(analysis.boundaryCalls()).isOne(),
                () -> assertThat(analysis.events()).containsExactly(
                        "name", "direction", "bottom", "boundary", "start bb0"));
    }

    @Test
    @DisplayName("diamond hook order joins predecessor contributions by successor occurrence")
    void callsDiamondHooksInLiteralDeterministicOrder() {
        final CountingAnalysis analysis = new CountingAnalysis(Direction.FORWARD);

        DataflowSolver.solve(DfPrograms.diamond(), analysis);

        assertThat(analysis.events()).containsExactly(
                "name",
                "direction",
                "bottom",
                "boundary",
                "start bb0",
                "transfer inst0",
                "transfer inst1",
                "edge bb0:1->bb2",
                "start bb2",
                "transfer inst4",
                "transfer inst5",
                "edge bb0:0->bb1",
                "start bb1",
                "transfer inst2",
                "transfer inst3",
                "edge bb1:0->bb3",
                "edge bb2:0->bb3",
                "join",
                "start bb3",
                "transfer inst6");
    }

    @Test
    @DisplayName("solver rejects required null arguments")
    void rejectsNullArguments() {
        final Cfg<DfInst> cfg = DfPrograms.open();
        final DataflowAnalysis<DfInst, DenseBits> analysis = new ReachingDefinitions();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DataflowSolver.solve((Cfg<DfInst>) null, analysis)),
                () -> assertThatNullPointerException().isThrownBy(() -> DataflowSolver.solve(cfg, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DataflowSolver.solve(cfg, analysis, null)));
    }

    @Test
    @DisplayName("every nullable analysis hook result names its hook in the failure")
    void rejectsNullHookResults() {
        assertAll(
                () -> assertNullHook(NullHook.BOTTOM, "bottom"),
                () -> assertNullHook(NullHook.BOUNDARY, "boundary"),
                () -> assertNullHook(NullHook.JOIN, "join"),
                () -> assertNullHook(NullHook.EDGE, "edge"),
                () -> assertNullHook(NullHook.TRANSFER, "transfer"),
                () -> assertNullHook(NullHook.BLOCK_START, "atBlockStart"),
                () -> assertNullHook(NullHook.WIDEN, "widen"));
    }

    @Test
    @DisplayName("analysis mutation is reported after the hook returns")
    void rejectsMutationDuringSolve() {
        final Cfg<DfInst> cfg = Cfg.create(DfInsts.INSTANCE);
        cfg.append(cfg.entry(), new DfInst.Const(1));

        assertThatExceptionOfType(ConcurrentModificationException.class)
                .isThrownBy(() -> DataflowSolver.solve(cfg, new MutatingAnalysis()))
                .withMessageContaining("CFG changed during dataflow analysis");
    }

    @Test
    @DisplayName("already-cancelled solving stops before the first transfer")
    void checksCancellationBeforeFirstVisit() {
        final CountingAnalysis analysis = new CountingAnalysis(Direction.FORWARD);
        final DataflowOptions options = DataflowOptions.defaults().withCancellation(() -> true);

        assertThatExceptionOfType(CancelledException.class)
                .isThrownBy(() -> DataflowSolver.solve(DfPrograms.diamond(), analysis, options));
        assertThat(analysis.events()).noneMatch(event -> event.startsWith("transfer "));
    }

    @Test
    @DisplayName("large solves poll cancellation during graph traversal and fixpoint visits")
    void pollsCancellationDuringLongRun() {
        final Cfg<DfInst> cfg = DfPrograms.linear(2_500);
        final CountingCancellation cancellation = new CountingCancellation(Long.MAX_VALUE);
        final DataflowOptions options = DataflowOptions.defaults().withCancellation(cancellation);

        final DataflowResult<DenseBits> result =
                DataflowSolver.solve(cfg, new ReachingDefinitions(), options);

        assertAll(
                () -> assertThat(result.blockVisits()).isGreaterThanOrEqualTo(2_500L),
                () -> assertThat(cancellation.polls()).isGreaterThanOrEqualTo(result.blockVisits() / 1_024L));
    }

    @Test
    @DisplayName("repeated solves produce identical states and visit counts")
    void solvingIsDeterministic() {
        final Cfg<DfInst> cfg = DfPrograms.loop();

        final DataflowResult<DenseBits> first = DataflowSolver.solve(cfg, new LivenessAnalysis());
        final DataflowResult<DenseBits> second = DataflowSolver.solve(cfg, new LivenessAnalysis());

        assertThat(second.blockVisits()).isEqualTo(first.blockVisits());
        for (final BlockId block : cfg.blocks()) {
            assertAll(
                    () -> assertThat(second.atBlockStart(block)).isEqualTo(first.atBlockStart(block)),
                    () -> assertThat(second.atBlockEnd(block)).isEqualTo(first.atBlockEnd(block)));
        }
    }

    /**
     * Asserts that one configured null hook fails with its hook name.
     *
     * @param hook the hook that returns null
     * @param name the hook-name fragment expected in the message
     */
    private static void assertNullHook(@NotNull final NullHook hook, @NotNull final String name) {
        final DataflowOptions options = DataflowOptions.defaults()
                .withWidenAfter(1)
                .withMaxBlockVisits(10);
        assertThatNullPointerException()
                .isThrownBy(() -> DataflowSolver.solve(DfPrograms.selfLoop(), new NullHookAnalysis(hook), options))
                .withMessageContaining(name);
    }

    /**
     * Names one user hook whose null return is under test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NullHook {
        /**
         * Bottom-state hook.
         */
        BOTTOM,
        /**
         * Boundary-state hook.
         */
        BOUNDARY,
        /**
         * Join hook.
         */
        JOIN,
        /**
         * Edge hook.
         */
        EDGE,
        /**
         * Transfer hook.
         */
        TRANSFER,
        /**
         * Block-start hook.
         */
        BLOCK_START,
        /**
         * Widening hook.
         */
        WIDEN
    }

    /**
     * Returns null from exactly one configured hook.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullHookAnalysis implements DataflowAnalysis<DfInst, DenseBits> {

        /**
         * Hook configured to violate the non-null result contract.
         */
        @NotNull
        private final NullHook hook;

        /**
         * Creates one violating analysis.
         *
         * @param hook the hook that returns null
         */
        private NullHookAnalysis(@NotNull final NullHook hook) {
            this.hook = hook;
        }

        /**
         * Returns the fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String name() {
            return "null-hook";
        }

        /**
         * Selects forward flow.
         *
         * @return {@link Direction#FORWARD}
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.FORWARD;
        }

        /**
         * Returns bottom or the configured null violation.
         *
         * @return bottom or {@code null}
         */
        @NotNull
        @Override
        public DenseBits bottom() {
            return this.hook == NullHook.BOTTOM ? null : DenseBits.empty();
        }

        /**
         * Returns boundary or the configured null violation.
         *
         * @return boundary or {@code null}
         */
        @NotNull
        @Override
        public DenseBits boundary() {
            return this.hook == NullHook.BOUNDARY ? null : DenseBits.empty();
        }

        /**
         * Returns a union or the configured null violation.
         *
         * @param a the first state
         * @param b the second state
         * @return a union or {@code null}
         */
        @NotNull
        @Override
        public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
            return this.hook == NullHook.JOIN ? null : a.union(b);
        }

        /**
         * Returns the state or the configured null violation.
         *
         * @param cfg the analysed CFG
         * @param instruction the visited instruction
         * @param state the current state
         * @return the state or {@code null}
         */
        @NotNull
        @Override
        public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
                @NotNull final InstId instruction,
                @NotNull final DenseBits state) {
            return this.hook == NullHook.TRANSFER ? null : state.with(instruction.index());
        }

        /**
         * Returns the state or the configured null violation.
         *
         * @param cfg the analysed CFG
         * @param block the visited block
         * @param state the current state
         * @return the state or {@code null}
         */
        @NotNull
        @Override
        public DenseBits atBlockStart(@NotNull final Cfg<DfInst> cfg,
                @NotNull final BlockId block,
                @NotNull final DenseBits state) {
            return this.hook == NullHook.BLOCK_START ? null : state;
        }

        /**
         * Returns the state or the configured null violation.
         *
         * @param cfg the analysed CFG
         * @param edge the crossed edge
         * @param state the current state
         * @return the state or {@code null}
         */
        @NotNull
        @Override
        public DenseBits edge(@NotNull final Cfg<DfInst> cfg,
                @NotNull final Edge edge,
                @NotNull final DenseBits state) {
            return this.hook == NullHook.EDGE ? null : state;
        }

        /**
         * Returns the next state or the configured null violation.
         *
         * @param previous the previous state
         * @param next the next state
         * @return the next state or {@code null}
         */
        @NotNull
        @Override
        public DenseBits widen(@NotNull final DenseBits previous, @NotNull final DenseBits next) {
            return this.hook == NullHook.WIDEN ? null : next;
        }
    }

    /**
     * Defines an infinite-height integer lattice with optional top widening.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CounterAnalysis implements DataflowAnalysis<DfInst, Integer> {

        /**
         * Sentinel denoting the widened top value.
         */
        private static final int TOP = -1;

        /**
         * Whether widening returns the top sentinel.
         */
        private final boolean effectiveWidening;

        /**
         * Next-state values received by widening in invocation order.
         */
        @NotNull
        private final List<Integer> widenedNextStates = new ArrayList<>();

        /**
         * Creates one counter analysis.
         *
         * @param effectiveWidening whether widening forces top
         */
        private CounterAnalysis(final boolean effectiveWidening) {
            this.effectiveWidening = effectiveWidening;
        }

        /**
         * Returns the fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String name() {
            return "counter";
        }

        /**
         * Selects forward flow.
         *
         * @return {@link Direction#FORWARD}
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.FORWARD;
        }

        /**
         * Returns zero as bottom.
         *
         * @return zero
         */
        @NotNull
        @Override
        public Integer bottom() {
            return 0;
        }

        /**
         * Returns zero as the entry boundary.
         *
         * @return zero
         */
        @NotNull
        @Override
        public Integer boundary() {
            return 0;
        }

        /**
         * Returns top or the larger finite height.
         *
         * @param a the first height
         * @param b the second height
         * @return their least upper bound
         */
        @NotNull
        @Override
        public Integer join(@NotNull final Integer a, @NotNull final Integer b) {
            return a == TOP || b == TOP ? TOP : Math.max(a, b);
        }

        /**
         * Raises each finite height by one.
         *
         * @param cfg the analysed CFG
         * @param instruction the visited instruction
         * @param state the current height
         * @return top or the next finite height
         */
        @NotNull
        @Override
        public Integer transfer(@NotNull final Cfg<DfInst> cfg,
                @NotNull final InstId instruction,
                @NotNull final Integer state) {
            return state == TOP ? TOP : state + 1;
        }

        /**
         * Optionally replaces an ascending chain with top.
         *
         * @param previous the previous height
         * @param next the next height
         * @return top when effective, otherwise {@code next}
         */
        @NotNull
        @Override
        public Integer widen(@NotNull final Integer previous, @NotNull final Integer next) {
            this.widenedNextStates.add(next);
            return this.effectiveWidening ? TOP : next;
        }

        /**
         * Returns the next-state values received by widening in invocation order.
         *
         * @return an immutable snapshot of the recorded values
         */
        @NotNull
        private List<Integer> widenedNextStates() {
            return List.copyOf(this.widenedNextStates);
        }
    }

    /**
     * Appends one instruction from its first transfer hook.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutatingAnalysis implements DataflowAnalysis<DfInst, DenseBits> {

        /**
         * Whether the single mutation has already occurred.
         */
        private boolean mutated;

        /**
         * Returns the fixture name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public String name() {
            return "mutating";
        }

        /**
         * Selects forward flow.
         *
         * @return {@link Direction#FORWARD}
         */
        @NotNull
        @Override
        public Direction direction() {
            return Direction.FORWARD;
        }

        /**
         * Returns the empty bottom state.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits bottom() {
            return DenseBits.empty();
        }

        /**
         * Returns the empty entry boundary.
         *
         * @return the empty state
         */
        @NotNull
        @Override
        public DenseBits boundary() {
            return DenseBits.empty();
        }

        /**
         * Unions fixture states.
         *
         * @param a the first state
         * @param b the second state
         * @return their union
         */
        @NotNull
        @Override
        public DenseBits join(@NotNull final DenseBits a, @NotNull final DenseBits b) {
            return a.union(b);
        }

        /**
         * Mutates the CFG once and otherwise preserves the state.
         *
         * @param cfg the CFG deliberately mutated by this test
         * @param instruction the visited instruction
         * @param state the current state
         * @return {@code state}
         */
        @NotNull
        @Override
        public DenseBits transfer(@NotNull final Cfg<DfInst> cfg,
                @NotNull final InstId instruction,
                @NotNull final DenseBits state) {
            if (!this.mutated) {
                this.mutated = true;
                cfg.append(cfg.entry(), new DfInst.Const(2));
            }
            return state;
        }
    }
}
