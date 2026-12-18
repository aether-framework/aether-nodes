@NotNull
static final Lexer LEXER = RuleLexer.builder(MoteKind.KINDS)
        .whitespace(CharClass.PATTERN_WHITE_SPACE, MoteKind.WHITESPACE)
        .lineComment("//", MoteKind.COMMENT)
        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, MoteKind.IDENT)
        .number(NumberShape.decimalInteger(), MoteKind.INT)
        .quoted('"', '\\', false, MoteKind.STRING)
        .punctuation()
        .build();

@NotNull
public static final Language LANGUAGE = Language.builder("mote-part2", MoteKind.KINDS, LEXER)
        .tree(MoteKind.FILE, MoteParser::new, MoteParser::file)
        .parseOptions(ParseOptions.defaults().withMaxNesting(128))
        .build();
