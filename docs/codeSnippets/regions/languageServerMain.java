final LanguageFeatures features = LanguageFeatures.builder("tiny")
        .fileExtensions("tiny")
        .syntax((text, sources, unit, diagnostics, cancellation) ->
                new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
        .build();
final LanguageServer server = LanguageServer.builder(features).serverInfo("tiny-ls", "1.0.0").build();
return LspLauncher.launch(args, server);
