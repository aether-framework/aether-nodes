final BackslashContinuation continuation = Continuation.backslash();
final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
    if (context.atEnd()) {
        return Kind.EOF;
    }
    if (LineLexing.eatContinuation(context, continuation)) {
        return Kind.CONT;
    }
    if (LineLexing.eatTerminator(context)) {
        return Kind.NEWLINE;
    }
    final int current = context.peek();
    if (current == ' ' || current == '\t') {
        do {
            context.advance();
        } while (context.peek() == ' ' || context.peek() == '\t');
        return Kind.WS;
    }
    context.advance();
    if (current == '=') {
        return Kind.EQ;
    }
    return Character.isLetterOrDigit(current) ? Kind.IDENT : Kind.OTHER;
});
final SourceUnit physical = SourceUnit.standalone(SourceText.of("app.conf", "k = a\\\n  b\n"));
final TokenBuffer tokens = Tokenizer.tokenize(physical, KINDS.vocabulary(), lexer);
final List<Kind> kinds = new ArrayList<>();
for (int index = 0; index < tokens.size(); index++) {
    kinds.add(KINDS.require(tokens.kind(index)));
}
// kinds -> [IDENT, WS, EQ, WS, IDENT, CONT, WS, IDENT, NEWLINE, EOF]
// tokens.unit().text() -> "k = a\\\n  b\n"
