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

import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies inverse-edge maintenance, ordering and graph-view consistency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgEdgeMaintenanceTest {

    @Test
    @DisplayName("parallel branch arms to one block remain distinct and are removed together")
    void maintainsParallelEdges() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final ValueId condition = cfg.addParameter(cfg.entry());
        final InstId branch = cfg.append(cfg.entry(), new TestInst.Branch(
                condition,
                new BlockCall(target, List.of()),
                new BlockCall(target, List.of())));

        assertAll(
                () -> assertThat(cfg.predecessors(target)).containsExactly(
                        new Edge(cfg.entry(), 0, target),
                        new Edge(cfg.entry(), 1, target)),
                () -> assertThat(cfg.asGraph().predecessorCount(target.index())).isEqualTo(2));
        cfg.remove(branch);
        assertAll(
                () -> assertThat(cfg.predecessors(target)).isEmpty(),
                () -> assertInverseEdges(cfg.asGraph()));
    }

    @Test
    @DisplayName("many arms from one source retain exact inverse edges through replacement and removal")
    void maintainsMultiArmEdges() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final InstId terminator = cfg.append(cfg.entry(), new TestInst.Switch(List.of(
                new BlockCall(first, List.of()),
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of()),
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of()))));

        assertAll(
                () -> assertThat(cfg.predecessors(first)).containsExactly(
                        new Edge(cfg.entry(), 0, first),
                        new Edge(cfg.entry(), 1, first),
                        new Edge(cfg.entry(), 3, first)),
                () -> assertThat(cfg.predecessors(second)).containsExactly(
                        new Edge(cfg.entry(), 2, second),
                        new Edge(cfg.entry(), 4, second)));
        cfg.replace(terminator, new TestInst.Switch(List.of(
                new BlockCall(second, List.of()),
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of()),
                new BlockCall(first, List.of()),
                new BlockCall(first, List.of()))));

        assertAll(
                () -> assertThat(cfg.predecessors(first)).containsExactly(
                        new Edge(cfg.entry(), 1, first),
                        new Edge(cfg.entry(), 3, first),
                        new Edge(cfg.entry(), 4, first)),
                () -> assertThat(cfg.predecessors(second)).containsExactly(
                        new Edge(cfg.entry(), 0, second),
                        new Edge(cfg.entry(), 2, second)),
                () -> assertInverseEdges(cfg.asGraph()));
        cfg.remove(terminator);

        assertAll(
                () -> assertThat(cfg.predecessors(first)).isEmpty(),
                () -> assertThat(cfg.predecessors(second)).isEmpty(),
                () -> assertInverseEdges(cfg.asGraph()));
    }

    @Test
    @DisplayName("a self-loop is its own blocking predecessor")
    void countsSelfLoopAsPredecessor() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId loop = cfg.addBlock();
        cfg.append(loop, new TestInst.Jump(new BlockCall(loop, List.of())));

        assertAll(
                () -> assertThat(cfg.predecessors(loop)).containsExactly(new Edge(loop, 0, loop)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cfg.removeBlock(loop))
                        .withMessage("bb1 still has 1 predecessors"));
    }

    @Test
    @DisplayName("a call to a removed target remains graph-consistent for verifier reporting")
    void recordsEdgeToDeadTarget() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId dead = cfg.addBlock();
        cfg.removeBlock(dead);
        cfg.append(cfg.entry(), new TestInst.Jump(new BlockCall(dead, List.of())));

        assertAll(
                () -> assertThat(cfg.predecessors(dead)).containsExactly(new Edge(cfg.entry(), 0, dead)),
                () -> assertThat(cfg.asGraph().successor(0, 0)).isEqualTo(dead.index()),
                () -> assertInverseEdges(cfg.asGraph()),
                () -> assertThat(CfgVerifier.verify(cfg)).containsExactly(new CfgProblem(
                        CfgProblem.Kind.DEAD_BLOCK_REFERENCE,
                        cfg.entry(),
                        new InstId(0),
                        "bb1 is not a live block")));
    }

    @Test
    @DisplayName("replacing a branch by a jump updates every inverse edge")
    void replacesTerminatorWithDifferentSuccessorCount() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final ValueId condition = cfg.addParameter(cfg.entry());
        final InstId terminator = cfg.append(cfg.entry(), new TestInst.Branch(
                condition,
                new BlockCall(first, List.of()),
                new BlockCall(second, List.of())));

        cfg.replace(terminator, new TestInst.Jump(new BlockCall(second, List.of())));

        assertAll(
                () -> assertThat(cfg.predecessors(first)).isEmpty(),
                () -> assertThat(cfg.predecessors(second)).containsExactly(
                        new Edge(cfg.entry(), 0, second)),
                () -> assertThat(cfg.successors(cfg.entry())).containsExactly(
                        new BlockCall(second, List.of())),
                () -> assertInverseEdges(cfg.asGraph()));
    }

    @Test
    @DisplayName("predecessor order does not depend on terminator installation order")
    void sortsPredecessorsDeterministically() {
        final List<Edge> ascending = predecessorHistory(false);
        final List<Edge> descending = predecessorHistory(true);

        assertThat(descending).isEqualTo(ascending);
        assertThat(ascending).containsExactly(
                new Edge(new BlockId(1), 0, new BlockId(4)),
                new Edge(new BlockId(2), 0, new BlockId(4)),
                new Edge(new BlockId(3), 0, new BlockId(4)));
    }

    @Test
    @DisplayName("lazy sorting rebuilds back-pointers before a later edge removal")
    void rebuildsBackPointersAfterSort() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId first = cfg.addBlock();
        final BlockId second = cfg.addBlock();
        final BlockId third = cfg.addBlock();
        final BlockId target = cfg.addBlock();
        final InstId thirdJump = cfg.append(third, new TestInst.Jump(new BlockCall(target, List.of())));
        final InstId firstJump = cfg.append(first, new TestInst.Jump(new BlockCall(target, List.of())));
        final InstId secondJump = cfg.append(second, new TestInst.Jump(new BlockCall(target, List.of())));
        assertThat(cfg.predecessors(target)).hasSize(3);

        cfg.remove(firstJump);
        cfg.remove(thirdJump);

        assertAll(
                () -> assertThat(cfg.predecessors(target)).containsExactly(new Edge(second, 0, target)),
                () -> assertThat(cfg.isLive(secondJump)).isTrue(),
                () -> assertInverseEdges(cfg.asGraph()));
    }

    @Test
    @DisplayName("removing one hundred thousand terminators keeps inverse removal linear")
    void removesManyPredecessorsThroughBackPointers() {
        final int count = 100_000;
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final BlockId target = cfg.addBlock();
        final InstId[] terminators = new InstId[count];
        for (int index = 0; index < count; index++) {
            final BlockId source = cfg.addBlock();
            terminators[index] = cfg.append(source, new TestInst.Jump(new BlockCall(target, List.of())));
        }
        assertThat(cfg.predecessors(target)).hasSize(count);

        for (final InstId terminator : terminators) {
            cfg.remove(terminator);
        }

        assertAll(
                () -> assertThat(cfg.predecessors(target)).isEmpty(),
                () -> assertInverseEdges(cfg.asGraph()));
    }

    @Test
    @DisplayName("a removed highest block remains an unreachable empty graph node")
    void keepsRemovedHighestBlockInNodeSpace() {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        cfg.addBlock();
        final BlockId highest = cfg.addBlock();
        cfg.removeBlock(highest);
        final DirectedGraph graph = cfg.asGraph();
        final Dominators dominators = Dominators.compute(graph);

        assertAll(
                () -> assertThat(graph.nodeCount()).isEqualTo(3),
                () -> assertThat(graph.successorCount(highest.index())).isZero(),
                () -> assertThat(graph.predecessorCount(highest.index())).isZero(),
                () -> assertThat(dominators.isReachable(highest.index())).isFalse());
    }

    /**
     * Builds equal block ids while reversing only terminator installation order.
     *
     * @param reverse whether sources install from high id to low id
     * @return the target's canonical predecessor list
     */
    @NotNull
    private static List<Edge> predecessorHistory(final boolean reverse) {
        final Cfg<TestInst> cfg = Cfg.create(new TestInsts());
        final ArrayList<BlockId> sources = new ArrayList<>();
        sources.add(cfg.addBlock());
        sources.add(cfg.addBlock());
        sources.add(cfg.addBlock());
        final BlockId target = cfg.addBlock();
        if (reverse) {
            for (int index = sources.size() - 1; index >= 0; index--) {
                cfg.append(sources.get(index), new TestInst.Jump(new BlockCall(target, List.of())));
            }
        } else {
            for (final BlockId source : sources) {
                cfg.append(source, new TestInst.Jump(new BlockCall(target, List.of())));
            }
        }
        return cfg.predecessors(target);
    }

    /**
     * Verifies that every predecessor occurrence matches one successor occurrence, including parallel edges.
     *
     * @param graph the graph to inspect
     */
    private static void assertInverseEdges(@NotNull final DirectedGraph graph) {
        final ArrayList<List<Integer>> expectedByTarget = new ArrayList<>(graph.nodeCount());
        for (int target = 0; target < graph.nodeCount(); target++) {
            expectedByTarget.add(new ArrayList<>());
        }
        for (int source = 0; source < graph.nodeCount(); source++) {
            for (int successorIndex = 0; successorIndex < graph.successorCount(source); successorIndex++) {
                expectedByTarget.get(graph.successor(source, successorIndex)).add(source);
            }
        }
        for (int target = 0; target < graph.nodeCount(); target++) {
            final ArrayList<Integer> unmatchedSources = new ArrayList<>(expectedByTarget.get(target));
            for (int predecessorIndex = 0; predecessorIndex < graph.predecessorCount(target); predecessorIndex++) {
                final int source = graph.predecessor(target, predecessorIndex);
                if (!unmatchedSources.remove(Integer.valueOf(source))) {
                    throw new AssertionError("predecessor did not match a successor occurrence");
                }
            }
            assertThat(unmatchedSources).isEmpty();
        }
    }
}
