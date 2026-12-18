final TokenClassifier classifier = TokenClassifier.builder()
        .map(kind(BlockKind.WORD), HighlightKind.VARIABLE)
        .map(kind(BlockKind.COMMENT), HighlightKind.COMMENT)
        .map(KindSet.of(kind(BlockKind.LBRACE), kind(BlockKind.RBRACE)), HighlightKind.OPERATOR)
        .build();
final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .highlighting(classifier)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///highlight.blocks", TEXT);
    final FileId file = analysis.fileId(VfsPath.of("mem:///highlight.blocks"));
    return analysis.highlights(file, null, Cancellation.NONE).stream()
            .map(token -> token.kind().name() + "@" + token.start() + ".." + token.end())
            .toList();
}
