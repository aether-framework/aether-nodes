final Lexer lexer = RuleLexer.builder(KINDS)
        .whitespace(CharClass.HORIZONTAL_SPACE, TinyKind.WHITESPACE)
        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, TinyKind.IDENT)
        .number(NumberShape.decimalInteger(), TinyKind.NUMBER)
        .punctuation()
        .build();
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
return tokens.dump();
