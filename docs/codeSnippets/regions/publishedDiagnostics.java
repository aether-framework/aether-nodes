try (LspTestClient client = LspTestClient.start(ServerSnippets.lineCountServer())) {
    client.initialize(ClientCapabilityPresets.minimal());
    client.open("file:///example.tiny", "tiny", "a !");
    final String code = client.awaitDiagnostics("file:///example.tiny")
            .diagnostics().getFirst().code();
    client.shutdownAndExit();
    return code;
}
