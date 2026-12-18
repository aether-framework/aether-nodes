final ResourceResolver resolver = ResourceResolvers.directory(root);
final ResourceLookup lookup = resolver.resolve(root.resolve("config/app.cfg").toString(), null);
final ResourceId id = switch (lookup) {
    case ResourceLookup.Found found -> found.resource();
    case ResourceLookup.NotFound missing -> throw new IllegalStateException(missing.tried().toString());
    case ResourceLookup.Denied denied -> throw new IllegalStateException(denied.reason());
    case ResourceLookup.Invalid invalid -> throw new IllegalArgumentException(invalid.reason());
};
final LoadResult result = resolver.load(id, Cancellation.NONE);
return switch (result) {
    case LoadResult.Loaded loaded -> loaded.text().asString();
    case LoadResult.Failed failed -> failed.problem().detail();
};
