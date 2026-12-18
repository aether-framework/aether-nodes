final ConcurrentHashMap<String, String> disk = new ConcurrentHashMap<>();
disk.put("a.cfg", "abc");
final InputDef<String, String> file = InputDef.<String, String>builder("file")
        .loader(disk::get)
        .build();
final QueryDef<String, Integer> size = QueryDef.of(
        "size", (context, path) -> context.input(file, path).length());
try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder()
        .loaderDurability(file, Durability.MEDIUM)
        .build()) {
    try (Snapshot snapshot = engine.snapshot()) {
        snapshot.get(size, "a.cfg");
    }
    disk.put("a.cfg", "abcdef");
    engine.update(writer -> writer.reload(file, "a.cfg"));
    try (Snapshot snapshot = engine.snapshot()) {
        return snapshot.get(size, "a.cfg");
    }
}
