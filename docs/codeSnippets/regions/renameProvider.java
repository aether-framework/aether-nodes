final RenameProvider provider = new RenameProvider() {
    @Nullable
    @Override
    public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
        final SyntaxToken word = wordTouching(context, offset);
        return word == null ? null : RenameTarget.of(word.range());
    }

    @NotNull
    @Override
    public RenameResult rename(@NotNull final FeatureContext context,
                               @NotNull final RenameTarget target,
                               @NotNull final String newName) {
        if (!newName.matches("[a-z]+")) {
            return RenameRefusal.of("a word has only the letters a to z");
        }
        final String oldName = target.placeholder();
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final SyntaxToken word : NavigationSnippets.words(context)) {
            if (word.text().equals(newName)) {
                return RenameRefusal.of("the word `" + newName + "` is already used")
                        .withPlace(new FileRange(context.file(), word.range()));
            }
            if (word.text().equals(oldName)) {
                edit.replace(context.file(), word.range(), newName);
            }
        }
        return RenameResult.of(edit.build());
    }
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(NavigationSnippets.SYNTAX)
        .rename(provider)
        .build();
