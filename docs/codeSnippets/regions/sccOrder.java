final StronglyConnectedComponents components = StronglyConnectedComponents.compute(graph);
final int[] firstMembers = components.members(0);
return components.componentCount() + firstMembers.length;
