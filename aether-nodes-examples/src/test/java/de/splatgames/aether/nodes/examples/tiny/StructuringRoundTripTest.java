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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.structure.StructureOptions;
import de.splatgames.aether.nodes.ir.structure.StructuredFunction;
import de.splatgames.aether.nodes.ir.structure.Structurer;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differentially checks both structuring modes against an independent CFG interpreter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructuringRoundTripTest {

    /**
     * Number of deterministic graph seeds covered by the differential test.
     */
    private static final int SEEDS = 200;

    /**
     * WebAssembly instruction budget for every emitted run.
     */
    private static final long WASM_FUEL = 4_000L;

    @Test
    @DisplayName("random CFGs agree with the interpreter in dispatch and node-splitting modes")
    void randomCfgsAgreeWithTheInterpreter() {
        final List<StructureOptions> modes = List.of(
                StructureOptions.defaults(),
                StructureOptions.defaults().withNodeSplitting(200));
        int dispatches = 0;
        int returned = 0;
        int exhausted = 0;
        for (long seed = 0L; seed < SEEDS; seed++) {
            final Cfg<SsaLoop.Inst> cfg = FlowCfgs.of(seed);
            if (usesDispatch(cfg)) {
                dispatches++;
            }
            for (final StructureOptions mode : modes) {
                final DecodedModule module = WasmReader.read(
                        WasmFromStructure.compile("run", cfg, mode).bytes(),
                        WasmFeatures.wasm2()).moduleOrThrow();
                assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2()),
                        "seed=" + seed + ", mode=" + mode);
                final long instructionCount = module.functions().getFirst().body().instructionCount();
                for (int inputIndex = 0; inputIndex < 4; inputIndex++) {
                    final long[] input = {
                            Math.floorMod(31L * seed + 17L * inputIndex, 23L) - 11L,
                            Math.floorMod(7L * seed + 5L * inputIndex, 13L) - 6L
                    };
                    final String context = "seed=" + seed + ", mode=" + mode
                            + ", input=[" + input[0] + ", " + input[1] + ']';
                    final WasmSubsetInterpreter.Outcome wasm =
                            WasmSubsetInterpreter.run(module, "run", input, WASM_FUEL);
                    if (wasm instanceof WasmSubsetInterpreter.Returned value) {
                        returned++;
                        final FlowInterpreter.Returned flow = assertInstanceOf(
                                FlowInterpreter.Returned.class,
                                FlowInterpreter.run(cfg, input, 4_001L * (instructionCount + 1L)),
                                context);
                        assertEquals(value.value(), flow.value(), context);
                    } else {
                        exhausted++;
                        final long blockFuel = WASM_FUEL / (instructionCount + 1L) - 1L;
                        if (blockFuel > 0L) {
                            assertInstanceOf(
                                    FlowInterpreter.OutOfFuel.class,
                                    FlowInterpreter.run(cfg, input, blockFuel),
                                    context);
                        }
                    }
                }
            }
        }
        assertTrue(dispatches >= 20, "dispatch CFGs=" + dispatches);
        assertTrue(returned >= 400, "returned runs=" + returned);
        assertTrue(exhausted >= 100, "out-of-fuel runs=" + exhausted);
    }

    @Test
    @DisplayName("the deterministic generator is not one fixed graph")
    void generatorIsNotAFixedFixture() {
        final Set<Integer> counts = new HashSet<>();
        for (long seed = 0L; seed < SEEDS; seed++) {
            counts.add(FlowCfgs.of(seed).blocks().size());
        }

        assertTrue(counts.size() > 1, "generated block counts=" + counts);
    }

    private static boolean usesDispatch(@NotNull final Cfg<SsaLoop.Inst> cfg) {
        final int[] nextLocal = {cfg.valueCapacity()};
        final StructuredFunction function = Structurer.structure(
                cfg, () -> new ValueId(nextLocal[0]++), StructureOptions.defaults());
        return function.dispatchLocal() != null;
    }
}
