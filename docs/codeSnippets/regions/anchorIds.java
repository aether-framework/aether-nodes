final GreenNode root = GreenNode.of(FILE, List.of(
        GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "main"),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port"))),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port")))))));
final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
        .ids().stream().map(AnchorId::toString).toList();
// ["SECTION:main", "SECTION:main/ENTRY:port", "SECTION:main/ENTRY:port#1"]
return result;
