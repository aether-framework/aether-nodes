final LanguageServer server = ServerSnippets.lineCountServer()
        .diagnosticsDebounce(Duration.ofMillis(25))
        .diagnosticSource("tiny-custom")
        .maxDiagnosticsPerDocument(250)
        .mirrorIncludeErrors(false)
        .build();
return server;
