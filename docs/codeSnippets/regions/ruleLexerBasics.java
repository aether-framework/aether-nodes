final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
        .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                KINDS.kind(TinyKind.IDENT))
        .number(NumberShape.decimalInteger(), KINDS.kind(TinyKind.NUMBER))
        .punctuation()
        .build();
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer);
return tokens.dump();
