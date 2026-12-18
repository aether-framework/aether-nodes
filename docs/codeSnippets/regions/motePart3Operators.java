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
        .operandLabel("expression")
        .build();
