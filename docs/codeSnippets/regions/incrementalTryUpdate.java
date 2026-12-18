try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    return engine.tryUpdate(
            writer -> writer.set(TEXT, "a.cfg", "abc"), Duration.ofMillis(100));
}
