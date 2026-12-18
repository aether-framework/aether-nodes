final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .fileExtensions("tiny")
        .syntax(SYNTAX)
        .hover((context, offset) -> new Hover(
                TextRange.of(0, context.text().length()),
                Markup.markdown("**" + context.text().asString() + "**")))
        .build();
try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
    client.initialize(ClientCapabilityPresets.vscodeLike());
    client.open("file:///example.tiny", "tiny", "word");
    final JsonValue hover = client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
            new LspTextDocumentPositionParams(
                    new LspTextDocumentIdentifier("file:///example.tiny"), new LspPosition(0, 2))));
    client.shutdownAndExit();
    return Json.write(hover);
}
