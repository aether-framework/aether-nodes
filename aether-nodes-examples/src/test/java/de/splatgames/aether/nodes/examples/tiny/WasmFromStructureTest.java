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

import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.ir.structure.StructureOptions;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.text.WatOptions;
import de.splatgames.aether.nodes.wasm.text.WatPrinter;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies structured CFG emission for loops, irreducible flow and boundary graph shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmFromStructureTest {

    @Test
    @DisplayName("the structured SSA loop validates and returns ten")
    void emitsLoop() {
        final DecodedModule module = compile(SsaLoop.buildLoop(), StructureOptions.defaults());

        final String wat = WatPrinter.toString(module, WatOptions.defaults());

        assertAll(
                () -> assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2())),
                () -> assertEquals(new WasmSubsetInterpreter.Returned(10L),
                        WasmSubsetInterpreter.run(module, "run", new long[0], 10_000L)),
                () -> Golden.assertMatches(
                        Path.of("src/test/resources/examples/tiny-demos/loop-structured.wat"), wat),
                () -> assertTrue(wat.endsWith("\n")));
    }

    @Test
    @DisplayName("irreducible flow agrees in dispatch and node-splitting modes")
    void emitsIrreducibleFlow() {
        final Cfg<SsaLoop.Inst> cfg = irreducible();
        final long[] inputs = {0L, 1L, 3L, 7L, -4_294_967_295L, 2L};
        final long[] expected = {100L, 200L, 5L, 5L, 5L, 5L};
        final List<StructureOptions> modes = List.of(
                StructureOptions.defaults(),
                StructureOptions.defaults().withNodeSplitting(200));

        for (final StructureOptions mode : modes) {
            final DecodedModule module = compile(cfg, mode);
            assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2()));
            for (int index = 0; index < inputs.length; index++) {
                assertEquals(new WasmSubsetInterpreter.Returned(expected[index]),
                        WasmSubsetInterpreter.run(module, "run", new long[]{inputs[index]}, 10_000L),
                        "mode=" + mode + ", input=" + inputs[index]);
            }
        }
    }

    @Test
    @DisplayName("a one-block function emits without synthetic control flow")
    void emitsOneBlock() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(17L)));
        cfg.append(cfg.entry(), new SsaLoop.Return(value));
        final DecodedModule module = compile(cfg, StructureOptions.defaults());

        assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2()));
        assertEquals(new WasmSubsetInterpreter.Returned(17L),
                WasmSubsetInterpreter.run(module, "run", new long[0], 100L));
    }

    @Test
    @DisplayName("an unverified CFG is rejected before emission")
    void rejectsUnverifiedCfg() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        cfg.append(cfg.entry(), new SsaLoop.Const(1L));

        assertThrows(IllegalArgumentException.class,
                () -> WasmFromStructure.compile("run", cfg, StructureOptions.defaults()));
    }

    @Test
    @DisplayName("structured boundary CFGs preserve targets, moves and unreachable blocks")
    void emitsBoundaryCfgShapes() {
        final Cfg<SsaLoop.Inst> oneTarget = oneTargetSwitch();
        final Cfg<SsaLoop.Inst> duplicateTargets = duplicateTargetSwitch();
        final Cfg<SsaLoop.Inst> sharedTarget = sharedBranchTarget();
        final Cfg<SsaLoop.Inst> swappingLoop = swappingSelfLoop();
        final Cfg<SsaLoop.Inst> unreachable = unreachableBlock();

        for (final StructureOptions mode : List.of(
                StructureOptions.defaults(), StructureOptions.defaults().withNodeSplitting(200))) {
            final DecodedModule oneTargetModule = compile(oneTarget, mode);
            final DecodedModule duplicateTargetModule = compile(duplicateTargets, mode);
            final DecodedModule sharedTargetModule = compile(sharedTarget, mode);
            final DecodedModule swappingLoopModule = compile(swappingLoop, mode);
            final DecodedModule unreachableModule = compile(unreachable, mode);

            assertAll(
                    () -> assertEquals(List.of(), WasmValidator.validate(oneTargetModule, WasmFeatures.wasm2())),
                    () -> assertEquals(List.of(), WasmValidator.validate(duplicateTargetModule, WasmFeatures.wasm2())),
                    () -> assertEquals(List.of(), WasmValidator.validate(sharedTargetModule, WasmFeatures.wasm2())),
                    () -> assertEquals(List.of(), WasmValidator.validate(swappingLoopModule, WasmFeatures.wasm2())),
                    () -> assertEquals(List.of(), WasmValidator.validate(unreachableModule, WasmFeatures.wasm2())),
                    () -> assertEquals(new WasmSubsetInterpreter.Returned(7L),
                            WasmSubsetInterpreter.run(oneTargetModule, "run", new long[]{-1L}, 100L)),
                    () -> assertEquals(new WasmSubsetInterpreter.Returned(8L),
                            WasmSubsetInterpreter.run(duplicateTargetModule, "run", new long[]{1L}, 100L)),
                    () -> assertEquals(new WasmSubsetInterpreter.Returned(5L),
                            WasmSubsetInterpreter.run(sharedTargetModule, "run", new long[]{0L}, 100L)),
                    () -> assertEquals(new WasmSubsetInterpreter.Returned(4L),
                            WasmSubsetInterpreter.run(sharedTargetModule, "run", new long[]{1L}, 100L)),
                    () -> assertEquals(new WasmSubsetInterpreter.OutOfFuel(),
                            WasmSubsetInterpreter.run(swappingLoopModule, "run", new long[0], 100L)),
                    () -> assertEquals(new WasmSubsetInterpreter.Returned(9L),
                            WasmSubsetInterpreter.run(unreachableModule, "run", new long[0], 100L)));
        }
    }

    @Test
    @DisplayName("structure-to-WebAssembly compilation rejects nulls and malformed function names")
    void rejectsInvalidArguments() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId value = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(1L)));
        cfg.append(cfg.entry(), new SsaLoop.Return(value));

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> WasmFromStructure.compile(null, cfg, StructureOptions.defaults())),
                () -> assertThrows(NullPointerException.class,
                        () -> WasmFromStructure.compile("run", null, StructureOptions.defaults())),
                () -> assertThrows(NullPointerException.class,
                        () -> WasmFromStructure.compile("run", cfg, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> WasmFromStructure.compile("\ud800", cfg, StructureOptions.defaults())));
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> oneTargetSwitch() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId selector = cfg.addParameter(cfg.entry());
        final BlockId target = cfg.addBlock();
        cfg.append(cfg.entry(), new SsaLoop.Switch(selector, List.of(call(target))));
        returns(cfg, target, 7L);
        return cfg;
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> duplicateTargetSwitch() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId selector = cfg.addParameter(cfg.entry());
        final BlockId target = cfg.addBlock();
        cfg.append(cfg.entry(), new SsaLoop.Switch(selector, List.of(call(target), call(target))));
        returns(cfg, target, 8L);
        return cfg;
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> sharedBranchTarget() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId condition = cfg.addParameter(cfg.entry());
        final BlockId target = cfg.addBlock();
        final ValueId parameter = cfg.addParameter(target);
        final ValueId four = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(4L)));
        final ValueId five = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(5L)));
        cfg.append(cfg.entry(), new SsaLoop.Branch(
                condition, new BlockCall(target, List.of(four)), new BlockCall(target, List.of(five))));
        cfg.append(target, new SsaLoop.Return(parameter));
        return cfg;
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> swappingSelfLoop() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final BlockId loop = cfg.addBlock();
        final ValueId first = cfg.addParameter(loop);
        final ValueId second = cfg.addParameter(loop);
        final ValueId one = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(1L)));
        final ValueId two = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(2L)));
        cfg.append(cfg.entry(), new SsaLoop.Jump(new BlockCall(loop, List.of(one, two))));
        cfg.append(loop, new SsaLoop.Jump(new BlockCall(loop, List.of(second, first))));
        return cfg;
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> unreachableBlock() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId entry = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(9L)));
        final BlockId unreachable = cfg.addBlock();
        cfg.append(cfg.entry(), new SsaLoop.Return(entry));
        returns(cfg, unreachable, 11L);
        return cfg;
    }

    @NotNull
    private static Cfg<SsaLoop.Inst> irreducible() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId selector = cfg.addParameter(cfg.entry());
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        final BlockId hundred = cfg.addBlock();
        final BlockId twoHundred = cfg.addBlock();
        final BlockId fallback = cfg.addBlock();
        cfg.append(cfg.entry(), new SsaLoop.Switch(selector, List.of(call(left), call(right), call(fallback))));
        cfg.append(left, new SsaLoop.Switch(selector, List.of(call(hundred), call(right))));
        cfg.append(right, new SsaLoop.Switch(
                selector, List.of(call(left), call(twoHundred), call(fallback))));
        returns(cfg, hundred, 100L);
        returns(cfg, twoHundred, 200L);
        returns(cfg, fallback, 5L);
        return cfg;
    }

    @NotNull
    private static BlockCall call(@NotNull final BlockId target) {
        return new BlockCall(target, List.of());
    }

    private static void returns(@NotNull final Cfg<SsaLoop.Inst> cfg, @NotNull final BlockId block,
                                final long value) {
        final ValueId result = cfg.result(cfg.append(block, new SsaLoop.Const(value)));
        cfg.append(block, new SsaLoop.Return(result));
    }

    @NotNull
    private static DecodedModule compile(@NotNull final Cfg<SsaLoop.Inst> cfg,
                                         @NotNull final StructureOptions options) {
        final WasmBinary binary = WasmFromStructure.compile("run", cfg, options);
        return WasmReader.read(binary.bytes(), WasmFeatures.wasm2()).moduleOrThrow();
    }
}
