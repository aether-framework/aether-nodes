final CompletionProvider provider = (context, offset, trigger) -> {
    final TextRange word = CompletionList.wordRange(
            context.text(), offset, Character::isJavaIdentifierPart);
    return CompletionList.of(word, List.of(
            CompletionItem.of("port", CompletionKind.PROPERTY).withDetail("int"),
            CompletionItem.of("host", CompletionKind.PROPERTY).withDetail("string")));
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .completion(provider, Set.of('.'))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///completion.words", "a po");
    final FileId file = analysis.fileId(VfsPath.of("mem:///completion.words"));
    final CompletionList list = analysis.completion(
            new FilePosition(file, 4), CompletionTrigger.invoked(), Cancellation.NONE);
    return list.range().start() + ".." + list.range().end() + " " + list.items().getFirst().label();
}
