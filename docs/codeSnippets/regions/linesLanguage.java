@NotNull
static final Language LANGUAGE = Language.builder("lines", LineKind.KINDS, LineLexer.LEXER)
        .lexOptions(LineLexer.OPTIONS)
        .tree(LineKind.FILE, LineGrammar::new, LineGrammar::file)
        .codes(LineCodes.class)
        .build();
