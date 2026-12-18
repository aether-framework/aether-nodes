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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially verifies structured execution against direct CFG execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurerDifferentialTest {

    /**
     * Number of deterministic generated graphs.
     */
    private static final int SEEDS = 2_000;

    /**
     * Block-entry fuel shared by both interpreters.
     */
    private static final int FUEL = 200;

    @Test
    @DisplayName("two thousand reducible and irreducible CFGs preserve outcomes and complete traces in every mode")
    void structuredExecutionMatchesCfgExecution() {
        final List<StructureOptions> modes = List.of(
                StructureOptions.defaults(),
                StructureOptions.defaults().withNodeSplitting(200),
                StructureOptions.defaults().withNodeSplitting(4));
        int irreducible = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            final Cfg<StructInst> cfg = RandomCfgs.of(seed);
            if (RandomCfgs.isIrreducible(cfg)) {
                irreducible++;
            }
            for (int mode = 0; mode < modes.size(); mode++) {
                final int[] next = {cfg.valueCapacity()};
                final StructuredFunction function = Structurer.structure(
                        cfg,
                        () -> new ValueId(next[0]++),
                        modes.get(mode));
                StructureChecks.check(cfg, function);
                for (int assignment = 0; assignment < 6; assignment++) {
                    final Map<ValueId, Long> initial = initialValues(cfg, seed, assignment);
                    final CfgInterpreter.Result expected = CfgInterpreter.run(cfg, initial, FUEL);
                    final CfgInterpreter.Result actual = TreeInterpreter.run(function, cfg, initial, FUEL);
                    assertThat(actual)
                            .as("seed %s mode %s assignment %s", seed, mode, assignment)
                            .isEqualTo(expected);
                }
            }
        }
        assertThat(irreducible).isGreaterThanOrEqualTo(SEEDS / 10);
    }

    @Test
    @DisplayName("every seed contributes a generated CFG instead of a periodic fixed fixture")
    void everySeedContributesAGeneratedCfg() {
        final Set<Integer> blockCounts = new HashSet<>();
        for (int seed = 0; seed < SEEDS; seed += 5) {
            blockCounts.add(RandomCfgs.of(seed).blockCapacity());
        }
        assertThat(blockCounts).hasSizeGreaterThan(1);
    }

    @Test
    @DisplayName("a cross-block loop-header parameter swap preserves values and trace in every mode")
    void crossBlockLoopHeaderSwapPreservesValuesAndTrace() {
        final Cfg<StructInst> cfg = headerParameterSwap();
        final List<StructureOptions> modes = List.of(
                StructureOptions.defaults(),
                StructureOptions.defaults().withNodeSplitting(200),
                StructureOptions.defaults().withNodeSplitting(4));
        final CfgInterpreter.Result expected = CfgInterpreter.run(cfg, Map.of(), FUEL);
        for (final StructureOptions mode : modes) {
            final int[] next = {cfg.valueCapacity()};
            final StructuredFunction function = Structurer.structure(
                    cfg,
                    () -> new ValueId(next[0]++),
                    mode);
            StructureChecks.check(cfg, function);
            assertThat(TreeInterpreter.run(function, cfg, Map.of(), FUEL))
                    .as("mode %s", mode)
                    .isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("a terminator-only jump records one action node and one differential trace entry")
    void terminatorOnlyJumpContributesOneEntryToDifferentialTrace() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId intermediate = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        cfg.result(cfg.append(cfg.entry(), new StructInst.Const(7)));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(intermediate, List.of())));
        cfg.append(intermediate, new StructInst.Jump(new BlockCall(exit, List.of())));
        final ValueId result = cfg.result(cfg.append(exit, new StructInst.Const(9)));
        cfg.append(exit, new StructInst.Return(result));

        final StructuredFunction function = Structurer.structure(
                cfg,
                () -> new ValueId(cfg.valueCapacity()));

        assertThat(StructureText.print(function.root()))
                .contains("actions bb0", "actions bb1", "actions bb2");
        assertThat(TreeInterpreter.run(function, cfg, Map.of(), FUEL))
                .isEqualTo(CfgInterpreter.run(cfg, Map.of(), FUEL));
    }

    /**
     * Builds a two-pass loop whose body swaps the distinct header parameters on its back edge.
     *
     * @return a verified graph returning the swapped first parameter
     */
    @NotNull
    private static Cfg<StructInst> headerParameterSwap() {
        final Cfg<StructInst> cfg = Cfg.create(StructInsts.INSTANCE);
        final BlockId header = cfg.addBlock();
        final BlockId body = cfg.addBlock();
        final BlockId exit = cfg.addBlock();
        final ValueId left = cfg.addParameter(header);
        final ValueId right = cfg.addParameter(header);
        final ValueId first = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(1)));
        final ValueId second = cfg.result(cfg.append(cfg.entry(), new StructInst.Const(2)));
        cfg.append(cfg.entry(), new StructInst.Jump(new BlockCall(header, List.of(first, second))));
        final ValueId repeat = cfg.result(cfg.append(header, new StructInst.Less(left, right)));
        cfg.append(header, new StructInst.Branch(
                repeat,
                new BlockCall(body, List.of()),
                new BlockCall(exit, List.of())));
        cfg.append(body, new StructInst.Jump(new BlockCall(header, List.of(right, left))));
        cfg.append(exit, new StructInst.Return(left));
        return cfg;
    }

    /**
     * Creates deterministic initial values for every allocated CFG local.
     *
     * @param cfg the graph whose value space is initialized
     * @param seed the graph seed
     * @param assignment the assignment index
     * @return mutable-independent initial storage
     */
    @NotNull
    private static Map<ValueId, Long> initialValues(@NotNull final Cfg<StructInst> cfg,
            final int seed,
            final int assignment) {
        final Map<ValueId, Long> values = new HashMap<>();
        for (int index = 0; index < cfg.valueCapacity(); index++) {
            final long value = Math.floorMod(31L * seed + 17L * assignment + 13L * index, 23L) - 11L;
            values.put(new ValueId(index), value);
        }
        return values;
    }
}
