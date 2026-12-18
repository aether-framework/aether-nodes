try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    engine.update(writer -> writer.set(TEXT, "a.cfg", "abc"));
    try (Snapshot snapshot = engine.snapshot()) {
        snapshot.get(LENGTH, "a.cfg");
    }
    final StringBuilder dot = new StringBuilder();
    engine.dumpGraph(dot);
    return dot.toString();
}
