@NotNull
static final OperatorTable OPERATORS = OperatorTable.builder(MoteKind.KINDS)
        .infixRight(1, MoteKind.ASSIGN, MoteKind.EQ)
        .infixLeft(2, MoteKind.BINARY, MoteKind.PIPE_PIPE)
        .infixLeft(3, MoteKind.BINARY, MoteKind.AMP_AMP)
        .infixNonAssociative(4, MoteKind.BINARY,
                MoteKind.EQ_EQ, MoteKind.BANG_EQ, MoteKind.LT, MoteKind.LT_EQ,
                MoteKind.GT, MoteKind.GT_EQ)
        .infixLeft(5, MoteKind.BINARY, MoteKind.PLUS, MoteKind.MINUS)
        .infixLeft(6, MoteKind.BINARY, MoteKind.STAR, MoteKind.SLASH)
        .prefix(7, MoteKind.PREFIX, MoteKind.MINUS, MoteKind.BANG)
        .postfixDelimited(8, MoteKind.CALL, MoteKind.L_PAREN, MoteKind.R_PAREN,
                parser -> new MoteParser(parser).arguments())
        .operandLabel("expression")
        .build();

@NotNull
private static final KindSet EXPRESSION_FIRST = MoteKind.KINDS.setOf(
        MoteKind.INT, MoteKind.STRING, MoteKind.TRUE, MoteKind.FALSE, MoteKind.IDENT,
        MoteKind.L_PAREN, MoteKind.L_BRACE, MoteKind.IF, MoteKind.WHILE,
        MoteKind.MINUS, MoteKind.BANG);

private void arguments() {
    this.separated(MoteKind.COMMA, MoteKind.R_PAREN, EXPRESSION_FIRST, this::expression);
}
