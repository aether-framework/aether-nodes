@SuppressWarnings("ImmutableEnumChecker")
enum CalcKind implements KindDeclaration {

    NUMBER(KindSpec.token().withDisplay("number")),

    PLUS(KindSpec.fixed("+")),

    MINUS(KindSpec.fixed("-")),

    STAR(KindSpec.fixed("*")),

    L_PAREN(KindSpec.fixed("(")),

    R_PAREN(KindSpec.fixed(")")),

    LET(KindSpec.keyword("let")),

    WHITESPACE(KindSpec.trivia()),

    UNKNOWN(KindSpec.errorToken()),

    EOF(KindSpec.eof()),

    BINARY(KindSpec.node()),

    ERROR(KindSpec.errorNode());

    static final EnumKinds<CalcKind> KINDS = EnumKinds.of(CalcKind.class);

    @NotNull
    private final KindSpec spec;

    CalcKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
