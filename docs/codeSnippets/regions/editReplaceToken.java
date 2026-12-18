final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(
                IDENT,
                "old",
                List.of(),
                List.of(new GreenTrivia(WHITESPACE, " ")))));
final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
final SyntaxEditor editor = SyntaxEditor.on(oldName.tree());
editor.replace(oldName, oldName.green().withTokenText("new"));
final String result = editor.finish().newTree().text();
// "new "
return result;
