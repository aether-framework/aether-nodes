final HighlightProvider provider = (context, range, sink) ->
        sink.token(0, 1, HighlightKind.FUNCTION, 0);
final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .semanticHighlighting(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///semantic.blocks", "a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///semantic.blocks"));
    final var token = analysis.highlights(file, null, Cancellation.NONE).getFirst();
    return token.kind().name() + "@" + token.start() + ".." + token.end();
}
