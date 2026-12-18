final AtomicReference<String> disk = new AtomicReference<>("a");
final FileLoader loader = (path, cancellation) ->
        new LoadedFile(SourceText.of(path.value(), disk.get()), List.of());
final LanguageFeatures features = LanguageFeatures.builder("tiny").syntax(SYNTAX).build();
final VfsPath path = VfsPath.of("mem:///disk.tiny");
try (AnalysisHost host = AnalysisHost.builder(features).fileLoader(loader).build()) {
    host.apply(WorkspaceChange.builder().setOverlay(path, "overlay", List.of()).build());
    disk.set("b");
    host.apply(WorkspaceChange.builder().diskChanged(path).build());
    host.apply(WorkspaceChange.builder().removeOverlay(path).build());
    final Analysis analysis = host.snapshot();
    return List.of(analysis.revision(), analysis.text(analysis.fileId(path)).asString());
}
