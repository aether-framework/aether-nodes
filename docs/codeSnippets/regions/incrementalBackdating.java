try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
    try (Snapshot snapshot = engine.snapshot()) {
        snapshot.get(REPORT, "a.cfg");
    }
    engine.update(writer -> writer.set(TEXT, "a.cfg", "abc  "));
    try (Snapshot snapshot = engine.snapshot()) {
        snapshot.get(REPORT, "a.cfg");
        return snapshot.statistics().backdates();
    }
}
