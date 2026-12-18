final GraphOrder order = GraphOrder.of(graph);
final int[] reversePostorder = order.reversePostorder();
return reversePostorder.length + (order.isRetreating(3, 1) ? 1 : 0);
