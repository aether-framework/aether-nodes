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

package de.splatgames.aether.nodes.examples.snippets.ir;

import de.splatgames.aether.nodes.ir.graph.DirectedGraph;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.graph.GraphOrder;
import de.splatgames.aether.nodes.ir.graph.Loops;
import de.splatgames.aether.nodes.ir.graph.StronglyConnectedComponents;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete dense-graph algorithm examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GraphAlgorithmSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private GraphAlgorithmSnippets() {
    }

    /**
     * Builds immutable adjacency and reads two graph dimensions.
     *
     * @return {@code 7}
     */
    public static int directedGraph() {
        // @formatter:off
        // @start region="directedGraph"
        final DirectedGraph graph = DirectedGraph.of(5, 0, new int[][]{
                {1}, {2, 4}, {3}, {2, 1}, {}
        });
        return graph.nodeCount() + graph.successorCount(1);
        // @end
        // @formatter:on
    }

    /**
     * Reads immediate dominance, reflexive-tree membership and depth.
     *
     * @return {@code 6}
     */
    public static int dominatorTree() {
        final DirectedGraph graph = graph();
        // @formatter:off
        // @start region="dominatorTree"
        final Dominators dominators = Dominators.compute(graph);
        final int immediate = dominators.idom(3);
        final boolean dominated = dominators.dominates(1, 3);
        return immediate + dominators.depth(3) + (dominated ? 1 : 0);
        // @end
        // @formatter:on
    }

    /**
     * Reads the two join points in one node's dominance frontier.
     *
     * @return {@code 2}
     */
    public static int dominanceFrontier() {
        final DirectedGraph graph = graph();
        final Dominators dominators = Dominators.compute(graph);
        // @formatter:off
        // @start region="dominanceFrontier"
        final int[] frontier = dominators.frontier(3);
        return frontier.length;
        // @end
        // @formatter:on
    }

    /**
     * Reads one inner loop's header, parent and node depth.
     *
     * @return {@code 6}
     */
    public static int loopNesting() {
        final DirectedGraph graph = graph();
        final Dominators dominators = Dominators.compute(graph);
        // @formatter:off
        // @start region="loopNesting"
        final Loops loops = Loops.compute(graph, dominators);
        final int innerHeader = loops.header(1);
        final int outer = loops.parent(1);
        return loops.loopCount() + innerHeader + outer + loops.depth(3);
        // @end
        // @formatter:on
    }

    /**
     * Reads the reverse-topological component count and first component size.
     *
     * @return {@code 4}
     */
    public static int sccOrder() {
        final DirectedGraph graph = graph();
        // @formatter:off
        // @start region="sccOrder"
        final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);
        final int[] firstMembers = components.members(0);
        return components.componentCount() + firstMembers.length;
        // @end
        // @formatter:on
    }

    /**
     * Reads reverse-postorder length and one retreating-edge classification.
     *
     * @return {@code 6}
     */
    public static int graphOrder() {
        final DirectedGraph graph = graph();
        // @formatter:off
        // @start region="graphOrder"
        final GraphOrder order = GraphOrder.of(graph);
        final int[] reversePostorder = order.reversePostorder();
        return reversePostorder.length + (order.isRetreating(3, 1) ? 1 : 0);
        // @end
        // @formatter:on
    }

    /**
     * Builds the nested-loop fixture shared by graph algorithm examples.
     *
     * @return an immutable five-node graph
     */
    @NotNull
    private static DirectedGraph graph() {
        return DirectedGraph.of(5, 0, new int[][]{{1}, {2, 4}, {3}, {2, 1}, {}});
    }
}
