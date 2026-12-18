@NotNull
public static final Language LANGUAGE = Language.builder(
                "confscript",
                Kind.KINDS,
                RuleLexer.builder(Kind.KINDS)
                        .punctuation()
                        .identifiers(
                                CharClass.ASCII_IDENT_START,
                                CharClass.ASCII_IDENT_PART.or(CharClass.of(".")),
                                Kind.NAME)
                        .number(NumberShape.decimalInteger(), Kind.NUMBER)
                        .whitespace(CharClass.HORIZONTAL_SPACE, Kind.WHITESPACE)
                        .newlines(Kind.NEWLINE)
                        .lineComment("#", Kind.COMMENT)
                        .build())
        .codes(RuntimeCodes.class)
        .codes(IsolationCodes.class)
        .build();
