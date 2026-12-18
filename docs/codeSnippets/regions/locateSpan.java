final DefinitionProvider provider = (context, offset) -> {
    final SyntaxToken word = wordAt(context, offset);
    if (word == null) {
        return List.of();
    }
    final FileRange located = context.locate(
            context.unit().span(word.range().start(), word.range().end()));
    return located == null ? List.of()
            : List.of(NavigationTarget.of(located.file(), located.range()));
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .definition(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///locate.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///locate.words"));
    return analysis.definition(new FilePosition(file, 2), Cancellation.NONE).stream()
            .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
            .toList();
}
