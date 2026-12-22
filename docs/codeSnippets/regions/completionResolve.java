final CompletionProvider provider = new CompletionProvider() {
    @NotNull
    @Override
    public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                   @NotNull final CompletionTrigger trigger) {
        return CompletionList.of(TextRange.empty(offset), List.of(
                CompletionItem.of("port", CompletionKind.PROPERTY).withData("option:port")));
    }

    @Nullable
    @Override
    public CompletionDetails resolve(@NotNull final FeatureContext context,
                                     @NotNull final String data) {
        return data.equals("option:port")
                ? CompletionDetails.of()
                        .withDocumentation(Markup.markdown("The port to **listen** on."))
                : null;
    }
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .completion(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///resolve.words", "");
    final FileId file = analysis.fileId(VfsPath.of("mem:///resolve.words"));
    final CompletionItem selected = analysis.completion(
            new FilePosition(file, 0), CompletionTrigger.invoked(), Cancellation.NONE)
            .items().getFirst();
    final CompletionDetails details = analysis.resolveCompletion(
            file, selected.data(), Cancellation.NONE);
    return details == null ? "gone" : details.documentation().value();
}
