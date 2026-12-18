final ParseOptions options = ParseOptions.defaults().withTreeMode(TreeMode.NONE);
final Parser parser = Parser.create(tokens, options, Diagnostics.create());
int identifiers = 0;
while (!parser.atEof()) {
    if (parser.at(kind(TinyKind.IDENT))) {
        identifiers++;
        parser.bump();
    } else if (!parser.eat(kind(TinyKind.PLUS))) {
        parser.bump();
    }
}
parser.finish();
return identifiers;
