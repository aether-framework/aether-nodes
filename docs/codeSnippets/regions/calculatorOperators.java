@NotNull
static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
        .infixLeft(1, Kind.BINARY, Kind.PLUS, Kind.MINUS)
        .infixLeft(2, Kind.BINARY, Kind.STAR)
        .prefix(3, Kind.PREFIX, Kind.MINUS)
        .operandLabel("expression")
        .build();
