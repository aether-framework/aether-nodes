final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .symbols(Symbols.byNodeKinds(
                Map.of(kind(BlockKind.BLOCK), SymbolKind.NAMESPACE),
                KindSet.of(kind(BlockKind.WORD))))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///symbols.blocks", TEXT);
    final FileId file = analysis.fileId(VfsPath.of("mem:///symbols.blocks"));
    final DocumentSymbol outer = analysis.symbols(file, Cancellation.NONE).getFirst();
    return outer.name() + "/" + outer.children().getFirst().name();
}
