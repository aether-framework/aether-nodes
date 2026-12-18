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
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SCC-based removal of redundant block-parameter cycles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaMinimizerTest {

    /**
     * Stateless instruction adapter shared by minimizer fixtures.
     */
    @NotNull
    private static final SsaInsts INSTRUCTIONS = new SsaInsts();

    @Test
    @DisplayName("an irreducible two-block parameter cycle contracts to its one outside value")
    void irreducibleTwoBlockCycle() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId outer = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        ssa.define("x", cfg.entry(), outer);
        final ValueId firstRead = ssa.use("x", first);
        final ValueId secondRead = ssa.use("x", second);
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of())));
        cfg.append(first, new SsaInst.Jump(new BlockCall(second, List.of())));
        cfg.append(second, new SsaInst.Jump(new BlockCall(first, List.of())));
        ssa.seal(cfg.entry());
        ssa.seal(first);
        ssa.seal(second);
        final SsaStatistics statistics = ssa.finish();

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(statistics).isEqualTo(new SsaStatistics(2, 0, 0)),
                () -> assertThat(removed).isEqualTo(2),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(SsaInsts.dump(cfg)).isEqualTo("""
                        bb0:
                          %0 = const 7
                          %1 = const 1
                          branch %1, bb1(), bb2()
                        bb1:
                          jump bb2()
                        bb2:
                          jump bb1()
                        """),
                () -> assertThat(firstRead).isNotEqualTo(outer),
                () -> assertThat(secondRead).isNotEqualTo(outer));
    }

    @Test
    @DisplayName("a nested inner component contracts while its two-operand outer component survives")
    void nestedRedundantComponent() {
        final Cfg<SsaInst> cfg = nestedFixture();

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isEqualTo(2),
                () -> assertThat(cfg.parameters(new BlockId(1))).hasSize(1),
                () -> assertThat(cfg.parameters(new BlockId(2))).hasSize(1),
                () -> assertThat(cfg.parameters(new BlockId(3))).isEmpty(),
                () -> assertThat(cfg.parameters(new BlockId(4))).isEmpty(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(SsaInsts.dump(cfg)).isEqualTo("""
                        bb0:
                          %4 = const 1
                          %5 = const 2
                          switch bb1(%4), bb2(%5)
                        bb1(%0):
                          switch bb2(%0)
                        bb2(%1):
                          switch bb1(%1), bb3(), bb4()
                        bb3:
                          switch bb2(%1), bb4(), bb5()
                        bb4:
                          switch bb3()
                        bb5:
                          return %4
                        """));
    }

    @Test
    @DisplayName("a one-member inner component contracts within a surviving outer component")
    void oneMemberInnerComponent() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId third = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId a = cfg.addParameter(first);
        final ValueId b = cfg.addParameter(second);
        final ValueId c = cfg.addParameter(third);
        final ValueId one = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final ValueId two = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(2)));
        cfg.append(cfg.entry(), new SsaInst.Switch(List.of(
                new BlockCall(first, List.of(one)),
                new BlockCall(second, List.of(two)))));
        cfg.append(first, new SsaInst.Switch(List.of(
                new BlockCall(third, List.of(a)),
                new BlockCall(exit, List.of()))));
        cfg.append(second, new SsaInst.Jump(new BlockCall(first, List.of(b))));
        cfg.append(third, new SsaInst.Switch(List.of(
                new BlockCall(second, List.of(c)),
                new BlockCall(third, List.of(c)))));
        cfg.append(exit, new SsaInst.Return(one));

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isEqualTo(1),
                () -> assertThat(cfg.parameters(first)).containsExactly(a),
                () -> assertThat(cfg.parameters(second)).containsExactly(b),
                () -> assertThat(cfg.parameters(third)).isEmpty(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(SsaMinimizer.minimize(cfg)).isZero());
    }

    @Test
    @DisplayName("an unreachable component without an outside operand is retained")
    void unreachableComponentIsSkipped() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId firstParameter = cfg.addParameter(first);
        final ValueId secondParameter = cfg.addParameter(second);
        final ValueId result = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(0)));
        cfg.append(cfg.entry(), new SsaInst.Return(result));
        cfg.append(first, new SsaInst.Jump(new BlockCall(second, List.of(firstParameter))));
        cfg.append(second, new SsaInst.Jump(new BlockCall(first, List.of(secondParameter))));

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(cfg.parameters(first)).containsExactly(firstParameter),
                () -> assertThat(cfg.parameters(second)).containsExactly(secondParameter));
    }

    @Test
    @DisplayName("entry parameters survive even when an invalid predecessor supplies equal arguments")
    void entryParametersSurvive() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId back = cfg.addBlock();
        final ValueId first = cfg.addParameter(cfg.entry());
        final ValueId second = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new SsaInst.Jump(new BlockCall(back, List.of())));
        cfg.append(back, new SsaInst.Jump(new BlockCall(cfg.entry(), List.of(first, first))));

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(cfg.parameters(cfg.entry())).containsExactly(first, second));
    }

    @Test
    @DisplayName("a one-parameter component with equal arguments is removed")
    void trivialSingleParameter() {
        final Cfg<SsaInst> cfg = trivialFixture();

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isEqualTo(1),
                () -> assertThat(cfg.parameters(new BlockId(1))).isEmpty(),
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("parallel edges with different hand-built arguments retain their parameter")
    void parallelEdgesWithDifferentArgumentsSurvive() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId join = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(join);
        final ValueId first = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final ValueId second = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(2)));
        final ValueId condition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                condition,
                new BlockCall(join, List.of(first)),
                new BlockCall(join, List.of(second))));
        cfg.append(join, new SsaInst.Return(parameter));

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(cfg.parameters(join)).containsExactly(parameter),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("a short incoming call leaves its parameter and dependent parameters unchanged")
    void shortCallSkipsParameterAndDependents() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId malformed = cfg.addBlock();
        final BlockId dependent = cfg.addBlock();
        final ValueId malformedParameter = cfg.addParameter(malformed);
        final ValueId dependentParameter = cfg.addParameter(dependent);
        cfg.append(cfg.entry(), new SsaInst.Jump(new BlockCall(malformed, List.of())));
        cfg.append(malformed, new SsaInst.Jump(new BlockCall(dependent, List.of(malformedParameter))));
        cfg.append(dependent, new SsaInst.Return(dependentParameter));
        final String before = SsaInsts.dump(cfg);

        final int removed = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(SsaInsts.dump(cfg)).isEqualTo(before),
                () -> assertThat(cfg.parameters(malformed)).containsExactly(malformedParameter),
                () -> assertThat(cfg.parameters(dependent)).containsExactly(dependentParameter));
    }

    @Test
    @DisplayName("graphs without non-entry parameter candidates return zero")
    void noCandidates() {
        final Cfg<SsaInst> empty = Cfg.create(INSTRUCTIONS);
        final Cfg<SsaInst> entryOnly = Cfg.create(INSTRUCTIONS);
        entryOnly.addParameter(entryOnly.entry());

        assertAll(
                () -> assertThat(SsaMinimizer.minimize(empty)).isZero(),
                () -> assertThat(SsaMinimizer.minimize(entryOnly)).isZero());
    }

    @Test
    @DisplayName("minimization is idempotent and leaves no aliases")
    void idempotentAndCompactsAliases() {
        final Cfg<SsaInst> cfg = trivialFixture();

        final int first = SsaMinimizer.minimize(cfg);
        final int second = SsaMinimizer.minimize(cfg);

        assertAll(
                () -> assertThat(first).isEqualTo(1),
                () -> assertThat(second).isZero(),
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("null CFG is rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void nullRejected() {
        assertThatNullPointerException()
                .isThrownBy(() -> SsaMinimizer.minimize(null))
                .withMessageContaining("cfg");
    }

    /**
     * Builds the four-parameter nested-component fixture.
     *
     * @return the complete valid CFG
     */
    @NotNull
    private static Cfg<SsaInst> nestedFixture() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId third = cfg.addBlock();
        final BlockId fourth = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId a = cfg.addParameter(first);
        final ValueId b = cfg.addParameter(second);
        final ValueId c = cfg.addParameter(third);
        final ValueId d = cfg.addParameter(fourth);
        final ValueId one = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        final ValueId two = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(2)));
        cfg.append(cfg.entry(), new SsaInst.Switch(List.of(
                new BlockCall(first, List.of(one)),
                new BlockCall(second, List.of(two)))));
        cfg.append(first, new SsaInst.Switch(List.of(new BlockCall(second, List.of(a)))));
        cfg.append(second, new SsaInst.Switch(List.of(
                new BlockCall(first, List.of(b)),
                new BlockCall(third, List.of(b)),
                new BlockCall(fourth, List.of(b)))));
        cfg.append(third, new SsaInst.Switch(List.of(
                new BlockCall(second, List.of(c)),
                new BlockCall(fourth, List.of(c)),
                new BlockCall(exit, List.of()))));
        cfg.append(fourth, new SsaInst.Switch(List.of(new BlockCall(third, List.of(d)))));
        cfg.append(exit, new SsaInst.Return(one));
        return cfg;
    }

    /**
     * Builds one redundant parameter fed by two equal parallel-edge arguments.
     *
     * @return the complete valid CFG
     */
    @NotNull
    private static Cfg<SsaInst> trivialFixture() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId join = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(join);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                value,
                new BlockCall(join, List.of(value)),
                new BlockCall(join, List.of(value))));
        cfg.append(join, new SsaInst.Return(parameter));
        return cfg;
    }
}
