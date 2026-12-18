try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
        .lru(LENGTH, 1)
        .sweepAfter(64)
        .build()) {
    engine.update(writer -> {
        writer.set(TEXT, "a.cfg", "abc");
        writer.set(TEXT, "b.cfg", "de");
    });
    try (Snapshot snapshot = engine.snapshot()) {
        snapshot.get(LENGTH, "a.cfg");
        snapshot.get(LENGTH, "b.cfg");
    }
    engine.update(writer -> writer.set(TEXT, "c.cfg", "x"));
    return engine.statistics().evictions();
}
