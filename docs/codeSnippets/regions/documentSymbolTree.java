final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 4));
final LspDocumentSymbol child = LspDocumentSymbol.builder("value", 13, range, range).build();
final LspDocumentSymbol root = LspDocumentSymbol.builder("main", 12, range, range)
        .children(List.of(child))
        .build();
return root.name() + ":" + root.children().size() + ":" + root.children().getFirst().name();
