final OperatorTable labelled = OperatorTable.builder(PrattKind.KINDS)
        .infixLeft(1, PrattKind.BINARY, PrattKind.PLUS)
        .operandLabel("expression")
        .build();
return evaluateMessage(labelled, "1 + * 2");
