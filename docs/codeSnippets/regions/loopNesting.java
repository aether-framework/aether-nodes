final Loops loops = Loops.compute(graph, dominators);
final int innerHeader = loops.header(1);
final int outer = loops.parent(1);
return loops.loopCount() + innerHeader + outer + loops.depth(3);
