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

package de.splatgames.aether.nodes.ir.ssa;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies sealed-block SSA construction, triviality and builder lifecycle contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaBuilderTest {

    /**
     * Stateless adapter shared by test CFGs.
     */
    @NotNull
    private static final SsaInsts INSTRUCTIONS = new SsaInsts();

    @Test
    @DisplayName("a loop header receives one counter parameter and deferred edge arguments")
    void whileLoop() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId limit = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(10)));
        final ValueId initial = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        ssa.define("counter", cfg.entry(), initial);
        cfg.append(cfg.entry(), new SsaInst.Jump(new BlockCall(header, List.of())));
        ssa.seal(cfg.entry());
        final ValueId counter = ssa.use("counter", header);
        final ValueId condition = cfg.result(cfg.append(header, new SsaInst.Less(counter, limit)));
        cfg.append(header, new SsaInst.Branch(
                condition,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of())));
        ssa.seal(body);
        final ValueId one = cfg.result(cfg.append(body, new SsaInst.Const(1)));
        final ValueId next = cfg.result(cfg.append(body, new SsaInst.Add(counter, one)));
        ssa.define("counter", body, next);
        cfg.append(body, new SsaInst.Jump(new BlockCall(header, List.of())));
        ssa.seal(header);
        ssa.seal(exit);
        cfg.append(exit, new SsaInst.Return(ssa.use("counter", exit)));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(SsaInsts.dump(cfg)).isEqualTo("""
                        bb0:
                          %0 = const 10
                          %1 = const 0
                          jump bb1(%1)
                        bb1(%2):
                          %3 = less %2, %0
                          branch %3, bb2(), bb3()
                        bb2:
                          %4 = const 1
                          %5 = add %2, %4
                          jump bb1(%5)
                        bb3:
                          return %2
                        """),
                () -> assertThat(ssa.toString())
                        .isEqualTo("SsaBuilder[blocks=4, sealed=4, parameters=1, pending=0, finished=true]"));
    }

    @Test
    @DisplayName("a diamond merges different arm values in predecessor order")
    void diamond() {
        final BuildResult result = buildDiamond(false);

        assertAll(
                () -> assertThat(result.statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(CfgVerifier.verify(result.cfg)).isEmpty(),
                () -> assertThat(SsaInsts.dump(result.cfg)).isEqualTo("""
                        bb0:
                          %0 = const 1
                          branch %0, bb1(), bb2()
                        bb1:
                          %1 = const 10
                          jump bb3(%1)
                        bb2:
                          %2 = const 20
                          jump bb3(%2)
                        bb3(%3):
                          return %3
                        """));
    }

    @Test
    @DisplayName("a diamond parameter with equal incoming values is removed")
    void diamondWithEqualValues() {
        final BuildResult result = buildDiamond(true);

        assertAll(
                () -> assertThat(result.statistics).isEqualTo(new SsaStatistics(1, 1, 0)),
                () -> assertThat(CfgVerifier.verify(result.cfg)).isEmpty(),
                () -> assertThat(SsaInsts.dump(result.cfg)).isEqualTo("""
                        bb0:
                          %0 = const 10
                          %1 = const 1
                          branch %1, bb1(), bb2()
                        bb1:
                          jump bb3()
                        bb2:
                          jump bb3()
                        bb3:
                          return %0
                        """));
    }

    @Test
    @DisplayName("parallel edges from one conditional produce a removable parameter")
    void sameTargetConditional() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId join = cfg.addBlock();
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        ssa.define("x", cfg.entry(), value);
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(join, List.of()),
                new BlockCall(join, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(join);
        final ValueId read = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(read));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(read).isEqualTo(value),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 1, 0)),
                () -> assertThat(cfg.successors(cfg.entry()))
                        .extracting(call -> call.arguments().size())
                        .containsExactly(0, 0),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("nested loops retain only changing values and remove the trivial parameter cascade")
    void nestedLoops() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId outerHeader = cfg.addBlock();
        final BlockId outerBody = cfg.addBlock();
        final BlockId innerHeader = cfg.addBlock();
        final BlockId innerBody = cfg.addBlock();
        final BlockId innerExit = cfg.addBlock();
        final BlockId outerLatch = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId outerLimit = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(2)));
        final ValueId innerLimit = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(2)));
        final ValueId initial = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        final ValueId invariant = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        ssa.define("i", cfg.entry(), initial);
        ssa.define("k", cfg.entry(), invariant);
        cfg.append(cfg.entry(), new SsaInst.Jump(new BlockCall(outerHeader, List.of())));
        ssa.seal(cfg.entry());

        final ValueId outerValue = ssa.use("i", outerHeader);
        final ValueId outerCondition = cfg.result(cfg.append(
                outerHeader,
                new SsaInst.Less(outerValue, outerLimit)));
        cfg.append(outerHeader, new SsaInst.Branch(
                outerCondition,
                new BlockCall(outerBody, List.of()),
                new BlockCall(exit, List.of())));
        ssa.seal(outerBody);
        cfg.append(outerBody, new SsaInst.Jump(new BlockCall(innerHeader, List.of())));

        final ValueId innerValue = ssa.use("i", innerHeader);
        final ValueId innerCondition = cfg.result(cfg.append(
                innerHeader,
                new SsaInst.Less(innerValue, innerLimit)));
        cfg.append(innerHeader, new SsaInst.Branch(
                innerCondition,
                new BlockCall(innerBody, List.of()),
                new BlockCall(innerExit, List.of())));
        ssa.seal(innerBody);
        final ValueId one = cfg.result(cfg.append(innerBody, new SsaInst.Const(1)));
        final ValueId next = cfg.result(cfg.append(innerBody, new SsaInst.Add(innerValue, one)));
        ssa.define("i", innerBody, next);
        cfg.append(innerBody, new SsaInst.Jump(new BlockCall(innerHeader, List.of())));
        ssa.seal(innerHeader);
        ssa.seal(innerExit);
        cfg.append(innerExit, new SsaInst.Jump(new BlockCall(outerLatch, List.of())));
        ssa.seal(outerLatch);
        cfg.append(outerLatch, new SsaInst.Jump(new BlockCall(outerHeader, List.of())));
        ssa.seal(outerHeader);
        ssa.seal(exit);
        final ValueId invariantAtExit = ssa.use("k", exit);
        final ValueId repeatedInvariant = ssa.use("k", outerHeader);
        cfg.append(exit, new SsaInst.Return(invariantAtExit));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(repeatedInvariant).isEqualTo(invariant),
                () -> assertThat(cfg.parameters(outerHeader)).containsExactly(outerValue),
                () -> assertThat(cfg.parameters(innerHeader)).containsExactly(innerValue),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(4, 2, 0)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(SsaInsts.dump(cfg)).isEqualTo("""
                        bb0:
                          %0 = const 2
                          %1 = const 2
                          %2 = const 0
                          %3 = const 7
                          jump bb1(%2)
                        bb1(%4):
                          %5 = less %4, %0
                          branch %5, bb2(), bb7()
                        bb2:
                          jump bb3(%4)
                        bb3(%6):
                          %7 = less %6, %1
                          branch %7, bb4(), bb5()
                        bb4:
                          %8 = const 1
                          %9 = add %6, %8
                          jump bb3(%9)
                        bb5:
                          jump bb6()
                        bb6:
                          jump bb1(%6)
                        bb7:
                          return %3
                        """));
    }

    @Test
    @DisplayName("one hundred thousand predecessor links are followed iteratively")
    void singlePredecessorChain() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(42)));
        ssa.define("x", cfg.entry(), value);
        BlockId previous = cfg.entry();
        ssa.seal(previous);
        for (int index = 0; index < 100_000; index++) {
            final BlockId next = cfg.addBlock();
            cfg.append(previous, new SsaInst.Jump(new BlockCall(next, List.of())));
            previous = next;
            ssa.seal(previous);
        }

        final ValueId read = ssa.use("x", previous);
        cfg.append(previous, new SsaInst.Return(read));
        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(read).isEqualTo(value),
                () -> assertThat(statistics.parametersCreated()).isZero(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("a cycle of single-predecessor blocks terminates with an undefined value")
    void chainCycleIsUndefined() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId zero = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        cfg.append(cfg.entry(), new SsaInst.Return(zero));
        cfg.append(first, new SsaInst.Jump(new BlockCall(second, List.of())));
        cfg.append(second, new SsaInst.Jump(new BlockCall(first, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(first);
        ssa.seal(second);

        final ValueId read = ssa.use("missing", first);
        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(cfg.instruction(((de.splatgames.aether.nodes.ir.cfg.ValueDef.Result)
                        cfg.definition(read)).instruction())).isInstanceOf(SsaInst.Undef.class),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(0, 0, 1)));
    }

    @Test
    @DisplayName("a sealed predecessor-free block reads the hook value without creating a parameter")
    void sealedBlockWithoutPredecessors() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        ssa.seal(cfg.entry());

        final ValueId read = ssa.use("missing", cfg.entry());
        cfg.append(cfg.entry(), new SsaInst.Return(read));
        final SsaStatistics statistics = ssa.finish();

        assertThat(statistics).isEqualTo(new SsaStatistics(0, 0, 1));
    }

    @Test
    @DisplayName("an unsealed predecessor-free block replaces its incomplete parameter with undefined")
    void unsealedBlockWithoutPredecessors() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());

        final ValueId beforeSeal = ssa.use("missing", cfg.entry());
        ssa.seal(cfg.entry());
        final ValueId resolved = cfg.resolve(beforeSeal);
        cfg.append(cfg.entry(), new SsaInst.Return(resolved));
        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(resolved).isNotEqualTo(beforeSeal),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 1, 1)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("a self-loop parameter whose sole operand is itself becomes undefined")
    void selfLoopWithoutDefinition() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId loop = cfg.addBlock();
        final ValueId zero = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        cfg.append(cfg.entry(), new SsaInst.Return(zero));
        ssa.seal(cfg.entry());
        final ValueId parameter = ssa.use("missing", loop);
        cfg.append(loop, new SsaInst.Jump(new BlockCall(loop, List.of())));

        ssa.seal(loop);
        final ValueId resolved = cfg.resolve(parameter);
        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(resolved).isNotEqualTo(parameter),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 1, 1)));
    }

    @Test
    @DisplayName("block-call arguments appear only when finishing succeeds")
    void argumentsAppearAtFinish() {
        final UnfinishedDiamond diamond = buildUnfinishedDiamond();

        final List<CfgProblem.Kind> before = CfgVerifier.verify(diamond.cfg).stream()
                .map(CfgProblem::kind)
                .toList();
        final SsaStatistics statistics = diamond.ssa.finish();

        assertAll(
                () -> assertThat(before).containsExactly(
                        CfgProblem.Kind.ARGUMENT_COUNT,
                        CfgProblem.Kind.ARGUMENT_COUNT),
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(CfgVerifier.verify(diamond.cfg)).isEmpty(),
                () -> assertThat(diamond.cfg.successors(diamond.left).getFirst().arguments()).hasSize(1),
                () -> assertThat(diamond.cfg.successors(diamond.right).getFirst().arguments()).hasSize(1));
    }

    @Test
    @DisplayName("finish resolves an argument whose upstream parameter was removed later")
    void finishResolvesArgumentsRemovedByLaterCascade() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId leftHead = cfg.addBlock();
        final BlockId leftFirst = cfg.addBlock();
        final BlockId leftSecond = cfg.addBlock();
        final BlockId leftJoin = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId finalJoin = cfg.addBlock();
        final ValueId base = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        ssa.define("x", cfg.entry(), base);
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(leftHead, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(leftHead);
        cfg.append(leftHead, new SsaInst.Branch(
                condition,
                new BlockCall(leftFirst, List.of()),
                new BlockCall(leftSecond, List.of())));
        ssa.seal(leftFirst);
        ssa.seal(leftSecond);
        cfg.append(leftFirst, new SsaInst.Jump(new BlockCall(leftJoin, List.of())));
        cfg.append(leftSecond, new SsaInst.Jump(new BlockCall(leftJoin, List.of())));
        ssa.seal(leftJoin);
        cfg.append(leftJoin, new SsaInst.Jump(new BlockCall(finalJoin, List.of())));
        ssa.seal(right);
        final ValueId other = cfg.result(cfg.append(right, new SsaInst.Const(2)));
        ssa.define("x", right, other);
        cfg.append(right, new SsaInst.Jump(new BlockCall(finalJoin, List.of())));
        ssa.seal(finalJoin);
        final ValueId merged = ssa.use("x", finalJoin);
        cfg.append(finalJoin, new SsaInst.Return(merged));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(2, 1, 0)),
                () -> assertThat(cfg.parameters(finalJoin)).containsExactly(merged),
                () -> assertThat(cfg.successors(leftJoin).getFirst().arguments()).containsExactly(base),
                () -> assertThat(cfg.successors(right).getFirst().arguments()).containsExactly(other),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("finish names the first live unsealed block and can be retried")
    void finishRejectsUnsealedBlock() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of())));
        cfg.append(first, new SsaInst.Return(condition));
        cfg.append(second, new SsaInst.Return(condition));
        ssa.seal(cfg.entry());
        ssa.seal(first);

        assertThatIllegalStateException()
                .isThrownBy(ssa::finish)
                .withMessageContaining("bb2");

        ssa.seal(second);
        assertThat(ssa.finish()).isEqualTo(new SsaStatistics(0, 0, 0));
    }

    @Test
    @DisplayName("finish rejects an adapter that ignores requested successor calls")
    void finishRejectsIncompatibleSuccessorAdapter() {
        final Cfg<SsaInst> cfg = Cfg.create(new SsaInsts(true));
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(left);
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaInst.Const(10)));
        ssa.define("x", left, leftValue);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(right);
        final ValueId rightValue = cfg.result(cfg.append(right, new SsaInst.Const(20)));
        ssa.define("x", right, rightValue);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(join);
        cfg.append(join, new SsaInst.Return(ssa.use("x", join)));

        assertThatIllegalStateException()
                .isThrownBy(ssa::finish)
                .withMessageContaining("InstructionSet.withSuccessors");
    }

    @Test
    @DisplayName("successful finish closes mutation methods but leaves state queries available")
    void finishedBuilderRejectsEveryCall() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        ssa.define("x", cfg.entry(), value);
        cfg.append(cfg.entry(), new SsaInst.Return(value));
        ssa.seal(cfg.entry());
        ssa.finish();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.define("x", cfg.entry(), value))
                        .withMessageContaining("finished"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.use("x", cfg.entry()))
                        .withMessageContaining("finished"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.seal(cfg.entry()))
                        .withMessageContaining("finished"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(ssa::finish)
                        .withMessageContaining("finished"),
                () -> assertThat(ssa.isSealed(cfg.entry())).isTrue());
    }

    @Test
    @DisplayName("sealing is idempotent and its state is observable")
    void sealIsIdempotent() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Return(value));

        assertThat(ssa.isSealed(cfg.entry())).isFalse();
        ssa.seal(cfg.entry());
        ssa.seal(cfg.entry());

        assertAll(
                () -> assertThat(ssa.isSealed(cfg.entry())).isTrue(),
                () -> assertThat(ssa.finish()).isEqualTo(new SsaStatistics(0, 0, 0)));
    }

    @Test
    @DisplayName("all public reference parameters reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void nullArgumentsRejected() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SsaBuilder.create(null, SsaInsts.zeroHook()))
                        .withMessageContaining("cfg"),
                () -> assertThatNullPointerException().isThrownBy(() -> SsaBuilder.create(cfg, null))
                        .withMessageContaining("hooks"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.define(null, cfg.entry(), value))
                        .withMessageContaining("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.define("x", null, value))
                        .withMessageContaining("block"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.define("x", cfg.entry(), null))
                        .withMessageContaining("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.use(null, cfg.entry()))
                        .withMessageContaining("variable"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.use("x", null))
                        .withMessageContaining("block"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.seal(null))
                        .withMessageContaining("block"),
                () -> assertThatNullPointerException().isThrownBy(() -> ssa.isSealed(null))
                        .withMessageContaining("block"));
    }

    @Test
    @DisplayName("out-of-range and removed identifiers are rejected")
    void invalidIdentifiersRejected() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId removed = cfg.addBlock();
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final InstId removedInstruction = cfg.append(removed, new SsaInst.Const(2));
        final ValueId removedValue = cfg.result(removedInstruction);
        cfg.remove(removedInstruction);
        cfg.removeBlock(removed);

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> ssa.define("x", new BlockId(99), value)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> ssa.define("x", cfg.entry(), new ValueId(99))),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.define("x", removed, value))
                        .withMessageContaining("removed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.use("x", removed))
                        .withMessageContaining("removed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.seal(removed))
                        .withMessageContaining("removed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> ssa.define("x", cfg.entry(), removedValue))
                        .withMessageContaining("removed"));
    }

    @Test
    @DisplayName("builder arguments follow caller-owned parameters when the merge survives")
    void survivingParameterFollowsCallerOwnedParameter() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId callerParameter = cfg.addParameter(join);
        final ValueId callerArgument = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaInst.Const(10)));
        ssa.define("x", left, leftValue);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of(callerArgument))));
        ssa.seal(left);
        final ValueId rightValue = cfg.result(cfg.append(right, new SsaInst.Const(20)));
        ssa.define("x", right, rightValue);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of(callerArgument))));
        ssa.seal(right);
        ssa.seal(join);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(cfg.parameters(join)).containsExactly(callerParameter, merged),
                () -> assertThat(cfg.successors(left).getFirst().arguments())
                        .containsExactly(callerArgument, leftValue),
                () -> assertThat(cfg.successors(right).getFirst().arguments())
                        .containsExactly(callerArgument, rightValue),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("a trivial builder parameter leaves caller-owned arguments unchanged")
    void trivialParameterLeavesCallerOwnedParameter() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId callerParameter = cfg.addParameter(join);
        final ValueId callerArgument = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        final ValueId common = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(10)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        ssa.define("x", left, common);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of(callerArgument))));
        ssa.seal(left);
        ssa.define("x", right, common);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of(callerArgument))));
        ssa.seal(right);
        ssa.seal(join);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 1, 0)),
                () -> assertThat(cfg.parameters(join)).containsExactly(callerParameter),
                () -> assertThat(cfg.successors(left).getFirst().arguments()).containsExactly(callerArgument),
                () -> assertThat(cfg.successors(right).getFirst().arguments()).containsExactly(callerArgument),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("undefined hooks must return a live value without changing block count")
    @SuppressWarnings("NullAway")
    void hookContract() {
        final Cfg<SsaInst> nullCfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> nullBuilder = SsaBuilder.create(nullCfg,
                (variable, block, graph) -> null);
        nullBuilder.seal(nullCfg.entry());

        final Cfg<SsaInst> missingCfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> missingBuilder = SsaBuilder.create(missingCfg,
                (variable, block, graph) -> new ValueId(0));
        missingBuilder.seal(missingCfg.entry());

        final Cfg<SsaInst> changedCfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> changedBuilder = SsaBuilder.create(changedCfg, (variable, block, graph) -> {
            graph.addBlock();
            return graph.result(graph.append(graph.entry(), new SsaInst.Undef()));
        });
        changedBuilder.seal(changedCfg.entry());

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> nullBuilder.use("x", nullCfg.entry()))
                        .withMessageContaining("SsaHooks.undefined"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> missingBuilder.use("x", missingCfg.entry()))
                        .withMessageContaining("SsaHooks.undefined"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> changedBuilder.use("x", changedCfg.entry()))
                        .withMessageContaining("SsaHooks.undefined"));
    }

    @Test
    @DisplayName("a failed parameter fill rolls back and can be retried")
    @SuppressWarnings("NullAway")
    void failedParameterFillCanBeRetried() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final AtomicReference<Boolean> invalidHookResult = new AtomicReference<>(true);
        final ValueId fallback = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, (variable, block, graph) ->
                invalidHookResult.get() ? null : fallback);
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaInst.Const(2)));
        ssa.define("x", left, leftValue);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(left);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(right);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));

        assertThatIllegalStateException()
                .isThrownBy(() -> ssa.seal(join))
                .withMessageContaining("SsaHooks.undefined");
        invalidHookResult.set(false);

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 1)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(cfg.successors(left).getFirst().arguments()).containsExactly(leftValue),
                () -> assertThat(cfg.successors(right).getFirst().arguments()).containsExactly(fallback));
    }

    @Test
    @DisplayName("a hook cannot call back into its active builder")
    void hookReentryRejected() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final AtomicReference<SsaBuilder<String, SsaInst>> reference = new AtomicReference<>();
        final SsaHooks<String, SsaInst> hooks = (variable, block, graph) ->
                reference.get().use(variable, block);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, hooks);
        reference.set(ssa);
        ssa.seal(cfg.entry());

        assertThatIllegalStateException()
                .isThrownBy(() -> ssa.use("x", cfg.entry()))
                .withMessageContaining("call back");
    }

    @Test
    @DisplayName("parameter callbacks observe allocation before removal")
    void hookCallbacksInOrder() {
        final ArrayList<String> callbacks = new ArrayList<>();
        final SsaHooks<String, SsaInst> hooks = new RecordingHooks(callbacks);
        final BuildResult result = buildEqualDiamond(hooks);

        assertAll(
                () -> assertThat(result.statistics).isEqualTo(new SsaStatistics(1, 1, 0)),
                () -> assertThat(callbacks).containsExactly("added x bb3 %2", "removed %2 %0"));
    }

    @Test
    @DisplayName("identical construction produces identical dumps and counters")
    void deterministicConstruction() {
        final BuildResult first = buildDiamond(false);
        final BuildResult second = buildDiamond(false);

        assertAll(
                () -> assertThat(SsaInsts.dump(first.cfg)).isEqualTo(SsaInsts.dump(second.cfg)),
                () -> assertThat(first.statistics).isEqualTo(second.statistics));
    }

    @Test
    @DisplayName("a removed source block is skipped during deferred argument flushing")
    void removedSourceIsSkippedAtFinish() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId removable = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId entryValue = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final ValueId otherValue = cfg.result(cfg.append(removable, new SsaInst.Const(2)));
        ssa.define("x", cfg.entry(), entryValue);
        ssa.define("x", removable, otherValue);
        cfg.append(cfg.entry(), new SsaInst.Jump(new BlockCall(join, List.of())));
        cfg.append(removable, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(removable);
        ssa.seal(join);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));
        cfg.removeBlock(removable);

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("a post-sealing successor call is skipped during deferred argument flushing")
    void postSealSuccessorIsSkippedAtFinish() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaInst.Const(10)));
        ssa.define("x", left, leftValue);
        final InstId leftTerminator = cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(left);
        final ValueId rightValue = cfg.result(cfg.append(right, new SsaInst.Const(20)));
        ssa.define("x", right, rightValue);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(right);
        ssa.seal(join);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));
        cfg.replace(leftTerminator, new SsaInst.Switch(List.of(
                new BlockCall(join, List.of()),
                new BlockCall(join, List.of()))));

        final SsaStatistics statistics = ssa.finish();

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(1, 0, 0)),
                () -> assertThat(cfg.successors(left)).containsExactly(
                        new BlockCall(join, List.of(leftValue)),
                        new BlockCall(join, List.of())),
                () -> assertThat(CfgVerifier.verify(cfg)).extracting(CfgProblem::kind)
                        .containsExactly(CfgProblem.Kind.ARGUMENT_COUNT));
    }

    /**
     * Builds a complete diamond whose arms supply equal or distinct values.
     *
     * @param equal whether both arms define the same entry value
     * @return the completed graph and counters
     */
    @NotNull
    private static BuildResult buildDiamond(final boolean equal) {
        if (equal) {
            return buildEqualDiamond(SsaInsts.zeroHook());
        }
        final UnfinishedDiamond diamond = buildUnfinishedDiamond();
        return new BuildResult(diamond.cfg, diamond.ssa.finish());
    }

    /**
     * Builds an equal-value diamond with a caller-supplied observer.
     *
     * @param hooks the construction callbacks
     * @return the completed graph and counters
     */
    @NotNull
    private static BuildResult buildEqualDiamond(@NotNull final SsaHooks<String, SsaInst> hooks) {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, hooks);
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId common = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(10)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        ssa.define("x", left, common);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(left);
        ssa.define("x", right, common);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(right);
        ssa.seal(join);
        cfg.append(join, new SsaInst.Return(ssa.use("x", join)));
        return new BuildResult(cfg, ssa.finish());
    }

    /**
     * Builds a distinct-value diamond immediately before argument flushing.
     *
     * @return the unfinished builder and its graph
     */
    @NotNull
    private static UnfinishedDiamond buildUnfinishedDiamond() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId join = cfg.addBlock();
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(left, List.of()),
                new BlockCall(right, List.of())));
        ssa.seal(cfg.entry());
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaInst.Const(10)));
        ssa.define("x", left, leftValue);
        cfg.append(left, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(left);
        final ValueId rightValue = cfg.result(cfg.append(right, new SsaInst.Const(20)));
        ssa.define("x", right, rightValue);
        cfg.append(right, new SsaInst.Jump(new BlockCall(join, List.of())));
        ssa.seal(right);
        ssa.seal(join);
        final ValueId merged = ssa.use("x", join);
        cfg.append(join, new SsaInst.Return(merged));
        return new UnfinishedDiamond(cfg, ssa, left, right);
    }

    /**
     * Carries a completed graph and its immutable construction counters.
     *
     * @param cfg the completed graph
     * @param statistics the completed counters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BuildResult(@NotNull Cfg<SsaInst> cfg, @NotNull SsaStatistics statistics) {
    }

    /**
     * Carries a diamond before deferred arguments have been written.
     *
     * @param cfg the graph
     * @param ssa the unfinished builder
     * @param left the left predecessor
     * @param right the right predecessor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnfinishedDiamond(@NotNull Cfg<SsaInst> cfg,
            @NotNull SsaBuilder<String, SsaInst> ssa,
            @NotNull BlockId left,
            @NotNull BlockId right) {
    }
    /**
     * Records allocation and removal callbacks for ordering assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingHooks implements SsaHooks<String, SsaInst> {

        /**
         * Destination receiving callback summaries.
         */
        @NotNull
        private final List<String> callbacks;

        /**
         * Creates a recording hook.
         *
         * @param callbacks the destination list
         */
        private RecordingHooks(@NotNull final List<String> callbacks) {
            this.callbacks = callbacks;
        }

        /**
         * Inserts one fallback value before the entry's first instruction.
         *
         * @param variable the missing variable
         * @param block the discovery block
         * @param cfg the graph receiving the value
         * @return the inserted value
         */
        @NotNull
        @Override
        public ValueId undefined(@NotNull final String variable,
                @NotNull final BlockId block,
                @NotNull final Cfg<SsaInst> cfg) {
            return cfg.result(cfg.insertBefore(
                    cfg.instructions(cfg.entry()).getFirst(),
                    new SsaInst.Undef()));
        }

        /**
         * Records one allocation notification.
         *
         * @param variable the represented variable
         * @param block the owning block
         * @param parameter the allocated parameter
         */
        @Override
        public void parameterAdded(@NotNull final String variable,
                @NotNull final BlockId block,
                @NotNull final ValueId parameter) {
            this.callbacks.add("added " + variable + " " + block + " " + parameter);
        }

        /**
         * Records one removal notification.
         *
         * @param parameter the removed parameter
         * @param replacement the replacement value
         */
        @Override
        public void parameterRemoved(@NotNull final ValueId parameter,
                @NotNull final ValueId replacement) {
            this.callbacks.add("removed " + parameter + " " + replacement);
        }
    }

}
