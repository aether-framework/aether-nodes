final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
        port = eighty
               ^^^^^^ error: expected an integer
        """);
final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 13), "expected an integer");
expected.assertMatches(DiagnosticList.of(List.of(diagnostic)), sources, unit.id());
