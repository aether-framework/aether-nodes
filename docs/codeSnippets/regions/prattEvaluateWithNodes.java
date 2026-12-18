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
final AtomicReference<Long> value = new AtomicReference<>();
final ParseResult<Void> result = Parsing.parseTree(
        tokens, kind(PrattKind.ROOT), parser -> parser,
        parser -> value.set(Pratt.evaluateWithNodes(parser, table, atom, values)));
return value.get() + "\n" + Objects.requireNonNull(result.events()).dump();
