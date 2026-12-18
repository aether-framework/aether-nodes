final SourceMap sources = SourceMap.create();
final SourceUnit physical = sources.addRoot(SourceText.of("app.conf", "key = va\\\nlue\n"));
final Diagnostics diagnostics = Diagnostics.create();
final LogicalText logical = LogicalText.of(
        physical, Continuation.backslash(), LineLimits.defaults(), diagnostics);
final SourceUnit joined = logical.register();
final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
    if (context.atEnd()) {
        return Kind.EOF;
    }
    if (Character.isLetter(context.peek())) {
        do {
            context.advance();
        } while (Character.isLetter(context.peek()));
        return Kind.IDENT;
    }
    context.advance();
    return context.lexemeEquals(" ") ? Kind.WS : Kind.OTHER;
});
final TokenBuffer tokens = Tokenizer.tokenize(joined, KINDS.vocabulary(), lexer);
final Span physicalSpan = logical.toSourceSpan(tokens.start(4), tokens.end(4));
// logical.text() -> "key = value\n"
// physical span -> 6..13
