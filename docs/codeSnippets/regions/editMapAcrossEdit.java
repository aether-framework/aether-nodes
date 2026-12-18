final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
final SyntaxTree tree = SyntaxTree.detached(green);
final SyntaxElement replaced = tree.root().element(0);
final SyntaxElement untouched = tree.root().element(1);
final SyntaxEditor editor = SyntaxEditor.on(tree);
editor.replace(replaced, GreenToken.of(IDENT, "long"));
final SyntaxEdit edit = editor.finish();
final List<Object> result = List.of(
        edit.map(replaced) == null,
        edit.map(untouched).fullRange());
// [true, TextRange[start=4, end=5]]
return result;
