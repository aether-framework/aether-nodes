@NotNull
public static TokenBuffer tokenizeForEditor(@NotNull final SourceUnit unit, @NotNull final ModeTable states) {
    Objects.requireNonNull(unit, "unit");
    Objects.requireNonNull(states, "states");
    return Tokenizer.tokenize(
            unit,
            LineKind.KINDS.vocabulary(),
            LineLexer.LEXER,
            LineLexer.OPTIONS.withStates(states).withLookahead(true));
}
