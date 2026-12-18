final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
final SyntaxTree tree = SyntaxTree.detached(green);
final TokenAtOffset atCaret = tree.root().tokenAtOffset(1);
final String result = atCaret.preferRight().text();
// "b"
return result;
