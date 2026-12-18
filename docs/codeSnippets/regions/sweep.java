final SourceMap sources = SourceMap.create();
final ResourceId a = ResourceId.parse("file:///p/a.cfg");
final ResourceId b = ResourceId.parse("file:///p/b.cfg");
sources.addRoot(SourceText.of("a.cfg", "one"), a);
sources.addRoot(SourceText.of("b.cfg", "two"), b);
sources.addRoot(SourceText.of("a.cfg", "changed"), a);
return sources.sweep((final SourceUnit root) -> !root.name().equals("b.cfg"));
