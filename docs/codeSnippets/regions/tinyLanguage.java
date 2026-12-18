@NotNull
static final Language LANGUAGE = Language.builder(
                "tiny",
                TinyKind.KINDS,
                RuleLexer.builder(TinyKind.KINDS)
                        .whitespace(CharClass.PATTERN_WHITE_SPACE, WHITESPACE)
                        .lineComment("//", COMMENT)
                        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, IDENT)
                        .number(NumberShape.decimalInteger(), NUMBER)
                        .punctuation()
                        .build())
        .codes(TinyCodes.class)
        .build();
