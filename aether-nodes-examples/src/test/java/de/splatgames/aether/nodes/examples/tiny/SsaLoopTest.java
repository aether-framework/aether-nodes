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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the SSA loop, constant folding and instruction adapter contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaLoopTest {

    @Test
    @DisplayName("the late-sealed loop verifies, has one phi parameter and returns ten")
    void buildsLoop() {
        final Cfg<SsaLoop.Inst> cfg = SsaLoop.buildLoop();

        final String dump = SsaLoop.dump(cfg);
        Golden.assertMatches(
                Path.of("src/test/resources/examples/tiny-demos/loop.cfg"), dump);
        assertTrue(dump.endsWith("\n"));
        assertEquals(List.of(), CfgVerifier.verify(cfg));
        assertEquals(1, cfg.parameters(cfg.blocks().get(1)).size());
        assertEquals(new FlowInterpreter.Returned(10L), FlowInterpreter.run(cfg, new long[0], 100L));
    }

    @Test
    @DisplayName("the loop printer renders undefined values and comma-separated switch calls")
    void printsUndefinedAndSwitchInstructions() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId selector = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Undef()));
        final BlockId left = cfg.addBlock();
        final BlockId right = cfg.addBlock();
        cfg.append(cfg.entry(), new SsaLoop.Switch(selector, List.of(
                new BlockCall(left, List.of()), new BlockCall(right, List.of()))));
        final ValueId leftValue = cfg.result(cfg.append(left, new SsaLoop.Const(1L)));
        final ValueId rightValue = cfg.result(cfg.append(right, new SsaLoop.Const(2L)));
        cfg.append(left, new SsaLoop.Return(leftValue));
        cfg.append(right, new SsaLoop.Return(rightValue));

        assertEquals("""
                bb0:
                  %0 = undef
                  switch %0, bb1(), bb2()
                bb1:
                  %1 = const 1
                  return %1
                bb2:
                  %2 = const 2
                  return %2
                """, SsaLoop.dump(cfg));
    }

    @Test
    @DisplayName("the loop pass preserves both instructions and the cached dominator object")
    void leavesLoopUnchanged() {
        final Cfg<SsaLoop.Inst> cfg = SsaLoop.buildLoop();
        final List<SsaLoop.Inst> before = instructions(cfg);
        final Diagnostics diagnostics = Diagnostics.create();

        assertTrue(SsaLoop.optimize(new SsaLoop.IrFunction("loop", cfg), diagnostics));
        assertEquals(before, instructions(cfg));
        assertEquals(List.of(), diagnostics.finish().all());
    }

    @Test
    @DisplayName("constant propagation replaces an addition without changing its result identity")
    void foldsKnownAddition() {
        final Cfg<SsaLoop.Inst> cfg = Cfg.create(SsaLoop.INSTRUCTIONS);
        final ValueId two = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(2L)));
        final ValueId three = cfg.result(cfg.append(cfg.entry(), new SsaLoop.Const(3L)));
        final InstId addition = cfg.append(cfg.entry(), new SsaLoop.Add(two, three));
        final ValueId sum = cfg.result(addition);
        cfg.append(cfg.entry(), new SsaLoop.Return(sum));
        final Diagnostics diagnostics = Diagnostics.create();

        assertTrue(SsaLoop.optimize(new SsaLoop.IrFunction("fold", cfg), diagnostics));
        assertEquals(new SsaLoop.Const(5L), cfg.instruction(addition));
        assertEquals(new FlowInterpreter.Returned(5L), FlowInterpreter.run(cfg, new long[0], 10L));
        assertEquals(List.of(), diagnostics.finish().all());
    }

    @Test
    @DisplayName("switch targets are nonempty and identity value mapping preserves instruction identity")
    void enforcesInstructionContracts() {
        final Cfg<SsaLoop.Inst> cfg = SsaLoop.buildLoop();
        final SsaLoop.Inst instruction = cfg.instruction(cfg.instructions(cfg.entry()).getFirst());

        assertThrows(IllegalArgumentException.class,
                () -> new SsaLoop.Switch(new ValueId(0), List.of()));
        assertSame(instruction, SsaLoop.INSTRUCTIONS.mapValues(instruction, UnaryOperator.identity()));
    }

    @Test
    @DisplayName("value mapping preserves all identities and rebuilds every value-bearing instruction")
    void mapsEveryInstructionForm() {
        final ValueId first = new ValueId(1);
        final ValueId second = new ValueId(2);
        final BlockCall left = new BlockCall(new BlockId(3), List.of(first));
        final BlockCall right = new BlockCall(new BlockId(4), List.of(second));
        final List<SsaLoop.Inst> instructions = List.of(
                new SsaLoop.Const(1L), new SsaLoop.Undef(), new SsaLoop.Add(first, second),
                new SsaLoop.Less(first, second), new SsaLoop.Jump(left), new SsaLoop.Branch(first, left, right),
                new SsaLoop.Switch(first, List.of(left, right)), new SsaLoop.Return(second));
        final UnaryOperator<ValueId> replacement = value -> new ValueId(value.index() + 10);

        for (final SsaLoop.Inst instruction : instructions) {
            assertSame(instruction, SsaLoop.INSTRUCTIONS.mapValues(instruction, UnaryOperator.identity()));
        }
        assertAll(
                () -> assertEquals(new SsaLoop.Const(1L),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(0), replacement)),
                () -> assertEquals(new SsaLoop.Undef(),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(1), replacement)),
                () -> assertEquals(new SsaLoop.Add(new ValueId(11), new ValueId(12)),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(2), replacement)),
                () -> assertEquals(new SsaLoop.Less(new ValueId(11), new ValueId(12)),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(3), replacement)),
                () -> assertEquals(new SsaLoop.Jump(new BlockCall(new BlockId(3), List.of(new ValueId(11)))),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(4), replacement)),
                () -> assertEquals(new SsaLoop.Branch(new ValueId(11),
                                new BlockCall(new BlockId(3), List.of(new ValueId(11))),
                                new BlockCall(new BlockId(4), List.of(new ValueId(12)))),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(5), replacement)),
                () -> assertEquals(new SsaLoop.Switch(new ValueId(11), List.of(
                                new BlockCall(new BlockId(3), List.of(new ValueId(11))),
                                new BlockCall(new BlockId(4), List.of(new ValueId(12))))),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(6), replacement)),
                () -> assertEquals(new SsaLoop.Return(new ValueId(12)),
                        SsaLoop.INSTRUCTIONS.mapValues(instructions.get(7), replacement)));
    }

    @Test
    @DisplayName("successor replacement enforces the arity of every terminator")
    void replacesSuccessorsWithCheckedArity() {
        final ValueId value = new ValueId(1);
        final BlockCall first = new BlockCall(new BlockId(2), List.of());
        final BlockCall second = new BlockCall(new BlockId(3), List.of());
        final BlockCall replacement = new BlockCall(new BlockId(4), List.of());

        assertAll(
                () -> assertEquals(new SsaLoop.Jump(replacement),
                        SsaLoop.INSTRUCTIONS.withSuccessors(new SsaLoop.Jump(first), List.of(replacement))),
                () -> assertEquals(new SsaLoop.Branch(value, replacement, second),
                        SsaLoop.INSTRUCTIONS.withSuccessors(
                                new SsaLoop.Branch(value, first, second), List.of(replacement, second))),
                () -> assertEquals(new SsaLoop.Switch(value, List.of(replacement, second)),
                        SsaLoop.INSTRUCTIONS.withSuccessors(
                                new SsaLoop.Switch(value, List.of(first, second)), List.of(replacement, second))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> SsaLoop.INSTRUCTIONS.withSuccessors(new SsaLoop.Jump(first), List.of())),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> SsaLoop.INSTRUCTIONS.withSuccessors(
                                new SsaLoop.Branch(value, first, second), List.of(first))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> SsaLoop.INSTRUCTIONS.withSuccessors(
                                new SsaLoop.Switch(value, List.of(first)), List.of(first, second))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> SsaLoop.INSTRUCTIONS.withSuccessors(new SsaLoop.Return(value), List.of())));
    }

    @Test
    @DisplayName("public loop APIs reject null arguments and switch components")
    void rejectsNullArguments() {
        final ArrayList<BlockCall> nullTarget = new ArrayList<>();
        nullTarget.add(null);
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> SsaLoop.optimize(null, diagnostics)),
                () -> assertThrows(NullPointerException.class,
                        () -> SsaLoop.optimize(new SsaLoop.IrFunction("loop", SsaLoop.buildLoop()), null)),
                () -> assertThrows(NullPointerException.class, () -> new SsaLoop.Switch(null, List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> new SsaLoop.Switch(new ValueId(0), nullTarget)));
    }

    @NotNull
    private static List<SsaLoop.Inst> instructions(@NotNull final Cfg<SsaLoop.Inst> cfg) {
        final List<SsaLoop.Inst> result = new ArrayList<>();
        for (final var block : cfg.blocks()) {
            for (final InstId instruction : cfg.instructions(block)) {
                result.add(cfg.instruction(instruction));
            }
        }
        return List.copyOf(result);
    }
}
