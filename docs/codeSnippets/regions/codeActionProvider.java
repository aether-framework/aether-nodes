final CodeActionProvider provider = new CodeActionProvider() {
    @NotNull
    @Override
    public List<CodeAction> actions(@NotNull final FeatureContext context,
                                    @NotNull final CodeActionRequest request,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        return List.of(CodeAction.lazy("Sort words", CodeActionKind.SOURCE, "sort"));
    }

    @Nullable
    @Override
    public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        final String text = context.text().asString();
        final String sorted = Stream.of(text.split(" ")).sorted().collect(Collectors.joining(" "));
        return "sort".equals(data) && !sorted.equals(text)
                ? WorkspaceEdit.builder()
                        .replace(context.file(), TextRange.of(0, text.length()), sorted)
                        .build()
                : null;
    }
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .codeActions(provider, Set.of(CodeActionKind.SOURCE))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final FileId file = open(host, "c a b");
    final Analysis analysis = host.snapshot();
    final CodeAction offered = analysis.codeActions(
            CodeActionRequest.of(file, TextRange.of(0, 0)), Cancellation.NONE).getFirst();
    final WorkspaceEdit edit = analysis.resolveCodeAction(file, offered.data(), Cancellation.NONE);
    return offered.title() + " -> " + edit.edits(file).getFirst().newText();
}
