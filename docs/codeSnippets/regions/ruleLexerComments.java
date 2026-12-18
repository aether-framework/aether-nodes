final Lexer lexer = RuleLexer.builder(KINDS.vocabulary())
        .whitespace(CharClass.HORIZONTAL_SPACE, KINDS.kind(TinyKind.WHITESPACE))
        .lineComment("//", KINDS.kind(TinyKind.COMMENT))
        .blockComment("(*", "*)", true, KINDS.kind(TinyKind.COMMENT))
        .quoted('"', '\\', false, KINDS.kind(TinyKind.STRING))
        .build();
return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer).dump();
