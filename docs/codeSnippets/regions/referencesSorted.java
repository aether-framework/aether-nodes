final ReferencesProvider provider = (context, offset, includeDeclaration) -> {
    final SyntaxToken selected = wordAt(context, offset);
    if (selected == null) {
        return List.of();
    }
    return words(context).stream()
            .filter(token -> token.kind().equals(kind(WordKind.WORD)))
            .filter(token -> token.text().equals(selected.text()))
            .map(token -> new FileRange(context.file(), token.range()))
            .toList()
            .reversed();
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .references(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///references.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///references.words"));
    return analysis.references(new FilePosition(file, 6), true, Cancellation.NONE).stream()
            .map(reference -> reference.range().start() + ".." + reference.range().end())
            .toList();
}
