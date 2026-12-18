final String text = "library";
try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
    engine.update(writer -> {
        writer.set(TEXT, "lib.cfg", text, Durability.HIGH);
        writer.set(TEXT, "open.cfg", "draft", Durability.LOW);
    });
    return engine.revision();
}
