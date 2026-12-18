L_BRACKET(KindSpec.fixed("[")),

R_BRACKET(KindSpec.fixed("]")),

EQ(KindSpec.fixed("=")),

KEY(KindSpec.token().withDisplay("key")),

VALUE_TEXT(KindSpec.token().withDisplay("value")),

DIRECTIVE(KindSpec.token().withDisplay("directive")),

WHITESPACE(KindSpec.trivia()),

NEWLINE(KindSpec.trivia()),

COMMENT(KindSpec.comment()),

UNKNOWN(KindSpec.errorToken()),

EOF(KindSpec.eof()),

FILE(KindSpec.node()),

HEADER(KindSpec.node()),

ENTRY(KindSpec.node()),

DIRECTIVE_LINE(KindSpec.node()),

ERROR(KindSpec.errorNode());

@NotNull
public static final EnumKinds<ConfKind> KINDS = EnumKinds.of(ConfKind.class);

@NotNull
private final KindSpec spec;

ConfKind(@NotNull final KindSpec spec) {
    this.spec = spec;
}

@NotNull
@Override
public KindSpec spec() {
    return this.spec;
}
