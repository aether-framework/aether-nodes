final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("module.pk", "a\nb"));
final List<GeneratedMapping> positions = List.of(
        new GeneratedMapping(0, 0, unit.span(0, 1), "header"),
        new GeneratedMapping(0, 17, null, null),
        new GeneratedMapping(0, 40, unit.span(2, 3), null));
return SourceMapV3Writer.write("module.wasm", positions, sources, SourceMapV3Options.defaults());
