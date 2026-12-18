final JsonObject raw = JsonFields.requireObject(Json.parse("""
        {"textDocument":{"hover":{"contentFormat":["plaintext","markdown"]}}}
        """));
final ClientCapabilities capabilities = ClientCapabilities.of(raw);
return capabilities.supports(ProtocolFeature.HOVER_MARKDOWN)
        + ":" + capabilities.flag("window.workDoneProgress");
