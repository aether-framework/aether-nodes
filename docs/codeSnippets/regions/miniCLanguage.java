@NotNull
static final Language LANGUAGE = Language.builder("minic", MiniCKind.KINDS, MiniCLexer.LEXER)
        .tree(MiniCKind.FILE, MiniCGrammar::new, MiniCGrammar::file)
        .build();
