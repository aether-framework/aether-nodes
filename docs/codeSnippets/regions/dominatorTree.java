final Dominators dominators = Dominators.compute(graph);
final int immediate = dominators.idom(3);
final boolean dominated = dominators.dominates(1, 3);
return immediate + dominators.depth(3) + (dominated ? 1 : 0);
