final Pratt.ValueAtom<Long> atom = parser -> {
    if (!parser.at(kind(PrattKind.NUMBER))) {
        return null;
    }
    final long value = Long.parseLong(parser.currentText());
    parser.bump();
    return value;
};
final PrattValues<Long> values = (operator, left, right) ->
        operator.id() == kind(PrattKind.PLUS).id()
                ? value(left) + value(right) : value(left) * value(right);
final ParseResult<Long> result = Parsing.parse(
        tokens, parser -> parser,
        parser -> Pratt.evaluate(parser, table, atom, values));
return Objects.requireNonNull(result.value());
