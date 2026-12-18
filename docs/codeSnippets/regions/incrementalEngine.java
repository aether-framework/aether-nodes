try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
    try (Snapshot snapshot = engine.snapshot()) {
        return snapshot.get(LENGTH, "a.cfg");
    }
}
