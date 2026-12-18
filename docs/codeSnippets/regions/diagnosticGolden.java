final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("/main", "bad\n"));
final DiagnosticList diagnostics = DiagnosticList.of(
        List.of(Diagnostic.error(unit.span(0, 3), "invalid input")));
DiagnosticSnapshots.assertHuman(
        Path.of("src/test/resources/diagnostics/human/portExample.txt"),
        diagnostics,
        sources);
