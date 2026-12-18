final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
final Suggestion suggestion = Suggestion.of(Message.text("replace with an integer"),
        Applicability.MACHINE_APPLICABLE, List.of(TextEdit.replace(unit.span(7, 9), "80")));
final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port")
        .withSuggestions(List.of(suggestion));
return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
