final DirectedGraph graph = DirectedGraph.of(5, 0, new int[][]{
        {1}, {2, 4}, {3}, {2, 1}, {}
});
return graph.nodeCount() + graph.successorCount(1);
