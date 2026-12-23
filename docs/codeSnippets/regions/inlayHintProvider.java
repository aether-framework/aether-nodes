final InlayHintProvider provider = new InlayHintProvider() {
    @NotNull
    @Override
    public List<InlayHint> hints(@NotNull final FeatureContext context,
                                 @NotNull final TextRange range) {
        final TokenAtOffset first = context.syntax().tree().root().tokenAtOffset(range.start());
        SyntaxToken token = first.left() != null ? first.left() : first.right();
        final List<InlayHint> hints = new ArrayList<>();
        while (token != null && token.range().start() <= range.end()) {
            context.cancellation().checkCancelled();
            if (!token.text().isBlank()) {
                hints.add(InlayHint.of(token.range().end(), "(" + token.text().length() + ")")
                        .withData(Integer.toString(token.range().start())));
            }
            token = token.nextToken();
        }
        return hints;
    }

    @Nullable
    @Override
    public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        final SyntaxToken token = context.syntax().tree().root()
                .tokenAtOffset(Integer.parseInt(data)).right();
        final long uses = NavigationSnippets.words(context).stream()
                .filter(word -> word.text().equals(token.text())).count();
        return Markup.plaintext("used " + uses + " times");
    }
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(NavigationSnippets.SYNTAX).inlayHints(provider).build();
