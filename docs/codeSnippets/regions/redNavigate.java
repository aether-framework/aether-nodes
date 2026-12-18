final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "name")));
final SyntaxTree tree = SyntaxTree.detached(green);
final SyntaxToken name = tree.root().token(IDENT);
final List<Object> result = List.of(name.text(), name.range(), name.fullRange());
// ["name", TextRange[start=0, end=4], TextRange[start=0, end=4]]
return result;
