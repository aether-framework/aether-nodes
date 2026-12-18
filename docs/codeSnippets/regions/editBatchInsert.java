final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
final SyntaxTree tree = SyntaxTree.detached(green);
final SyntaxElement first = tree.root().element(0);
final SyntaxElement second = tree.root().element(1);
final SyntaxEditor editor = SyntaxEditor.on(tree);
editor.insertBefore(second, List.of(GreenToken.of(IDENT, "x")));
editor.delete(first);
final String result = SyntaxDump.indented(editor.finish().newTree().root());
// FILE@0..2\n  IDENT@0..1 "x"\n  IDENT@1..2 "b"\n
return result;
