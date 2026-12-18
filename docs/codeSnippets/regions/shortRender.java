final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
return ShortRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
