try (AnalysisHost host = host()) {
    final VfsPath path = VfsPath.of("mem:///names.tiny");
    host.apply(WorkspaceChange.builder().setOverlay(path, "alpha + beta", List.of()).build());
    final Analysis analysis = host.snapshot();
    final FileId file = analysis.fileId(path);
    return analysis.inFile(file, Cancellation.NONE, context -> {
        final SyntaxToken last = context.syntax().tree().root().tokenAtOffset(context.text().length()).left();
        return last == null ? null : last.text() + " in " + context.path().fileName();
    });
}
