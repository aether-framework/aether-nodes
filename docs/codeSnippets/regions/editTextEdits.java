final SourceId unit = SourceId.of(0);
final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "old")));
final SyntaxTree tree = SyntaxTree.of(green, unit);
final SyntaxEditor editor = SyntaxEditor.on(tree);
editor.replace(tree.root().element(0), GreenToken.of(IDENT, "new"));
final SyntaxEdit edit = editor.finish();
String result = tree.text();
for (int index = edit.textEdits().size() - 1; index >= 0; index--) {
    final TextEdit textEdit = edit.textEdits().get(index);
    result = result.substring(0, textEdit.span().start())
            + textEdit.replacement()
            + result.substring(textEdit.span().end());
}
// "new"
return result;
