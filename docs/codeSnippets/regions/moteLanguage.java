@NotNull
public static final Language LANGUAGE = Language.builder("mote", MoteKind.KINDS, LEXER)
        .tree(MoteKind.FILE, MoteParser::new, MoteParser::file)
        .parseOptions(ParseOptions.defaults().withMaxNesting(128))
        .codes(MoteCodes.class)
        .build();
