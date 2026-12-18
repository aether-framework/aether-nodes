final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .fileExtensions("tiny")
        .syntax((text, sources, unit, diagnostics, cancellation) ->
                new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final VfsPath path = VfsPath.of("mem:///a.tiny");
    host.apply(WorkspaceChange.builder().setOverlay(path, "a + + b", List.of()).build());
    final Analysis analysis = host.snapshot();
    final FileId file = analysis.fileId(path);
    return analysis.diagnostics(file, Cancellation.NONE).stream()
            .map(item -> item.diagnostic().code().id() + "@" + item.range())
            .toList();
}
