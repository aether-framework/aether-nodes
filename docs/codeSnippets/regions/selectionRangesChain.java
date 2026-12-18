final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///selection.blocks", TEXT);
    final FileId file = analysis.fileId(VfsPath.of("mem:///selection.blocks"));
    final SelectionChain chain = analysis.selectionRanges(
            file, new int[]{10}, Cancellation.NONE).getFirst();
    return chain.ranges().stream()
            .map(range -> range.start() + ".." + range.end())
            .toList();
}
