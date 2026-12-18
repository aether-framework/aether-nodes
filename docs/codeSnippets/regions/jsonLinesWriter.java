final StringWriter out = new StringWriter();
final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
    final Diagnostics diagnostics = Diagnostics.builder().sink(writer).build();
    diagnostics.error(unit.span(2, 3), "expected an operand");
    diagnostics.finish();
    writer.writeSummary(diagnostics);
}
return out.toString();
