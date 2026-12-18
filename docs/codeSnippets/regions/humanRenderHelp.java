final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
final Diagnostic diagnostic = Diagnostic.builder(
                Severity.ERROR, Message.text("expected an expression"))
        .primary(unit.span(4, 5), "expected an expression")
        .help("insert a value before the operator")
        .build();
return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
