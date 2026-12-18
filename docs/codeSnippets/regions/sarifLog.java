final StringWriter out = new StringWriter();
final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "1 +"));
final SarifOptions options = SarifOptions.builder()
        .prettyPrint(false)
        .fingerprints(false)
        .build();
try (SarifLogWriter writer = SarifLogWriter.create(
        out,
        sources,
        new ToolDescriptor("example-compiler", "1.0", URI.create("https://example.test/compiler")),
        options)) {
    writer.accept(de.splatgames.aether.nodes.diagnostic.Diagnostic.error(
            unit.span(2, 3), "expected an operand"));
}
return out.toString();
