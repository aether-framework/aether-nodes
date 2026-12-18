final ReferencesProvider references = (context, offset, includeDeclaration) -> {
    final SyntaxToken selected = wordAt(context, offset);
    if (selected == null) {
        return List.of();
    }
    final List<FileRange> found = words(context).stream()
            .filter(token -> token.kind().equals(kind(WordKind.WORD)))
            .filter(token -> token.text().equals(selected.text()))
            .map(token -> new FileRange(context.file(), token.range()))
            .toList();
    return includeDeclaration ? found : found.subList(1, found.size());
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .references(references)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///derived.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///derived.words"));
    return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
            .map(highlight -> highlight.kind() + "@"
                    + highlight.range().start() + ".." + highlight.range().end())
            .toList();
}
