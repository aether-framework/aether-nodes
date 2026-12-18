final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
final StringWriter out = new StringWriter();
try (JsonLinesDiagnosticWriter writer = JsonLinesDiagnosticWriter.builder(out, sources).build()) {
    writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
            unit.span(2, 3), "expected an operand"));
}
final JsonLinesReadResult result = JsonLinesDiagnosticReader.read(
        new StringReader(out.toString()), sources, CodeRegistry.empty(), SourceId::of);
return result.diagnostics().size() + ":" + result.isExact() + ":"
        + result.diagnostics().all().getFirst().message().toPlainString();
