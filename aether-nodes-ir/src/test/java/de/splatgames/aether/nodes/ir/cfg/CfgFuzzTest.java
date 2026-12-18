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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

/**
 * Fuzzes bounded CFG mutation scripts and cross-checks structural invariants after every script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgFuzzTest {

    /**
     * Bounds blocks produced by one decoded script.
     */
    private static final int MAX_BLOCKS = 64;

    /**
     * Bounds instructions produced by one decoded script.
     */
    private static final int MAX_INSTRUCTIONS = 256;

    /**
     * Bounds decoded operations independently of fuzz-input size.
     */
    private static final int MAX_OPERATIONS = 512;

    @FuzzTest
    @DisplayName("bounded mutation scripts keep graph, verifier, alias and printer invariants")
    void fuzzCfg(@NotNull final byte[] data) {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final Cursor cursor = new Cursor(data);
        long previousVersion = cfg.version();
        final int operations = Math.min(MAX_OPERATIONS, data.length);
        for (int operation = 0; operation < operations && cursor.hasRemaining(); operation++) {
            final int selector = cursor.next() % 10;
            try {
                applyOperation(cfg, cursor, selector);
            } catch (final IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException expected) {
                // The decoded script deliberately exercises documented misuse boundaries.
            }
            if (cfg.version() < previousVersion) {
                throw new AssertionError("CFG version decreased");
            }
            previousVersion = cfg.version();
        }

        final List<CfgProblem> first = CfgVerifier.verify(cfg);
        final List<CfgProblem> second = CfgVerifier.verify(cfg);
        if (!first.equals(second)) {
            throw new AssertionError("verification was not deterministic");
        }
        for (final CfgProblem problem : first) {
            if (problem.block() != null && problem.block().index() >= cfg.blockCapacity()) {
                throw new AssertionError("problem block was outside CFG capacity");
            }
            if (problem.instruction() != null
                    && problem.instruction().index() >= cfg.instructionCapacity()) {
                throw new AssertionError("problem instruction was outside CFG capacity");
            }
        }

        verifyInverseEdges(cfg);
        verifyGraph(cfg.asGraph());
        Dominators.compute(cfg.asGraph());
        final String printed = CfgPrinter.toString(cfg, TestInsts::print);
        if (!printed.equals(CfgPrinter.toString(cfg, TestInsts::print))) {
            throw new AssertionError("printing was not deterministic");
        }

        cfg.compactAliases();
        if (cfg.hasAliases()) {
            throw new AssertionError("alias compaction left aliases behind");
        }
        for (final CfgProblem problem : CfgVerifier.verify(cfg)) {
            if (problem.kind() == CfgProblem.Kind.UNCOMPACTED_ALIAS) {
                throw new AssertionError("verification reported a compacted alias");
            }
        }
    }

    /**
     * Applies one bounded decoded mutation.
     *
     * @param cfg the graph being mutated
     * @param cursor the remaining fuzz bytes
     * @param selector the operation number in {@code [0, 9]}
     */
    private static void applyOperation(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor,
            final int selector) {
        switch (selector) {
            case 0 -> {
                if (cfg.blockCapacity() < MAX_BLOCKS) {
                    cfg.addBlock();
                }
            }
            case 1 -> {
                if (cfg.valueCapacity() < MAX_INSTRUCTIONS && cursor.hasRemaining()) {
                    cfg.addParameter(randomBlock(cfg, cursor));
                }
            }
            case 2 -> {
                if (cfg.instructionCapacity() < MAX_INSTRUCTIONS && cursor.hasRemaining()) {
                    final BlockId block = randomBlock(cfg, cursor);
                    cfg.append(block, randomInstruction(cfg, cursor));
                }
            }
            case 3 -> {
                if (cfg.instructionCapacity() != 0 && cfg.instructionCapacity() < MAX_INSTRUCTIONS) {
                    final InstId anchor = randomInstructionId(cfg, cursor);
                    cfg.insertBefore(anchor, new TestInst.Const(cursor.next()));
                }
            }
            case 4 -> {
                if (cfg.instructionCapacity() != 0) {
                    cfg.replace(randomInstructionId(cfg, cursor), randomInstruction(cfg, cursor));
                }
            }
            case 5 -> {
                if (cfg.instructionCapacity() != 0) {
                    cfg.remove(randomInstructionId(cfg, cursor));
                }
            }
            case 6 -> {
                final BlockId block = randomBlock(cfg, cursor);
                final List<ValueId> parameters = cfg.parameters(block);
                if (!parameters.isEmpty()) {
                    cfg.removeParameter(block, cursor.next() % parameters.size());
                }
            }
            case 7 -> {
                if (cfg.blockCapacity() > 1) {
                    cfg.removeBlock(new BlockId(1 + cursor.next() % (cfg.blockCapacity() - 1)));
                }
            }
            case 8 -> {
                if (cfg.valueCapacity() > 1) {
                    final ValueId from = randomValue(cfg, cursor);
                    final ValueId to = randomValue(cfg, cursor);
                    cfg.alias(from, to);
                }
            }
            case 9 -> cfg.compactAliases();
            default -> throw new AssertionError("unreachable operation selector");
        }
    }

    /**
     * Decodes one instruction whose identifiers stay inside current capacities.
     *
     * @param cfg the graph supplying identifier ranges
     * @param cursor the remaining fuzz bytes
     * @return a bounded immutable instruction
     */
    @NotNull
    private static TestInst randomInstruction(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        final int selector = cursor.next() % 7;
        if (selector == 0 || cfg.valueCapacity() == 0) {
            return new TestInst.Const(cursor.next());
        }
        final ValueId first = randomValue(cfg, cursor);
        return switch (selector) {
            case 1 -> new TestInst.Add(first, randomValue(cfg, cursor));
            case 2 -> new TestInst.Less(first, randomValue(cfg, cursor));
            case 3 -> new TestInst.Jump(randomCall(cfg, cursor));
            case 4 -> new TestInst.Branch(first, randomCall(cfg, cursor), randomCall(cfg, cursor));
            case 5 -> new TestInst.Switch(randomCalls(cfg, cursor));
            case 6 -> new TestInst.Return(first);
            default -> throw new AssertionError("unreachable instruction selector");
        };
    }

    /**
     * Decodes three to five in-range block calls for a multi-way terminator.
     *
     * @param cfg the graph supplying identifier ranges
     * @param cursor the remaining fuzz bytes
     * @return an immutable ordered call list
     */
    @NotNull
    private static List<BlockCall> randomCalls(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        final ArrayList<BlockCall> calls = new ArrayList<>(5);
        final int count = 3 + cursor.next() % 3;
        for (int index = 0; index < count; index++) {
            calls.add(randomCall(cfg, cursor));
        }
        return List.copyOf(calls);
    }

    /**
     * Decodes one in-range block call with zero or one argument.
     *
     * @param cfg the graph supplying identifier ranges
     * @param cursor the remaining fuzz bytes
     * @return the decoded call
     */
    @NotNull
    private static BlockCall randomCall(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        final BlockId target = randomBlock(cfg, cursor);
        final List<ValueId> arguments = cfg.valueCapacity() != 0 && (cursor.next() & 1) != 0
                ? List.of(randomValue(cfg, cursor))
                : List.of();
        return new BlockCall(target, arguments);
    }

    /**
     * Selects one allocated block identifier.
     *
     * @param cfg the graph supplying the range
     * @param cursor the remaining fuzz bytes
     * @return an in-range block identifier, possibly removed
     */
    @NotNull
    private static BlockId randomBlock(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        return new BlockId(cursor.next() % cfg.blockCapacity());
    }

    /**
     * Selects one allocated instruction identifier.
     *
     * @param cfg the graph supplying the range
     * @param cursor the remaining fuzz bytes
     * @return an in-range instruction identifier, possibly removed
     */
    @NotNull
    private static InstId randomInstructionId(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        return new InstId(cursor.next() % cfg.instructionCapacity());
    }

    /**
     * Selects one allocated value identifier.
     *
     * @param cfg the graph supplying the range
     * @param cursor the remaining fuzz bytes
     * @return an in-range value identifier, possibly removed
     */
    @NotNull
    private static ValueId randomValue(@NotNull final Cfg<TestInst> cfg,
            @NotNull final Cursor cursor) {
        return new ValueId(cursor.next() % cfg.valueCapacity());
    }

    /**
     * Derives every inverse edge from successor calls and compares it with the CFG predecessor relation.
     *
     * @param cfg the graph whose edge rows are checked
     */
    private static void verifyInverseEdges(@NotNull final Cfg<TestInst> cfg) {
        final ArrayList<List<Edge>> expectedByTarget = new ArrayList<>(cfg.blockCapacity());
        for (int targetIndex = 0; targetIndex < cfg.blockCapacity(); targetIndex++) {
            expectedByTarget.add(new ArrayList<>());
        }
        for (int sourceIndex = 0; sourceIndex < cfg.blockCapacity(); sourceIndex++) {
            final BlockId source = new BlockId(sourceIndex);
            final List<BlockCall> successors = cfg.successors(source);
            for (int successorIndex = 0; successorIndex < successors.size(); successorIndex++) {
                final BlockCall successor = successors.get(successorIndex);
                final Edge edge = new Edge(source, successorIndex, successor.target());
                expectedByTarget.get(successor.target().index()).add(edge);
            }
        }
        for (int targetIndex = 0; targetIndex < cfg.blockCapacity(); targetIndex++) {
            final List<Edge> expected = expectedByTarget.get(targetIndex);
            final List<Edge> actual = cfg.predecessors(new BlockId(targetIndex));
            if (!actual.equals(expected)) {
                throw new AssertionError("predecessor edges did not exactly invert successor calls");
            }
        }
    }

    /**
     * Checks edge endpoints, indexed access and exact degree equality.
     *
     * @param graph the live CFG graph view
     */
    private static void verifyGraph(@NotNull final DirectedGraph graph) {
        long successorCount = 0L;
        long predecessorCount = 0L;
        for (int node = 0; node < graph.nodeCount(); node++) {
            final int successors = graph.successorCount(node);
            successorCount += successors;
            for (int index = 0; index < successors; index++) {
                final int target = graph.successor(node, index);
                if (target < 0 || target >= graph.nodeCount()) {
                    throw new AssertionError("successor endpoint was outside graph range");
                }
            }
            final int predecessors = graph.predecessorCount(node);
            predecessorCount += predecessors;
            for (int index = 0; index < predecessors; index++) {
                final int source = graph.predecessor(node, index);
                if (source < 0 || source >= graph.nodeCount()) {
                    throw new AssertionError("predecessor endpoint was outside graph range");
                }
            }
        }
        if (successorCount != predecessorCount) {
            throw new AssertionError("successor and predecessor degree sums differed");
        }
    }

    /**
     * Reads unsigned bytes cyclically after the input is exhausted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Stores the fuzz input.
         */
        @NotNull
        private final byte[] data;

        /**
         * Stores the next unread position.
         */
        private int index;

        /**
         * Creates a cursor over one fuzz input.
         *
         * @param data the non-null input bytes
         */
        private Cursor(@NotNull final byte[] data) {
            this.data = data;
        }

        /**
         * Reports whether an unread operation byte remains.
         *
         * @return {@code true} while the cursor has not reached the input end
         */
        private boolean hasRemaining() {
            return this.index < this.data.length;
        }

        /**
         * Returns one unsigned byte, using zero after the input is exhausted.
         *
         * @return a value in {@code [0, 255]}
         */
        private int next() {
            return this.hasRemaining() ? Byte.toUnsignedInt(this.data[this.index++]) : 0;
        }
    }
}
