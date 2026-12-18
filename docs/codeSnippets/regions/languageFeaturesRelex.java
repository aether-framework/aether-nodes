final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .syntax(SYNTAX)
        .restartableLexer(LEXER, VOCABULARY,
                LexOptions.defaults()
                        .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
                        .withLookahead(true))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final VfsPath path = VfsPath.of("mem:///tokens.tiny");
    host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
    final Analysis analysis = host.snapshot();
    final FileId file = analysis.fileId(path);
    return analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE).size();
}
