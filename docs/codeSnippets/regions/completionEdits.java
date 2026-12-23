final CompletionProvider provider = new CompletionProvider() {
    @NotNull
    @Override
    public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final CompletionTrigger trigger) {
        return CompletionList.of(
                CompletionList.wordRange(context.text(), offset, Character::isLetter),
                List.of(CompletionItem.of("max", CompletionKind.FUNCTION)
                        .withData("max").withLazyEdits(true)));
    }

    @NotNull
    @Override
    public CompletionDetails resolve(@NotNull final FeatureContext context,
                                     @NotNull final String data) {
        return CompletionDetails.of().withAdditionalEdits(List.of(
                new TextReplacement(TextRange.empty(0), "import " + data + "\n")));
    }
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .completion(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///edits.words", "\nma");
    final FileId file = analysis.fileId(VfsPath.of("mem:///edits.words"));
    final CompletionDetails details = analysis.resolveCompletion(
            file, "max", Cancellation.NONE);
    return details.additionalEdits().getFirst().newText();
}
