final VfsPath path = VfsPath.of("mem:///edit.tiny");
try (AnalysisHost host = host()) {
    host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
    host.apply(WorkspaceChange.builder()
            .setOverlay(path, "a + c", List.of(new TextReplacement(TextRange.of(4, 5), "c")))
            .build());
    final Analysis analysis = host.snapshot();
    return List.of(analysis.revision(), analysis.text(analysis.fileId(path)).asString());
}
