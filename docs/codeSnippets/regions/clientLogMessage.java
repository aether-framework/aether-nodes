final LanguageServer.Builder server = lineCountServer().request(
        "tiny/log", JsonCodecs.RAW, JsonCodecs.BOOLEAN, (params, context) -> {
            context.clientChannel().logMessage(MessageType.INFO, "index ready");
            return true;
        });
try (LspTestClient client = LspTestClient.start(server, LspTestClient.TIMEOUT)) {
    client.initialize(ClientCapabilityPresets.minimal());
    final JsonValue _ = client.request("tiny/log", JsonObject.empty());
    final LspMessageParams logged = LspMessageParams.CODEC.decode(
            client.awaitNotification("window/logMessage").params());
    final int _ = client.shutdownAndExit();
    return logged.message();
}
