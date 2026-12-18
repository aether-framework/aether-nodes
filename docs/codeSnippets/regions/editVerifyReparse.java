final GreenNode green = GreenNode.of(
        FILE, List.of(GreenToken.of(IDENT, "name")));
final SyntaxTree tree = SyntaxTree.detached(green);
return SyntaxVerifier.verifyReparse(tree, text -> SyntaxTree.detached(
        GreenNode.of(FILE, List.of(GreenToken.of(IDENT, text)))));
