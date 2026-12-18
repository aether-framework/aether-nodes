@NotNull
public static String format(@NotNull final String name, @NotNull final String text) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(text, "text");
    final LanguageResult<SyntaxTree> parsed = ConfLanguage.LANGUAGE.parse(name, text);
    final SyntaxTree tree = Objects.requireNonNull(parsed.value());
    if (requiresWholeFileRecovery(tree.root())) {
        return text;
    }
    final FormatResult result = FORMATTER.format(tree);
    return result.succeeded() ? result.text() : text;
}
