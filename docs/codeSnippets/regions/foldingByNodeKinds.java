final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .folding(Folding.byNodeKinds(
                KindSet.of(kind(BlockKind.BLOCK)),
                KindSet.of(kind(BlockKind.RBRACE))))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///folding.blocks", TEXT);
    final FileId file = analysis.fileId(VfsPath.of("mem:///folding.blocks"));
    return analysis.folding(file, Cancellation.NONE).stream()
            .map(range -> range.start() + ".." + range.end())
            .toList();
}
