final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
final SyntaxTree first = SyntaxTree.detached(green);
final SyntaxNodePtr pointer = SyntaxNodePtr.of(first.root().child(ENTRY));
final SyntaxTree second = SyntaxTree.detached(green);
final boolean result = pointer.resolve(second) != null;
// true
return result;
