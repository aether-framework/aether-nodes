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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially compares structured-source and finished-SSA interpretation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaDifferentialTest {

    /**
     * Stateless adapter shared by direct minimizer fixtures.
     */
    @NotNull
    private static final SsaInsts INSTRUCTIONS = new SsaInsts();

    /**
     * Fixed reproducible generator seeds.
     */
    @NotNull
    private static final int[] SEEDS = {
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28,
        29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55,
        56, 57, 58, 59, 60, 61, 62, 63, 64, 65, 66, 67, 68, 69, 70, 71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82,
        83, 84, 85, 86, 87, 88, 89, 90, 91, 92, 93, 94, 95, 96, 97, 98, 99, 100, 101, 102, 103, 104, 105, 106, 107,
        108, 109, 110, 111, 112, 113, 114, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128,
        129, 130, 131, 132, 133, 134, 135, 136, 137, 138, 139, 140, 141, 142, 143, 144, 145, 146, 147, 148, 149,
        150, 151, 152, 153, 154, 155, 156, 157, 158, 159, 160, 161, 162, 163, 164, 165, 166, 167, 168, 169, 170,
        171, 172, 173, 174, 175, 176, 177, 178, 179, 180, 181, 182, 183, 184, 185, 186, 187, 188, 189, 190, 191,
        192, 193, 194, 195, 196, 197, 198, 199
    };

    /**
     * Three literal free-variable assignments used for every generated program.
     */
    @NotNull
    private static final List<Map<String, Long>> INPUTS = List.of(
            Map.of("input", -7L),
            Map.of("input", 0L),
            Map.of("input", 11L));

    @Test
    @DisplayName("two hundred structured programs preserve semantics through construction and minimization")
    void randomProgramsMatchReferenceInterpreter() {
        for (final int seed : SEEDS) {
            final StructuredProgram program = StructuredProgram.random(seed);
            for (final Map<String, Long> inputs : INPUTS) {
                final long expected = program.interpret(inputs);
                final Cfg<SsaInst> cfg = program.lower(inputs);
                final Cfg<SsaInst> duplicate = program.lower(inputs);
                final String dump = SsaInsts.dump(cfg);

                assertAll(
                        () -> assertThat(CfgVerifier.verify(cfg))
                                .as("seed %s before minimization", seed)
                                .isEmpty(),
                        () -> assertThat(SsaInterpreter.evaluate(cfg))
                                .as("seed %s before minimization", seed)
                                .isEqualTo(expected),
                        () -> assertThat(SsaInsts.dump(duplicate))
                                .as("seed %s deterministic dump", seed)
                                .isEqualTo(dump));

                SsaMinimizer.minimize(cfg);

                assertAll(
                        () -> assertThat(CfgVerifier.verify(cfg))
                                .as("seed %s after minimization", seed)
                                .isEmpty(),
                        () -> assertThat(SsaInterpreter.evaluate(cfg))
                                .as("seed %s after minimization", seed)
                                .isEqualTo(expected));
            }
        }
    }

    @Test
    @DisplayName("an irreducible parameter cycle preserves its result through a non-vacuous minimization")
    void irreducibleCyclePreservesResultThroughMinimization() {
        final Cfg<SsaInst> cfg = Cfg.create(INSTRUCTIONS);
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId firstParameter = cfg.addParameter(first);
        final ValueId secondParameter = cfg.addParameter(second);
        final ValueId result = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(7)));
        final ValueId entryCondition = cfg.result(cfg.append(cfg.entry(), new SsaInst.Const(1)));
        cfg.append(cfg.entry(), new SsaInst.Branch(
                entryCondition,
                new BlockCall(first, List.of(result)),
                new BlockCall(second, List.of(result))));
        final ValueId exitCondition = cfg.result(cfg.append(first, new SsaInst.Const(0)));
        cfg.append(first, new SsaInst.Branch(
                exitCondition,
                new BlockCall(second, List.of(firstParameter)),
                new BlockCall(exit, List.of())));
        cfg.append(second, new SsaInst.Jump(new BlockCall(first, List.of(secondParameter))));
        cfg.append(exit, new SsaInst.Return(result));

        final long before = SsaInterpreter.evaluate(cfg);
        final int removed = SsaMinimizer.minimize(cfg);
        final long after = SsaInterpreter.evaluate(cfg);

        assertAll(
                () -> assertThat(before).isEqualTo(7L),
                () -> assertThat(removed).isEqualTo(2),
                () -> assertThat(CfgVerifier.verify(cfg)).isEmpty(),
                () -> assertThat(after).isEqualTo(before),
                () -> assertThat(SsaMinimizer.minimize(cfg)).isZero());
    }
}
