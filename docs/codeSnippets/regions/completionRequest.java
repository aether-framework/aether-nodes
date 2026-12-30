final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .fileExtensions("tiny")
        .syntax((text, sources, unit, diagnostics, cancellation) ->
                new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
        .completion((context, offset, trigger) -> CompletionList.of(
                CompletionList.wordRange(context.text(), offset, Character::isLetter),
                List.of(CompletionItem.of("alpha", CompletionKind.VARIABLE),
                        CompletionItem.of("alphabet", CompletionKind.VARIABLE))))
        .build();
try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
    client.initialize(ClientCapabilityPresets.vscodeLike());
    client.open("file:///example.tiny", "tiny", "al");
    final LspCompletionList list = LspCompletionList.CODEC.decode(client.request(
            "textDocument/completion", LspTextDocumentPositionParams.CODEC.encode(
                    new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier("file:///example.tiny"),
                            new LspPosition(0, 2)))));
    final int _ = client.shutdownAndExit();
    return list.items().stream().map(LspCompletionItem::label).collect(Collectors.joining(", "));
}
