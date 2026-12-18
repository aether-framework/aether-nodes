final GreenNode green = GreenNode.of(
        FILE,
        List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
final List<String> kinds = new ArrayList<>();
SyntaxTree.detached(green).root().walk((node, _) -> {
    kinds.add(node.kind().name());
    return WalkControl.CONTINUE;
});
final List<String> result = List.copyOf(kinds);
// ["FILE", "ENTRY"]
return result;
