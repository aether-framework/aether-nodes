final Fixture fixture = Fixture.parse("""
        value
          ^ error: invalid value
        """);
final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "invalid value");
DiagnosticExpectations.assertMatches(
        fixture, sources, DiagnosticList.of(List.of(diagnostic)));
