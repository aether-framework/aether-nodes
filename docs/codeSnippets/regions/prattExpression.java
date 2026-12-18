final Pratt.Atom atom = parser -> {
    if (!parser.at(kind(PrattKind.NUMBER))) {
        return null;
    }
    final Marker literal = parser.open();
    parser.bump();
    return literal.complete(kind(PrattKind.LITERAL));
};
final ParseResult<Void> result = Parsing.parseTree(
        tokens, kind(PrattKind.ROOT), parser -> parser,
        parser -> Pratt.expression(parser, table, atom));
return Objects.requireNonNull(result.events()).dump();
