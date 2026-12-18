@SuppressWarnings("ImmutableEnumChecker")
enum MoteKind implements KindDeclaration {
    IDENT(KindSpec.token().withDisplay("identifier")),
    INT(KindSpec.token().withDisplay("integer")),
    L_PAREN(KindSpec.fixed("(")),
    R_PAREN(KindSpec.fixed(")")),
    PLUS(KindSpec.fixed("+")),
    MINUS(KindSpec.fixed("-")),
    STAR(KindSpec.fixed("*")),
    SLASH(KindSpec.fixed("/")),
    WHITESPACE(KindSpec.trivia()),
    COMMENT(KindSpec.comment()),
    UNKNOWN(KindSpec.errorToken()),
    EOF(KindSpec.eof()),
    ERROR(KindSpec.errorNode());

    @NotNull
    static final EnumKinds<MoteKind> KINDS = EnumKinds.of(MoteKind.class);
    @NotNull
    private final KindSpec spec;

    MoteKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
