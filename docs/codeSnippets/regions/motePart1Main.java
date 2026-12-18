@NotNull
public static TokenBuffer tokenize(@NotNull final String text) {
    Objects.requireNonNull(text, "text");
    final SourceUnit unit = SourceUnit.standalone(SourceText.of("part1.mote", text));
    return Tokenizer.tokenize(unit, MoteKind.KINDS.vocabulary(), LEXER);
}

public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    final String text = args.length == 0 ? "total + 2 * (3 - 4) // sum" : String.join(" ", args);
    System.out.print(tokenize(text).dump());
}
