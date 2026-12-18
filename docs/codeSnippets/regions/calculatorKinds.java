@SuppressWarnings("ImmutableEnumChecker")
enum Kind implements KindDeclaration {

    NUMBER(KindSpec.token().withDisplay("number")),

    PLUS(KindSpec.fixed("+")),

    MINUS(KindSpec.fixed("-")),

    STAR(KindSpec.fixed("*")),

    L_PAREN(KindSpec.fixed("(")),

    R_PAREN(KindSpec.fixed(")")),

    WHITESPACE(KindSpec.trivia()),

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
