final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("answer.pk", "answer = 42"));
final CodeWriter out = CodeWriter.create();
try (final MappedRegion _ = out.mapped(unit.span(0, 6), "answer")) {
    out.write("answer");
}
final OutputSourceMap map = out.sourceMap();
return unit.span(0, 6).equals(map.originAt(3))
        && map.generatedFor(unit.span(0, 6)).equals(map.mappings());
