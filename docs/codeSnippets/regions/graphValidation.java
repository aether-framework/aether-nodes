final ArtifactKey<String> missing = ArtifactKey.of("missing");
final ArtifactKey<Integer> output = ArtifactKey.of("output");
final GraphPhase consume = GraphPhase.builder("consume")
        .requires(missing)
        .produces(output)
        .action(context -> context.produce(output, context.require(missing).length()))
        .build();
try {
    final PhaseGraph graph = PhaseGraph.builder().add(consume).build();
    return graph.toString();
} catch (final IllegalStateException exception) {
    return exception.getMessage();
}
