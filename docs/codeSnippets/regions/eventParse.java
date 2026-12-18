final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
final Marker root = parser.open();
while (!parser.atEof()) {
    parser.bump();
}
root.complete(kind(TinyKind.ROOT));
final ParseEvents events = parser.finish();
return events.dump();
