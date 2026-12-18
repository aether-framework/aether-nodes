@SuppressWarnings("ImmutableEnumChecker")
public enum SigKind implements KindDeclaration {

    L_PAREN(KindSpec.fixed("(")),

    R_PAREN(KindSpec.fixed(")")),

    L_BRACKET(KindSpec.fixed("[")),

    R_BRACKET(KindSpec.fixed("]")),

    LT(KindSpec.fixed("<")),

    GT(KindSpec.fixed(">")),

    COMMA(KindSpec.fixed(",")),

    DOT(KindSpec.fixed(".")),

    IDENT(KindSpec.token().withDisplay("identifier")),

    WHITESPACE(KindSpec.trivia()),

    UNKNOWN(KindSpec.errorToken()),

    EOF(KindSpec.eof()),

    ERROR(KindSpec.errorNode());

    @NotNull
    public static final EnumKinds<SigKind> KINDS = EnumKinds.of(SigKind.class);

    @NotNull
    public static final Vocabulary VOCABULARY = KINDS.vocabulary().toBuilder()
            .bracket(KINDS.kind(LT), KINDS.kind(GT))
            .build();

    @NotNull
    public static final Lexer LEXER = RuleLexer.builder(VOCABULARY)
            .whitespace(CharClass.PATTERN_WHITE_SPACE, KINDS.kind(WHITESPACE))
            .identifiers(CharClass.ASCII_IDENT_START.or(CharClass.of("$")),
                    CharClass.ASCII_IDENT_PART.or(CharClass.of("$")), KINDS.kind(IDENT))
            .punctuation()
            .build();
