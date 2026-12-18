@NotNull
static final Lexer LEXER = RuleLexer.builder(MoteKind.KINDS)
        .whitespace(CharClass.PATTERN_WHITE_SPACE, MoteKind.WHITESPACE)
        .lineComment("//", MoteKind.COMMENT)
        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, MoteKind.IDENT)
        .number(NumberShape.decimalInteger(), MoteKind.INT)
        .punctuation()
        .build();
