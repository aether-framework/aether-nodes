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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies acyclic aliases, iterative resolution and instruction compaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgAliasTest {

    @Test
    @DisplayName("self aliases, cycles and re-aliasing are rejected")
    void rejectsInvalidAliases() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId first = cfg.addParameter(cfg.entry());
        final ValueId second = cfg.addParameter(cfg.entry());
        final ValueId third = cfg.addParameter(cfg.entry());

        assertThatIllegalArgumentException().isThrownBy(() -> cfg.alias(first, first));
        cfg.alias(first, second);
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> cfg.alias(second, first)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.alias(first, third))
                        .withMessage("%0 is already aliased"));
    }

    @Test
    @DisplayName("removed values cannot participate in new aliases")
    void rejectsRemovedValues() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final InstId instruction = cfg.append(cfg.entry(), new TestInst.Const(1));
        final ValueId removed = cfg.result(instruction);
        final ValueId live = cfg.addParameter(cfg.entry());
        cfg.remove(instruction);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.alias(removed, live))
                        .withMessage("%0 was removed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.alias(live, removed))
                        .withMessage("%0 was removed"));
    }

    @Test
    @DisplayName("one hundred thousand aliases resolve iteratively and compress their paths")
    void resolvesDeepChainIteratively() {
        final int chainLength = 100_000;
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId[] values = new ValueId[chainLength + 1];
        for (int index = 0; index < values.length; index++) {
            values[index] = cfg.addParameter(cfg.entry());
        }
        for (int index = 0; index < chainLength; index++) {
            cfg.alias(values[index], values[index + 1]);
        }

        final ValueId terminal = values[chainLength];
        assertThat(cfg.resolve(values[0])).isEqualTo(terminal);
        for (final ValueId value : values) {
            assertThat(cfg.resolve(value)).isEqualTo(terminal);
        }
    }

    @Test
    @DisplayName("compaction maps ordinary and block-call operands once and clears aliases")
    void compactsInstructionOperandsAndCalls() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        cfg.addParameter(target);
        final TestInst.Const unaffected = new TestInst.Const(1);
        final InstId constant = cfg.append(cfg.entry(), unaffected);
        final InstId add = cfg.append(cfg.entry(), new TestInst.Add(from, from));
        final InstId jump = cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(target, List.of(from))));
        cfg.alias(from, to);
        final long before = cfg.version();

        cfg.compactAliases();

        assertAll(
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(cfg.version()).isEqualTo(before + 1),
                () -> assertThat(cfg.instruction(constant)).isSameAs(unaffected),
                () -> assertThat(cfg.instruction(add)).isEqualTo(new TestInst.Add(to, to)),
                () -> assertThat(cfg.instruction(jump))
                        .isEqualTo(new TestInst.Jump(new BlockCall(target, List.of(to)))),
                () -> assertThat(cfg.successors(cfg.entry())).containsExactly(
                        new BlockCall(target, List.of(to))),
                () -> assertThat(cfg.resolve(from)).isEqualTo(from));
    }

    @Test
    @DisplayName("compaction preserves undefined operands while clearing known aliases")
    void compactsAliasesAroundUndefinedOperands() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ValueId from = cfg.addParameter(cfg.entry());
        final ValueId to = cfg.addParameter(cfg.entry());
        final ValueId undefined = new ValueId(9999);
        final InstId use = cfg.append(cfg.entry(), new TestInst.Return(undefined));
        cfg.alias(from, to);

        cfg.compactAliases();

        assertAll(
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(cfg.instruction(use)).isEqualTo(new TestInst.Return(undefined)),
                () -> assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                        CfgProblem.Kind.UNDEFINED_VALUE,
                        cfg.entry(),
                        use,
                        "%9999 was never defined")));
    }

    @Test
    @DisplayName("copy preserves aliases in an independent zero-version table")
    void copiesAliasesIndependently() {
        final Cfg<TestInst> original = Cfg.create(new TestInsts());
        final ValueId from = original.addParameter(original.entry());
        final ValueId to = original.addParameter(original.entry());
        original.alias(from, to);
        final Cfg<TestInst> copy = original.copy();

        original.compactAliases();

        assertAll(
                () -> assertThat(original.hasAliases()).isFalse(),
                () -> assertThat(copy.hasAliases()).isTrue(),
                () -> assertThat(copy.resolve(from)).isEqualTo(to),
                () -> assertThat(copy.version()).isZero());
    }

    @Test
    @DisplayName("compaction without aliases is a version-preserving no-op")
    void skipsCompactionWithoutAliases() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        cfg.append(cfg.entry(), new TestInst.Const(1));
        final long version = cfg.version();

        cfg.compactAliases();

        assertAll(
                () -> assertThat(cfg.hasAliases()).isFalse(),
                () -> assertThat(cfg.version()).isEqualTo(version));
    }
}
