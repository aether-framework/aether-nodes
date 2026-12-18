final OperatorTable table = OperatorTable.builder(TK.KINDS)
        .infixLeft(1, TK.BINARY, TK.PLUS)
        .infixLeft(2, TK.BINARY, TK.STAR)
        .build();
final Syntax<Long> number = Combinators.text(kind(TK.NUMBER)).map(Long::parseLong);
final PrattValues<Long> values = (operator, left, right) ->
        operator.id() == kind(TK.PLUS).id()
                ? (left == null ? 0 : left) + (right == null ? 0 : right)
                : (left == null ? 0 : left) * (right == null ? 0 : right);
final Grammar<Long> grammar = Grammar.of(VOCABULARY,
        Combinators.expression(table, number, values));
final ParseResult<Long> result = grammar.parse(tokens("1 + 2 * 3"));
final Long value = result.value();
return value == null ? 0 : value;
