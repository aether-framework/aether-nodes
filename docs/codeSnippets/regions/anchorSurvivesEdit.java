final GreenNode firstRoot = GreenNode.of(FILE, List.of(
        GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "main"),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "80"))),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "local")))))));
final GreenNode secondRoot = GreenNode.of(FILE, List.of(
        GreenNode.of(SECTION, List.of(
                GreenToken.of(IDENT, "main"),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "443"))),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "debug"), GreenToken.of(IDENT, "on"))),
                GreenNode.of(ENTRY, List.of(
                        GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "remote")))))));
final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
final SyntaxTree first = SyntaxTree.detached(firstRoot);
final SyntaxNode oldHost = first.root().child(SECTION).children(ENTRY).get(1);
final AnchorId hostId = Objects.requireNonNull(AnchorMap.build(first, policy).idOf(oldHost));
final AnchorMap current = AnchorMap.build(SyntaxTree.detached(secondRoot), policy);
final String result = Objects.requireNonNull(current.resolve(hostId)).text();
// "hostremote"
return result;
