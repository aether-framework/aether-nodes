final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
final LoadResult first = snapshot.load(resource, Cancellation.NONE);
final LoadResult second = snapshot.load(resource, Cancellation.NONE);
final SourceText content = Objects.requireNonNull(snapshot.contentOf(resource));
return (first == second) + ":" + content.asString() + ":" + snapshot.loadedResources();
