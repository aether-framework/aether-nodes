final EnumLexer<TinyKind> enumLexer = cx -> {
    cx.eatWhile(CharClass.ASCII_IDENT_PART);
    return TinyKind.IDENT;
};
final Lexer lexer = Lexer.of(KINDS, enumLexer);
return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).size();
