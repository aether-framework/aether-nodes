final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
final Marker root = parser.open();
final Marker first = parser.open();
parser.bump();
CompletedMarker left = first.complete(kind(TinyKind.EXPR));
while (parser.eat(kind(TinyKind.PLUS))) {
    final Marker binary = left.precede();
    final Marker right = parser.open();
    parser.bump();
    right.complete(kind(TinyKind.EXPR));
    left = binary.complete(kind(TinyKind.BINARY));
}
root.complete(kind(TinyKind.ROOT));
return parser.finish().dump();
