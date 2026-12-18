final DefinitionProvider provider = (context, offset) -> {
    final SyntaxToken selected = wordAt(context, offset);
    if (selected == null) {
        return List.of();
    }
    return words(context).stream()
            .filter(token -> token.kind().equals(kind(WordKind.WORD)))
            .filter(token -> token.text().equals(selected.text()))
            .findFirst()
            .map(token -> List.of(NavigationTarget.of(context.file(), token.range())))
            .orElseGet(List::of);
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .definition(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///definition.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///definition.words"));
    return analysis.definition(new FilePosition(file, 6), Cancellation.NONE).stream()
            .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
            .toList();
}
