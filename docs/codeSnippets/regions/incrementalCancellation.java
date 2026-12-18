final CancellationSource request = CancellationSource.create();
try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
    try (Snapshot snapshot = engine.snapshot(request.token())) {
        snapshot.get(LENGTH, "a.cfg");
        return "none";
    } catch (final QueryCancelledException cancelled) {
        return switch (cancelled.reason()) {
            case NEW_REVISION -> "content modified";
            case REQUESTED -> "request cancelled";
            case CLOSED -> "server shutting down";
        };
    }
}
