final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
final Diagnostic diagnostic = Diagnostic.error(
        unit.span(4, 5), "expected an expression, found `*`");
return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
