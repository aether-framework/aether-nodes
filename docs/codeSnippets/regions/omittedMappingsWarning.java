final SourceMap sources = SourceMap.create();
final CodeWriter out = CodeWriter.create();
try (final MappedRegion _ = out.mapped(new Span(SourceId.of(99), 0, 1))) {
    out.write("x");
}
final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
        "out.js", out.sourceMap(), sources, SourceMapV3Options.defaults());
final Diagnostic warning = result.toDiagnostic("out.js");
return warning == null ? "" : warning.message().toPlainString();
