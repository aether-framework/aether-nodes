@NotNull
static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
        .infixLeft(1, Kind.BINARY, Kind.EQUALS, Kind.LESS)
        .infixLeft(2, Kind.BINARY, Kind.PLUS, Kind.MINUS)
        .infixLeft(3, Kind.BINARY, Kind.STAR)
        .prefix(4, Kind.PREFIX, Kind.MINUS)
        .operandLabel("expression")
        .build();
