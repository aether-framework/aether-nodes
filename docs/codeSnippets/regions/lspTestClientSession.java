try (LspTestClient client = LspTestClient.start(lineCountServer())) {
    client.initialize(ClientCapabilityPresets.minimal());
    client.open("file:///example.tiny", "tiny", "a\nb\nc");
    final JsonValue lines = client.request("tiny/lineCount",
            LineCountParams.CODEC.encode(new LineCountParams("file:///example.tiny")));
    final int status = client.shutdownAndExit();
    return lines + ":" + status;
}
