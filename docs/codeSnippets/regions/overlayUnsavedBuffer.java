final ResourceId id = ResourceId.parse("mem:/editor.cfg");
final SourceText unsaved = SourceText.of("editor.cfg", "port = 8080");
final ResourceResolver resolver = ResourceResolvers.overlay(Map.of(id, unsaved), fallback);
final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(id, Cancellation.NONE);
return loaded.text().asString();
