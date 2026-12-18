final ArtifactKey<String> source = ArtifactKey.of("source");
final ArtifactKey<List<String>> words = ArtifactKey.of("words");
final ArtifactKey<Integer> count = ArtifactKey.of("count");
final GraphPhase tokenize = GraphPhase.builder("tokenize")
        .requires(source)
        .produces(words)
        .action(context -> context.produce(words, List.of(context.require(source).split("\\s+"))))
        .build();
final GraphPhase measure = GraphPhase.builder("measure")
        .requires(words)
        .produces(count)
        .action(context -> context.produce(count, context.require(words).size()))
        .build();
final PhaseGraph graph = PhaseGraph.builder()
        .seed(source)
        .add(measure)
        .add(tokenize)
        .build();
final PipelineResult<ArtifactSet> result = graph.run(
        RunOptions.defaults().withSeed(source, "alpha beta gamma"));
final ArtifactSet artifacts = result.outputOrThrow();
return artifacts.get(count) + ":"
        + artifacts.keys().stream().map(ArtifactKey::name).toList();
