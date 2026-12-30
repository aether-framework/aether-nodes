final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
    final boolean safe = suggestion.applicability() == Applicability.MACHINE_APPLICABLE;
    return QuickFix.of(suggestion).withPreferred(safe).withFixAll(safe);
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .diagnostics(CodeActionSnippets::reportSpelling)
        .quickFixes(policy)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final FileId file = open(host, "colour of a colour");
    final CodeActionRequest caret = CodeActionRequest.of(file, TextRange.of(0, 0));
    final CodeActionRequest onSave = caret.withOnly(Set.of(CodeActionKind.SOURCE_FIX_ALL));
    return Stream.of(caret, onSave)
            .flatMap(request -> host.snapshot().codeActions(request, Cancellation.NONE).stream())
            .map(action -> action.kind() + ": " + action.title())
            .toList();
}
