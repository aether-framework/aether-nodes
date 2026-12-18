@SuppressWarnings("ImmutableEnumChecker")
enum Kind implements KindDeclaration {

    LET(KindSpec.keyword("let")),

    IF(KindSpec.keyword("if")),

    THEN(KindSpec.keyword("then")),

    ELSE(KindSpec.keyword("else")),

    NAME(KindSpec.token().withDisplay("name")),

    NUMBER(KindSpec.token().withDisplay("number")),

    ASSIGN(KindSpec.fixed("=")),

    EQUALS(KindSpec.fixed("==")),

    LESS(KindSpec.fixed("<")),

    PLUS(KindSpec.fixed("+")),

    MINUS(KindSpec.fixed("-")),

    STAR(KindSpec.fixed("*")),

    L_PAREN(KindSpec.fixed("(")),

    R_PAREN(KindSpec.fixed(")")),

    COMMA(KindSpec.fixed(",")),

    WHITESPACE(KindSpec.trivia()),

    NEWLINE(KindSpec.trivia()),

    COMMENT(KindSpec.comment()),

    UNKNOWN(KindSpec.errorToken()),

    EOF(KindSpec.eof()),

    BINARY(KindSpec.node()),

    PREFIX(KindSpec.node()),

    ERROR(KindSpec.errorNode());

    @NotNull
    static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    @NotNull
    private final KindSpec spec;

    Kind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
