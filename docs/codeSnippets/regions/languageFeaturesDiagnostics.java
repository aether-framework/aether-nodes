final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
        Diagnostic.warning(context.unit().span(0, 1), "first token"));
final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .syntax(SYNTAX)
        .diagnostics(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final VfsPath path = VfsPath.of("mem:///diagnostics.tiny");
    host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
    final Analysis analysis = host.snapshot();
    final FileId file = analysis.fileId(path);
    return features.supports(LanguageFeatures.Feature.DIAGNOSTICS)
            && analysis.diagnostics(file, Cancellation.NONE).stream().anyMatch(item ->
            item.range().equals(TextRange.of(0, 1))
                    && item.diagnostic().message().toPlainString().equals("first token"));
}
