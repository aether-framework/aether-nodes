final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("guest.pk", "return 42\n"));
final CodeWriter out = CodeWriter.create();
try (final MappedRegion _ = out.mapped(unit.span(0, 9))) {
    out.line("return 42;");
}
return SmapWriter.write("Guest.java", out.sourceMap(), sources, SmapOptions.defaults());
