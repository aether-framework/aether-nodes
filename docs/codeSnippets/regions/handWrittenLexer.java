final Lexer lexer = cx -> {
    if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
        cx.eatWhile(CharClass.ASCII_IDENT_PART);
        return KINDS.kind(TinyKind.IDENT);
    }
    cx.advanceCodePoint();
    return KINDS.kind(TinyKind.ERROR_TOKEN);
};
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
return tokens.dump();
