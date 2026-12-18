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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.graph.StronglyConnectedComponents;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes structuring modes against direct CFG interpretation and structural invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructurerFuzzTest {

    @FuzzTest
    @DisplayName("generated CFGs preserve outcomes and traces through dispatch and splitting")
    void fuzzStructure(@NotNull final byte[] data) {
        final Cfg<StructInst> cfg = RandomCfgs.fromBytes(data);
        final List<StructureOptions> modes = List.of(
                StructureOptions.defaults(),
                StructureOptions.defaults().withNodeSplitting(200),
                StructureOptions.defaults().withNodeSplitting(4));
        for (int mode = 0; mode < modes.size(); mode++) {
            final int[] next = {cfg.valueCapacity()};
            final StructuredFunction function = Structurer.structure(
                    cfg,
                    () -> new ValueId(next[0]++),
                    modes.get(mode));
            StructureChecks.check(cfg, function);
            for (int assignment = 0; assignment < 2; assignment++) {
                final Map<ValueId, Long> initial = initialValues(cfg, data.length, assignment);
                final CfgInterpreter.Result direct = CfgInterpreter.run(cfg, initial, 200);
                final CfgInterpreter.Result structured = TreeInterpreter.run(function, cfg, initial, 200);
                require(direct.equals(structured), "structured execution differs from direct CFG execution");
            }
        }
    }

    @Test
    @DisplayName("named fuzz seeds decode to their advertised control shapes")
    void namedSeedsCoverTheirAdvertisedControlShapes() throws IOException {
        assertThat(seed("empty")).isEmpty();
        assertThat(terminatorOf(seed("single-return"), 0)).isInstanceOf(StructInst.Return.class);
        final Cfg<StructInst> ifElse = RandomCfgs.fromBytes(seed("if-else"));
        assertThat(terminatorOf(seed("if-else"), 0)).isInstanceOf(StructInst.Branch.class);
        assertThat(hasCycle(ifElse)).isFalse();
        final Cfg<StructInst> loop = RandomCfgs.fromBytes(seed("loop"));
        assertThat(hasCycle(loop)).isTrue();
        assertThat(RandomCfgs.isIrreducible(loop)).isFalse();
        final Cfg<StructInst> irreducible = RandomCfgs.fromBytes(seed("irreducible"));
        assertThat(RandomCfgs.isIrreducible(irreducible)).isTrue();
        final Cfg<StructInst> nested = RandomCfgs.fromBytes(seed("nested-irreducible"));
        assertThat(RandomCfgs.isIrreducible(nested)).isTrue();
        assertThat(nonTrivialComponentCount(nested)).isGreaterThanOrEqualTo(2);
        assertThat(hasSwitchWithArguments(RandomCfgs.fromBytes(seed("switch-args")))).isTrue();
        assertThat(hasSelfLoopParameterSwap(RandomCfgs.fromBytes(seed("swap")))).isTrue();
    }

    /**
     * Loads one committed fuzz input from this test class's resource directory.
     *
     * @param name the resource file name
     * @return the complete seed bytes
     * @throws IOException if the resource cannot be read
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "StructurerFuzzTestInputs/fuzzStructure/" + Objects.requireNonNull(name, "name");
        try (InputStream input = Objects.requireNonNull(StructurerFuzzTest.class.getResourceAsStream(path), path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Returns one decoded seed's terminal instruction at a block index.
     *
     * @param bytes the seed to decode
     * @param block the block index to inspect
     * @return the terminal instruction
     */
    @NotNull
    private static StructInst terminatorOf(@NotNull final byte[] bytes, final int block) {
        final Cfg<StructInst> cfg = RandomCfgs.fromBytes(bytes);
        return cfg.instruction(Objects.requireNonNull(cfg.terminator(new BlockId(block)), "terminator"));
    }

    /**
     * Reports whether a graph contains any non-trivial strongly connected component.
     *
     * @param cfg the graph to inspect
     * @return {@code true} when the graph contains a control-flow cycle
     */
    private static boolean hasCycle(@NotNull final Cfg<StructInst> cfg) {
        return nonTrivialComponentCount(cfg) != 0;
    }

    /**
     * Counts non-trivial strongly connected components in one graph.
     *
     * @param cfg the graph to inspect
     * @return a non-negative component count
     */
    private static int nonTrivialComponentCount(@NotNull final Cfg<StructInst> cfg) {
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(cfg.asGraph());
        int count = 0;
        for (int component = 0; component < components.componentCount(); component++) {
            if (!components.isTrivial(component)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Reports whether a graph contains a multi-way call with at least one argument.
     *
     * @param cfg the graph to inspect
     * @return {@code true} when a switch edge carries arguments
     */
    private static boolean hasSwitchWithArguments(@NotNull final Cfg<StructInst> cfg) {
        for (final BlockId block : cfg.blocks()) {
            final StructInst terminator = cfg.instruction(
                    Objects.requireNonNull(cfg.terminator(block), "terminator"));
            if (terminator instanceof StructInst.Switch) {
                for (final BlockCall call : cfg.successors(block)) {
                    if (!call.arguments().isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Reports whether a graph contains a self call that exchanges two block parameters.
     *
     * @param cfg the graph to inspect
     * @return {@code true} when a self-loop carries a parameter swap
     */
    private static boolean hasSelfLoopParameterSwap(@NotNull final Cfg<StructInst> cfg) {
        for (final BlockId block : cfg.blocks()) {
            final List<ValueId> parameters = cfg.parameters(block);
            if (parameters.size() < 2) {
                continue;
            }
            for (final BlockCall call : cfg.successors(block)) {
                if (call.target().equals(block)
                        && call.arguments().size() >= 2
                        && call.arguments().getFirst().equals(parameters.get(1))
                        && call.arguments().get(1).equals(parameters.getFirst())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Creates deterministic initial local values for a fuzz execution.
     *
     * @param cfg the generated graph
     * @param salt input-length salt
     * @param assignment assignment index
     * @return initial local storage
     */
    @NotNull
    private static Map<ValueId, Long> initialValues(@NotNull final Cfg<StructInst> cfg,
            final int salt,
            final int assignment) {
        final Map<ValueId, Long> values = new HashMap<>();
        for (int index = 0; index < cfg.valueCapacity(); index++) {
            values.put(new ValueId(index), Math.floorMod(19L * salt + 7L * assignment + index, 17L) - 8L);
        }
        return values;
    }

    /**
     * Raises a plain assertion failure for a fuzz invariant.
     *
     * @param condition whether the invariant holds
     * @param message failure text
     * @throws AssertionError if {@code condition} is false
     */
    private static void require(final boolean condition, @NotNull final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
