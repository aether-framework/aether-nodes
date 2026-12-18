final DocumentHighlightProvider provider = (context, offset) -> {
    final SyntaxToken selected = wordAt(context, offset);
    if (selected == null) {
        return List.of();
    }
    final List<DocumentHighlight> highlights = new ArrayList<>();
    for (final SyntaxToken token : words(context)) {
        if (token.kind().equals(kind(WordKind.WORD)) && token.text().equals(selected.text())) {
            highlights.add(new DocumentHighlight(token.range(), highlights.isEmpty()
                    ? DocumentHighlightKind.WRITE : DocumentHighlightKind.READ));
        }
    }
    return highlights;
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .documentHighlights(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///highlights.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///highlights.words"));
    return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
            .map(highlight -> highlight.kind() + "@"
                    + highlight.range().start() + ".." + highlight.range().end())
            .toList();
}
