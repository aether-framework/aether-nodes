final GreenNode root = GreenNode.of(FILE, List.of(
        GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a"))),
        GreenNode.of(ENTRY, List.of()),
        GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a")))));
final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(ENTRY), node -> {
    final SyntaxToken key = node.firstToken();
    return key == null ? null : key.text();
});
final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
        .ids().stream().map(AnchorId::toString).toList();
// ["ENTRY:a", "ENTRY", "ENTRY:a#1"]
return result;
