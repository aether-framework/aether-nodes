final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenToken.of(IDENT, "old")));
final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
final SyntaxTree replaced = oldName.replaceWith(GreenToken.of(IDENT, "new"));
final String result = replaced.text();
// "new"
return result;
