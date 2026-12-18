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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parameter removal, definition shifting and incoming-call rewriting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgParameterTest {

    @Test
    @DisplayName("removing a middle parameter rewrites every incoming call and shifts definitions")
    void removesMiddleParameter() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final BlockId firstSource = cfg.addBlock();
        final BlockId secondSource = cfg.addBlock();
        final ValueId firstParameter = cfg.addParameter(target);
        final ValueId removedParameter = cfg.addParameter(target);
        final ValueId lastParameter = cfg.addParameter(target);
        final ValueId entryValue = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(entryValue));
        final List<ValueId> firstArguments = constants(cfg, firstSource, 10);
        final List<ValueId> secondArguments = constants(cfg, secondSource, 20);
        cfg.append(firstSource, new TestInst.Jump(new BlockCall(target, firstArguments)));
        cfg.append(secondSource, new TestInst.Jump(new BlockCall(target, secondArguments)));
        cfg.append(target, new TestInst.Return(lastParameter));

        cfg.removeParameter(target, 1);

        assertAll(
                () -> assertThat(cfg.parameters(target)).containsExactly(firstParameter, lastParameter),
                () -> assertThat(cfg.isDefined(removedParameter)).isFalse(),
                () -> assertThat(cfg.definition(lastParameter))
                        .isEqualTo(new ValueDef.Parameter(target, 1)),
                () -> assertThat(cfg.successors(firstSource).getFirst().arguments()).containsExactly(
                        firstArguments.get(0), firstArguments.get(2)),
                () -> assertThat(cfg.successors(secondSource).getFirst().arguments()).containsExactly(
                        secondArguments.get(0), secondArguments.get(2)),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty());
    }

    @Test
    @DisplayName("two calls from the same branch each lose the requested argument")
    void rewritesBothArmsFromOneTerminator() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final BlockId source = cfg.addBlock();
        final ValueId removedParameter = cfg.addParameter(target);
        final ValueId retainedParameter = cfg.addParameter(target);
        final ValueId condition = cfg.addParameter(source);
        final ValueId trueFirst = cfg.addParameter(source);
        final ValueId trueSecond = cfg.addParameter(source);
        final ValueId falseFirst = cfg.addParameter(source);
        final ValueId falseSecond = cfg.addParameter(source);
        cfg.append(source, new TestInst.Branch(
                condition,
                new BlockCall(target, List.of(trueFirst, trueSecond)),
                new BlockCall(target, List.of(falseFirst, falseSecond))));
        cfg.append(target, new TestInst.Return(retainedParameter));

        cfg.removeParameter(target, 0);

        assertAll(
                () -> assertThat(cfg.isDefined(removedParameter)).isFalse(),
                () -> assertThat(cfg.successors(source)).containsExactly(
                        new BlockCall(target, List.of(trueSecond)),
                        new BlockCall(target, List.of(falseSecond))));
    }

    @Test
    @DisplayName("a short incoming call is left unchanged when it lacks the removed position")
    void leavesShortIncomingCallUnchanged() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final BlockId source = cfg.addBlock();
        final ValueId targetFirst = cfg.addParameter(target);
        cfg.addParameter(target);
        final ValueId targetThird = cfg.addParameter(target);
        final ValueId argument = cfg.result(cfg.append(source, new TestInst.Const(1)));
        cfg.append(source, new TestInst.Jump(new BlockCall(target, List.of(argument))));
        cfg.append(target, new TestInst.Return(targetThird));
        final ValueId entryValue = cfg.addParameter(cfg.entry());
        cfg.append(cfg.entry(), new TestInst.Return(entryValue));

        cfg.removeParameter(target, 1);

        assertAll(
                () -> assertThat(cfg.parameters(target)).containsExactly(targetFirst, targetThird),
                () -> assertThat(cfg.successors(source).getFirst().arguments()).containsExactly(argument),
                () -> assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                        CfgProblem.Kind.ARGUMENT_COUNT,
                        source,
                        new InstId(1),
                        "the call to bb1 passes 1 arguments but the block declares 2 parameters")));
    }

    @Test
    @DisplayName("entry parameters shift without incoming-call work")
    void removesEntryParameter() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId first = cfg.addParameter(cfg.entry());
        final ValueId second = cfg.addParameter(cfg.entry());
        final ValueId third = cfg.addParameter(cfg.entry());

        cfg.removeParameter(cfg.entry(), 1);

        assertAll(
                () -> assertThat(cfg.parameters(cfg.entry())).containsExactly(first, third),
                () -> assertThat(cfg.isDefined(second)).isFalse(),
                () -> assertThat(cfg.definition(third))
                        .isEqualTo(new ValueDef.Parameter(cfg.entry(), 1)),
                () -> assertThatThrownBy(() -> cfg.removeParameter(cfg.entry(), 2))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    /**
     * Appends three constants to a block and returns their result values.
     *
     * @param cfg the graph receiving instructions
     * @param block the source block
     * @param base the first literal value
     * @return the three ordered result values
     */
    @NotNull
    private static List<ValueId> constants(@NotNull final Cfg<TestInst> cfg,
            @NotNull final BlockId block,
            final int base) {
        return List.of(
                cfg.result(cfg.append(block, new TestInst.Const(base))),
                cfg.result(cfg.append(block, new TestInst.Const(base + 1L))),
                cfg.result(cfg.append(block, new TestInst.Const(base + 2L))));
    }
}
