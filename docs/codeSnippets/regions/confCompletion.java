@NotNull
static CompletionList complete(@NotNull final FeatureContext context, final int offset,
                               @NotNull final CompletionTrigger trigger) {
    Objects.requireNonNull(trigger, "trigger");
    final SourceText text = context.text();
    final TextRange word = CompletionList.wordRange(text, offset, ConfCompletion::isNamePart);
    final String line = text.slice(text.lines().lineStart(text.lines().lineOf(offset)), offset);
    if (MACRO.matcher(line).find()) {
        return CompletionList.of(word, macros(context, word));
    }
    if (SECTION.matcher(line).matches()) {
        return CompletionList.of(word, sections(text, word));
    }
    if (KEY.matcher(line).matches()) {
        return CompletionList.of(word, keys(context, word));
    }
    return CompletionList.empty(offset);
}
