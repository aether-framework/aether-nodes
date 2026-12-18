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

import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies CFG lifecycle, stable identity and ordinary instruction mutation contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgTest {

    @Test
    @DisplayName("creation installs only the permanent empty entry block")
    void createsEmptyEntry() {
        final TestInsts instructionSet = new TestInsts();
        final Cfg<TestInst> cfg = Cfg.create(instructionSet);

        assertAll(
                () -> assertThat(cfg.instructionSet()).isSameAs(instructionSet),
                () -> assertThat(cfg.entry()).isEqualTo(new BlockId(0)),
                () -> assertThat(cfg.blocks()).containsExactly(new BlockId(0)),
                () -> assertThat(cfg.blockCapacity()).isOne(),
                () -> assertThat(cfg.instructionCapacity()).isZero(),
                () -> assertThat(cfg.valueCapacity()).isZero(),
                () -> assertThat(cfg.version()).isZero(),
                () -> assertThat(cfg.toString())
                        .isEqualTo("Cfg[blocks=1, instructions=0, values=0, version=0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> Cfg.create(null))
                        .withMessage("instructions"));
    }

    @Test
    @DisplayName("the canonical loop has literal stable ids, definitions, edges and dominators")
    void buildsCanonicalLoop() {
        final Cfg<TestInst> cfg = TestInsts.loop();
        final Dominators dominators = Dominators.compute(cfg.asGraph());

        assertAll(
                () -> assertThat(cfg.blocks()).containsExactly(
                        new BlockId(0), new BlockId(1), new BlockId(2), new BlockId(3)),
                () -> assertThat(cfg.blockCapacity()).isEqualTo(4),
                () -> assertThat(cfg.instructionCapacity()).isEqualTo(9),
                () -> assertThat(cfg.valueCapacity()).isEqualTo(7),
                () -> assertThat(cfg.parameters(new BlockId(1))).containsExactly(new ValueId(0)),
                () -> assertThat(cfg.parameters(new BlockId(3))).containsExactly(new ValueId(1)),
                () -> assertThat(cfg.definition(new ValueId(0)))
                        .isEqualTo(new ValueDef.Parameter(new BlockId(1), 0)),
                () -> assertThat(cfg.definition(new ValueId(2)))
                        .isEqualTo(new ValueDef.Result(new InstId(0), 0)),
                () -> assertThat(cfg.predecessors(new BlockId(0))).isEmpty(),
                () -> assertThat(cfg.predecessors(new BlockId(1))).containsExactly(
                        new Edge(new BlockId(0), 0, new BlockId(1)),
                        new Edge(new BlockId(2), 0, new BlockId(1))),
                () -> assertThat(cfg.predecessors(new BlockId(2))).containsExactly(
                        new Edge(new BlockId(1), 0, new BlockId(2))),
                () -> assertThat(cfg.predecessors(new BlockId(3))).containsExactly(
                        new Edge(new BlockId(1), 1, new BlockId(3))),
                () -> assertThat(cfg.instructions(new BlockId(2))).containsExactly(
                        new InstId(5), new InstId(6), new InstId(7)),
                () -> assertThat(cfg.terminator(new BlockId(2))).isEqualTo(new InstId(7)),
                () -> assertThat(dominators.idom(0)).isEqualTo(-1),
                () -> assertThat(dominators.idom(1)).isZero(),
                () -> assertThat(dominators.idom(2)).isOne(),
                () -> assertThat(dominators.idom(3)).isOne(),
                () -> assertThat(cfg.version()).isEqualTo(14),
                () -> assertThat(cfg.toString())
                        .isEqualTo("Cfg[blocks=4, instructions=9, values=7, version=14]"));
    }

    @Test
    @DisplayName("returned block and instruction lists are immutable snapshots")
    void returnsImmutableSnapshots() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final List<BlockId> blocks = cfg.blocks();
        final InstId first = cfg.append(cfg.entry(), new TestInst.Const(1));
        final List<InstId> instructions = cfg.instructions(cfg.entry());
        cfg.addBlock();
        cfg.append(cfg.entry(), new TestInst.Const(2));

        assertAll(
                () -> assertThat(blocks).containsExactly(new BlockId(0)),
                () -> assertThat(instructions).containsExactly(first),
                () -> assertThatThrownBy(() -> blocks.add(new BlockId(9)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> instructions.add(new InstId(9)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a terminated block rejects every further append")
    void rejectsAppendAfterTerminator() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        cfg.append(cfg.entry(), new TestInst.Return(cfg.addParameter(cfg.entry())));

        assertThatIllegalStateException()
                .isThrownBy(() -> cfg.append(cfg.entry(), new TestInst.Const(1)))
                .withMessage("bb0 is already terminated");
    }

    @Test
    @DisplayName("an out-of-space successor target is rejected without mutation")
    void rejectsOutsideTargetWithoutMutation() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final long version = cfg.version();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> cfg.append(
                        cfg.entry(),
                        new TestInst.Jump(new BlockCall(new BlockId(99), List.of()))))
                .withMessageContaining("Jump")
                .withMessageContaining("bb99");
        assertAll(
                () -> assertThat(cfg.version()).isEqualTo(version),
                () -> assertThat(cfg.instructionCapacity()).isZero(),
                () -> assertThat(cfg.instructions(cfg.entry())).isEmpty());
    }

    @Test
    @DisplayName("insertBefore rejects terminators and preserves repeated insertion order")
    void insertsBeforeAnchorInOrder() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final InstId anchor = cfg.append(cfg.entry(), new TestInst.Const(3));
        final InstId first = cfg.insertBefore(anchor, new TestInst.Const(1));
        final InstId second = cfg.insertBefore(anchor, new TestInst.Const(2));

        assertAll(
                () -> assertThat(cfg.instructions(cfg.entry())).containsExactly(first, second, anchor),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cfg.insertBefore(
                                anchor,
                                new TestInst.Return(cfg.result(anchor))))
                        .withMessage("a terminator cannot be inserted before " + anchor));
    }

    @Test
    @DisplayName("replace preserves results, rejects shape changes and skips identical instances")
    void replacesCompatibleInstructionOnly() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final TestInst.Const current = new TestInst.Const(1);
        final InstId instruction = cfg.append(cfg.entry(), current);
        final ValueId result = cfg.result(instruction);
        final long beforeNoOp = cfg.version();
        cfg.replace(instruction, current);
        cfg.replace(instruction, new TestInst.Const(2));

        assertAll(
                () -> assertThat(beforeNoOp + 1).isEqualTo(cfg.version()),
                () -> assertThat(cfg.result(instruction)).isEqualTo(result),
                () -> assertThat(cfg.instruction(instruction)).isEqualTo(new TestInst.Const(2)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cfg.replace(instruction, new TestInst.Return(result)))
                        .withMessage("replacement has 0 results but current instruction has 1"));
    }

    @Test
    @DisplayName("removal keeps capacities stable and never reuses instruction ids")
    void removesWithoutReusingIds() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final InstId removed = cfg.append(cfg.entry(), new TestInst.Const(1));
        final ValueId removedValue = cfg.result(removed);
        cfg.remove(removed);
        final InstId next = cfg.append(cfg.entry(), new TestInst.Const(2));

        assertAll(
                () -> assertThat(next).isEqualTo(new InstId(1)),
                () -> assertThat(cfg.instructionCapacity()).isEqualTo(2),
                () -> assertThat(cfg.valueCapacity()).isEqualTo(2),
                () -> assertThat(cfg.isLive(removed)).isFalse(),
                () -> assertThat(cfg.isDefined(removedValue)).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(() -> cfg.instruction(removed)),
                () -> assertThatIllegalStateException().isThrownBy(() -> cfg.definition(removedValue)),
                () -> assertThatIllegalStateException().isThrownBy(() -> cfg.remove(removed)));
    }

    @Test
    @DisplayName("result requires exactly one produced value")
    void requiresSingleResult() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId parameter = cfg.addParameter(cfg.entry());
        final InstId zero = cfg.append(cfg.entry(), new TestInst.Return(parameter));

        assertThatIllegalStateException()
                .isThrownBy(() -> cfg.result(zero))
                .withMessage("inst0 has 0 results instead of 1");
    }

    @Test
    @DisplayName("copy preserves ids and structure while resetting and separating version state")
    void copiesIndependently() {
        final Cfg<TestInst> original = TestInsts.loop();
        final Cfg<TestInst> copy = original.copy();
        final String expected = CfgPrinter.toString(original, TestInsts::print);
        original.remove(new InstId(8));

        assertAll(
                () -> assertThat(copy.version()).isZero(),
                () -> assertThat(copy.blocks()).containsExactly(
                        new BlockId(0), new BlockId(1), new BlockId(2), new BlockId(3)),
                () -> assertThat(copy.instruction(new InstId(8))).isEqualTo(new TestInst.Return(new ValueId(1))),
                () -> assertThat(CfgPrinter.toString(copy, TestInsts::print)).isEqualTo(expected),
                () -> assertThat(original.terminator(new BlockId(3))).isNull());
    }

    @Test
    @DisplayName("the entry and blocks with predecessors cannot be removed")
    void enforcesBlockRemovalPreconditions() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(target, List.of())));

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.removeBlock(cfg.entry()))
                        .withMessage("the entry block cannot be removed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.removeBlock(target))
                        .withMessage("bb1 still has 1 predecessors"));
    }

    @Test
    @DisplayName("all public CFG reference parameters reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullReferenceArguments() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId parameter = cfg.addParameter(cfg.entry());
        final InstId instruction = cfg.append(cfg.entry(), new TestInst.Const(1));
        final TestInst.Const replacement = new TestInst.Const(2);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.removeBlock(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.addParameter(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.removeParameter(null, 0)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.parameters(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.append(null, replacement)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.append(cfg.entry(), null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.insertBefore(null, replacement)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.insertBefore(instruction, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.replace(null, replacement)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> cfg.replace(instruction, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.remove(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.instruction(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.blockOf(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.instructions(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.terminator(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.results(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.result(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.definition(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.successors(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.predecessors(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.alias(null, parameter)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.alias(parameter, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.resolve(null)));
    }

    @Test
    @DisplayName("public identifier operations reject null and out-of-range ids")
    void validatesIdentifiers() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId outsideBlock = new BlockId(1);
        final InstId outsideInstruction = new InstId(0);
        final ValueId outsideValue = new ValueId(0);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.isLive((BlockId) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.isLive((InstId) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> cfg.isDefined(null)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> cfg.removeBlock(outsideBlock))
                        .withMessage("bb1 is outside [0, 1)"),
                () -> assertThatThrownBy(() -> cfg.isLive(outsideBlock))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> cfg.isLive(outsideInstruction))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> cfg.isDefined(outsideValue))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }
}
