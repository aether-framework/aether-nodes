final LanguageServer.Builder server = lineCountServer().request(
        "tiny/settings", JsonCodecs.RAW, JsonCodecs.INT,
        (params, context) -> context.analysis().settings().values().size());
try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
    client.initialize(ClientCapabilityPresets.minimal());
    final JsonValue before = client.request("tiny/settings", JsonObject.empty());
    final JsonObject settings = JsonObject.builder()
            .put("tiny", JsonObject.builder().put("lint", true).build())
            .build();
    client.notify("workspace/didChangeConfiguration",
            LspDidChangeConfigurationParams.CODEC.encode(
                    new LspDidChangeConfigurationParams(settings)));
    final JsonValue after = client.request("tiny/settings", JsonObject.empty());
    final int _ = client.shutdownAndExit();
    return before + ":" + after;
}
