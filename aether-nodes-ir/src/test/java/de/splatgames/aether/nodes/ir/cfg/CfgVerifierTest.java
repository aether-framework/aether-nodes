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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every CFG problem category, deterministic ordering and consistency guards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgVerifierTest {

    @Test
    @DisplayName("an open block reports MISSING_TERMINATOR")
    void reportsMissingTerminator() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.MISSING_TERMINATOR,
                cfg.entry(),
                null,
                "the block has no terminator"));
    }

    @Test
    @DisplayName("a mismatched live call reports ARGUMENT_COUNT")
    void reportsArgumentCount() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(target, List.of())));
        cfg.append(target, new TestInst.Return(parameter));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.ARGUMENT_COUNT,
                cfg.entry(),
                new InstId(0),
                "the call to bb1 passes 0 arguments but the block declares 1 parameters"));
    }

    @Test
    @DisplayName("an edge entering the entry reports ENTRY_HAS_PREDECESSORS first")
    void reportsEntryPredecessors() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId loop = cfg.addBlock();
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(loop, List.of())));
        cfg.append(loop, new TestInst.Jump(new BlockCall(cfg.entry(), List.of())));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.ENTRY_HAS_PREDECESSORS,
                cfg.entry(),
                null,
                "the entry block has 1 predecessors"));
    }

    @Test
    @DisplayName("a never-allocated value reports UNDEFINED_VALUE")
    void reportsUndefinedValue() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        cfg.append(cfg.entry(), new TestInst.Return(new ValueId(9_999)));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.UNDEFINED_VALUE,
                cfg.entry(),
                new InstId(0),
                "%9999 was never defined"));
    }

    @Test
    @DisplayName("a removed result use reports REMOVED_VALUE_USED")
    void reportsRemovedValue() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final InstId definition = cfg.append(cfg.entry(), new TestInst.Const(1));
        final ValueId value = cfg.result(definition);
        cfg.remove(definition);
        cfg.append(cfg.entry(), new TestInst.Return(value));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.REMOVED_VALUE_USED,
                cfg.entry(),
                new InstId(1),
                "%0 was removed"));
    }

    @Test
    @DisplayName("a pending alias reports UNCOMPACTED_ALIAS once per distinct value")
    void reportsAliasOnce() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Add(from, from));
        cfg.append(cfg.entry(), new TestInst.Return(new ValueId(2)));
        cfg.alias(from, to);

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.UNCOMPACTED_ALIAS,
                cfg.entry(),
                new InstId(0),
                "%0 is aliased to %1"));
    }

    @Test
    @DisplayName("a same-block use before its definition reports USE_NOT_DOMINATED")
    void reportsUseBeforeDefinition() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId parameter = cfg.addParameter(cfg.entry());
        final ValueId future = new ValueId(2);
        final ValueId sum = cfg.result(cfg.append(cfg.entry(), new TestInst.Add(parameter, future)));
        cfg.append(cfg.entry(), new TestInst.Const(1));
        cfg.append(cfg.entry(), new TestInst.Return(sum));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.USE_NOT_DOMINATED,
                cfg.entry(),
                new InstId(0),
                "%2 is not defined on every path to this use"));
    }

    @Test
    @DisplayName("a sibling-block definition reports USE_NOT_DOMINATED")
    void reportsUseNotDominated() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId condition = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of())));
        final ValueId siblingValue = cfg.result(cfg.append(first, new TestInst.Const(1)));
        cfg.append(first, new TestInst.Return(siblingValue));
        cfg.append(second, new TestInst.Return(siblingValue));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.USE_NOT_DOMINATED,
                second,
                new InstId(3),
                "%1 is not defined on every path to this use"));
    }

    @Test
    @DisplayName("a removed target reports DEAD_BLOCK_REFERENCE without an arity problem")
    void reportsDeadBlockReferenceOnly() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId dead = cfg.addBlock();
        cfg.addParameter(dead);
        cfg.removeBlock(dead);
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(dead, List.of())));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.DEAD_BLOCK_REFERENCE,
                cfg.entry(),
                new InstId(0),
                "bb1 is not a live block"));
    }

    @Test
    @DisplayName("problems follow entry, block, instruction and successor order")
    void ordersProblemsDeterministically() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId branch = cfg.addBlock();
        final BlockId open = cfg.addBlock();
        cfg.addParameter(open);
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new TestInst.Const(1)));
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(branch, List.of())));
        cfg.append(branch, new TestInst.Branch(
                condition,
                new BlockCall(cfg.entry(), List.of()),
                new BlockCall(open, List.of())));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(
                new CfgProblem(
                        CfgProblem.Kind.ENTRY_HAS_PREDECESSORS,
                        cfg.entry(),
                        null,
                        "the entry block has 1 predecessors"),
                new CfgProblem(
                        CfgProblem.Kind.ARGUMENT_COUNT,
                        branch,
                        new InstId(2),
                        "the call to bb2 passes 0 arguments but the block declares 1 parameters"),
                new CfgProblem(
                        CfgProblem.Kind.MISSING_TERMINATOR,
                        open,
                        null,
                        "the block has no terminator"));
    }

    @Test
    @DisplayName("unreachable blocks skip dominance but retain value-lifecycle checks")
    void handlesUnreachableBlocks() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId unreachable = cfg.addBlock();
        final ValueId entryValue = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(entryValue));
        cfg.append(unreachable, new TestInst.Return(new ValueId(99)));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.UNDEFINED_VALUE,
                unreachable,
                new InstId(1),
                "%99 was never defined"));
    }

    @Test
    @DisplayName("a reachable use of an unreachable definition fails dominance")
    void rejectsUnreachableDefinitionInReachableBlock() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId unreachable = cfg.addBlock();
        final BlockId reachable = cfg.addBlock();
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(reachable, List.of())));
        final ValueId value = cfg.result(cfg.append(unreachable, new TestInst.Const(1)));
        cfg.append(unreachable, new TestInst.Return(value));
        cfg.append(reachable, new TestInst.Return(value));

        assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                CfgProblem.Kind.USE_NOT_DOMINATED,
                reachable,
                new InstId(3),
                "%0 is not defined on every path to this use"));
    }

    @Test
    @DisplayName("ordinary broken values report once per operand occurrence")
    void reportsEachBrokenOccurrence() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final InstId definition = cfg.append(cfg.entry(), new TestInst.Const(1));
        final ValueId value = cfg.result(definition);
        cfg.remove(definition);
        final ValueId result = cfg.result(cfg.append(cfg.entry(), new TestInst.Add(value, value)));
        cfg.append(cfg.entry(), new TestInst.Return(result));

        final CfgProblem expected = new CfgProblem(
                CfgProblem.Kind.REMOVED_VALUE_USED,
                cfg.entry(),
                new InstId(1),
                "%0 was removed");
        assertThat(CfgVerifier.verify(cfg)).containsExactly(expected, expected);
    }

    @Test
    @DisplayName("the canonical valid loop verifies deterministically without problems")
    void acceptsCanonicalLoopDeterministically() {
        final Cfg<TestInst> cfg = TestInsts.loop();

        assertAll(
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEqualTo(CfgVerifier.verify(cfg)));
    }

    @Test
    @DisplayName("mutation from an operand callback is detected after verification")
    void detectsConcurrentMutation() {
        final MutatingOperandsSet instructionSet = new MutatingOperandsSet();
        final Cfg<TestInst> cfg = Cfg.create(instructionSet);
        instructionSet.bind(cfg);
        final ValueId value = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(value));

        assertThatThrownBy(() -> CfgVerifier.verify(cfg))
                .isInstanceOf(ConcurrentModificationException.class)
                .hasMessageContaining("CFG changed during verification");
    }

    /**
     * Delegates test instruction behavior and mutates its bound CFG on the first operand query.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutatingOperandsSet implements InstructionSet<TestInst> {

        /**
         * Supplies all normal instruction semantics.
         */
        @NotNull
        private final TestInsts delegate = new TestInsts();

        /**
         * Stores the graph to mutate once bound.
         */
        @Nullable
        private Cfg<TestInst> cfg;

        /**
         * Ensures only the first operand query mutates.
         */
        private boolean mutated;

        /**
         * Binds the graph created with this adapter.
         *
         * @param cfg the graph to mutate from the callback
         */
        private void bind(@NotNull final Cfg<TestInst> cfg) {
            this.cfg = cfg;
        }

        /**
         * Delegates result arity.
         *
         * @param instruction the instruction to inspect
         * @return its result count
         */
        @Override
        public int resultCount(@NotNull final TestInst instruction) {
            return this.delegate.resultCount(instruction);
        }

        /**
         * Mutates once, then delegates operands.
         *
         * @param instruction the instruction to inspect
         * @return its ordinary operands
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final TestInst instruction) {
            if (!this.mutated) {
                this.mutated = true;
                final Cfg<TestInst> bound = java.util.Objects.requireNonNull(this.cfg, "cfg");
                bound.addBlock();
            }
            return this.delegate.operands(instruction);
        }

        /**
         * Delegates terminator classification.
         *
         * @param instruction the instruction to inspect
         * @return whether it is a terminator
         */
        @Override
        public boolean isTerminator(@NotNull final TestInst instruction) {
            return this.delegate.isTerminator(instruction);
        }

        /**
         * Delegates successor calls.
         *
         * @param instruction the instruction to inspect
         * @return its successor calls
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final TestInst instruction) {
            return this.delegate.successors(instruction);
        }

        /**
         * Delegates value mapping.
         *
         * @param instruction the instruction to rebuild
         * @param mapping the value mapping
         * @return the original or mapped instruction
         */
        @NotNull
        @Override
        public TestInst mapValues(@NotNull final TestInst instruction,
                @NotNull final UnaryOperator<ValueId> mapping) {
            return this.delegate.mapValues(instruction, mapping);
        }

        /**
         * Delegates successor rebuilding.
         *
         * @param instruction the terminator to rebuild
         * @param successors the replacement calls
         * @return the rebuilt terminator
         */
        @NotNull
        @Override
        public TestInst withSuccessors(@NotNull final TestInst instruction,
                @NotNull @Unmodifiable final List<BlockCall> successors) {
            return this.delegate.withSuccessors(instruction, successors);
        }
    }
}
