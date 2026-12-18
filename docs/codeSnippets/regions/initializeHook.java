final AtomicReference<InitializeContext> initialized = new AtomicReference<>();
final JsonObject advertised = JsonObject.builder().put("lint", "strict").build();
final LspInitializeParams params = new LspInitializeParams(
        null, null, null, null, ClientCapabilityPresets.minimal(), advertised, null, null);
try (LspTestClient client = LspTestClient.start(
        lineCountServer().onInitialize(initialized::set), LspTestClient.TIMEOUT)) {
    client.initialize(params);
    final int _ = client.shutdownAndExit();
}
return Json.write(Objects.requireNonNull(initialized.get()).initializationOptions());
