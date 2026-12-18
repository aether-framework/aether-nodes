final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("app.cfg", ""),
        ResourceId.file(Path.of("/project/src/app.cfg")));
final PathFormatter formatter = PathFormatter.relativeTo(Path.of("/project"));
return formatter.format(unit);
