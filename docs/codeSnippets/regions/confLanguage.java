@NotNull
public static final Language LANGUAGE = Language.builder(
                "conf", ConfKind.KINDS, Lexer.of(ConfKind.KINDS, new ConfLexer()))
        .tree(ConfKind.FILE, ConfParser::new, ConfParser::file)
        .codes(ConfCodes.class)
        .codes(PreprocessCodes.class)
        .codes(KitConfigCodes.class)
        .codes(KitLinesCodes.class)
        .explainCommand("conf --explain")
        .build();
