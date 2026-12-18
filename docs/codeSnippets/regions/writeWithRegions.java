final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("hello.pk", "print 1\nprint 2\n"));
final CodeWriter out = CodeWriter.create();
out.line("function main() {").indent();
try (final MappedRegion _ = out.mapped(unit.span(0, 7), "print")) {
    out.line("console.log(1);");
}
try (final MappedRegion _ = out.mapped(unit.span(8, 15), "print")) {
    out.line("console.log(2);");
}
out.dedent().line("}");
return SourceMapV3Writer.write("hello.js", out.sourceMap(), sources, SourceMapV3Options.defaults());
