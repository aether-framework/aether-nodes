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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.BlockId;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgProblem;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;
import java.util.Map;

/**
 * Fuzzes structured-program lowering and bounded direct builder scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SsaFuzzTest {

    /**
     * Maximum blocks created by one direct script.
     */
    private static final int MAX_BLOCKS = 64;

    /**
     * Maximum instructions created by one direct script.
     */
    private static final int MAX_INSTRUCTIONS = 256;

    /**
     * Maximum operations decoded from one direct script.
     */
    private static final int MAX_OPERATIONS = 512;

    @FuzzTest
    @DisplayName("structured fuzz programs preserve semantics, verification and determinism")
    void fuzzStructuredProgram(@NotNull final byte[] data) {
        final StructuredProgram program = StructuredProgram.fromBytes(data);
        final long input = data.length == 0 ? 0L : data[0];
        final Map<String, Long> inputs = Map.of("input", input);
        final long expected = program.interpret(inputs);
        final Cfg<SsaInst> cfg = program.lower(inputs);
        final Cfg<SsaInst> duplicate = program.lower(inputs);
        require(CfgVerifier.verify(cfg).isEmpty(), "finished structured CFG was invalid");
        require(SsaInterpreter.evaluate(cfg) == expected, "finished structured CFG changed semantics");
        require(SsaInsts.dump(cfg).equals(SsaInsts.dump(duplicate)), "structured construction was not deterministic");

        SsaMinimizer.minimize(cfg);

        require(CfgVerifier.verify(cfg).isEmpty(), "minimized structured CFG was invalid");
        require(SsaInterpreter.evaluate(cfg) == expected, "minimized structured CFG changed semantics");
    }

    @FuzzTest
    @DisplayName("bounded direct scripts terminate and preserve finish and minimizer invariants")
    void fuzzBuilderScript(@NotNull final byte[] data) {
        final Cfg<SsaInst> cfg = Cfg.create(new SsaInsts());
        final SsaBuilder<String, SsaInst> ssa = SsaBuilder.create(cfg, SsaInsts.zeroHook());
        final Cursor cursor = new Cursor(data);
        boolean finished = false;
        final int operations = Math.min(MAX_OPERATIONS, data.length);
        for (int operation = 0; operation < operations && cursor.hasRemaining() && !finished; operation++) {
            final int selector = cursor.next() % 10;
            try {
                finished = applyOperation(cfg, ssa, cursor, selector);
            } catch (final RuntimeException exception) {
                require(isDocumentedScriptMisuse(exception), "unexpected script exception: " + exception);
            }
        }
        if (!finished) {
            try {
                for (final BlockId block : cfg.blocks()) {
                    ssa.seal(block);
                }
                ssa.finish();
                finished = true;
            } catch (final RuntimeException exception) {
                require(isDocumentedScriptMisuse(exception), "unexpected finalization exception: " + exception);
            }
        }
        if (!finished) {
            return;
        }

        require(!cfg.hasAliases(), "successful finish left aliases");
        final List<CfgProblem> first = CfgVerifier.verify(cfg);
        final List<CfgProblem> second = CfgVerifier.verify(cfg);
        require(first.equals(second), "verification after finish was not deterministic");
        SsaMinimizer.minimize(cfg);
        require(SsaMinimizer.minimize(cfg) == 0, "minimization was not idempotent");
    }

    /**
     * Recognizes the documented misuse failures intentionally exercised by direct scripts.
     *
     * @param exception the failure raised by one decoded operation
     * @return {@code true} only for a documented builder or CFG misuse failure
     */
    private static boolean isDocumentedScriptMisuse(@NotNull final RuntimeException exception) {
        final String message = exception.getMessage();
        if (!(exception instanceof IllegalStateException) || message == null) {
            return false;
        }
        return message.equals("the builder is finished")
                || (message.startsWith("bb")
                && (message.endsWith(" is not sealed")
                || message.endsWith(" is already terminated")
                || message.endsWith(" was removed")))
                || (message.startsWith("%") && message.endsWith(" was removed"));
    }

    /**
     * Applies one decoded builder or CFG operation.
     *
     * @param cfg the graph under construction
     * @param ssa its active builder
     * @param cursor the remaining fuzz bytes
     * @param selector the operation selector
     * @return {@code true} only when finish succeeds
     */
    private static boolean applyOperation(@NotNull final Cfg<SsaInst> cfg,
            @NotNull final SsaBuilder<String, SsaInst> ssa,
            @NotNull final Cursor cursor,
            final int selector) {
        switch (selector) {
            case 0 -> {
                if (cfg.blockCapacity() < MAX_BLOCKS) {
                    cfg.addBlock();
                }
            }
            case 1 -> {
                if (cfg.instructionCapacity() < MAX_INSTRUCTIONS) {
                    final BlockId block = randomBlock(cfg, cursor);
                    final ValueId value = cfg.result(cfg.append(block, new SsaInst.Const(cursor.next())));
                    ssa.define(randomVariable(cursor), block, value);
                }
            }
            case 2 -> ssa.use(randomVariable(cursor), randomBlock(cfg, cursor));
            case 3 -> ssa.seal(randomBlock(cfg, cursor));
            case 4 -> {
                if (cfg.instructionCapacity() < MAX_INSTRUCTIONS) {
                    cfg.append(
                            randomBlock(cfg, cursor),
                            new SsaInst.Jump(new BlockCall(randomBlock(cfg, cursor), List.of())));
                }
            }
            case 5 -> {
                if (cfg.instructionCapacity() < MAX_INSTRUCTIONS && cfg.valueCapacity() != 0) {
                    final ValueId condition = randomValue(cfg, cursor);
                    cfg.append(randomBlock(cfg, cursor), new SsaInst.Branch(
                            condition,
                            new BlockCall(randomBlock(cfg, cursor), List.of()),
                            new BlockCall(randomBlock(cfg, cursor), List.of())));
                }
            }
            case 6 -> {
                final BlockId block = randomBlock(cfg, cursor);
                final List<ValueId> parameters = cfg.isLive(block) ? cfg.parameters(block) : List.of();
                if (!parameters.isEmpty()) {
                    cfg.removeParameter(block, cursor.next() % parameters.size());
                }
            }
            case 7 -> {
                ssa.finish();
                return true;
            }
            case 8 -> {
                if (cfg.valueCapacity() != 0) {
                    ssa.define(randomVariable(cursor), randomBlock(cfg, cursor), randomValue(cfg, cursor));
                }
            }
            case 9 -> {
                if (cfg.instructionCapacity() < MAX_INSTRUCTIONS && cfg.valueCapacity() != 0) {
                    cfg.append(randomBlock(cfg, cursor), new SsaInst.Return(randomValue(cfg, cursor)));
                }
            }
            default -> throw new AssertionError("unreachable operation selector");
        }
        return false;
    }

    /**
     * Selects one allocated block index.
     *
     * @param cfg the graph supplying the range
     * @param cursor the byte cursor
     * @return the selected block
     */
    @NotNull
    private static BlockId randomBlock(@NotNull final Cfg<SsaInst> cfg, @NotNull final Cursor cursor) {
        return new BlockId(cursor.next() % cfg.blockCapacity());
    }

    /**
     * Selects one allocated value index.
     *
     * @param cfg the graph supplying the range
     * @param cursor the byte cursor
     * @return the selected value
     */
    @NotNull
    private static ValueId randomValue(@NotNull final Cfg<SsaInst> cfg, @NotNull final Cursor cursor) {
        return new ValueId(cursor.next() % cfg.valueCapacity());
    }

    /**
     * Selects one of eight stable variable names.
     *
     * @param cursor the byte cursor
     * @return the selected variable name
     */
    @NotNull
    private static String randomVariable(@NotNull final Cursor cursor) {
        return "v" + cursor.next() % 8;
    }

    /**
     * Fails the fuzz input when an invariant is false.
     *
     * @param condition the required condition
     * @param message the assertion message
     * @throws AssertionError if {@code condition} is false
     */
    private static void require(final boolean condition, @NotNull final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * Reads unsigned fuzz bytes and returns zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Fuzz input retained for the target call.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread offset.
         */
        private int index;

        /**
         * Creates one cursor.
         *
         * @param data the fuzz input
         */
        private Cursor(@NotNull final byte[] data) {
            this.data = data;
            this.index = 0;
        }

        /**
         * Reports whether one operation byte remains.
         *
         * @return {@code true} before the input end
         */
        private boolean hasRemaining() {
            return this.index < this.data.length;
        }

        /**
         * Reads one unsigned byte or zero after the input end.
         *
         * @return a value in {@code [0, 255]}
         */
        private int next() {
            return this.hasRemaining() ? Byte.toUnsignedInt(this.data[this.index++]) : 0;
        }
    }
}
