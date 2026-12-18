final OperatorTable arithmetic = OperatorTable.builder(PrattKind.KINDS)
        .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
        .infixLeft(2, PrattKind.BINARY, PrattKind.STAR)
        .prefix(3, PrattKind.PREFIX, PrattKind.MINUS)
        .build();
final OperatorTable multiplicative = arithmetic.without(kind(PrattKind.PLUS));
return arithmetic.prefixOperators().contains(kind(PrattKind.MINUS))
        && parseEnd(multiplicative, "1+2") == 1;
