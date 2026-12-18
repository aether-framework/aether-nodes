final ActionKey key = KeyWriter.start("example/compile/v1")
        .put("unit", "src:main.calc")
        .finish();
final OutputPath path = OutputPath.of("main.txt");
final byte[] output = "compiled\n".getBytes(StandardCharsets.UTF_8);
final byte[] diagnostics = new byte[0];
final CacheEntry entry = CacheEntry.builder()
        .output(path, Digest.of(output))
        .artifact(path, OutputKind.OTHER)
        .diagnosticsDigest(Digest.of(diagnostics))
        .build();
cache.put(key, CacheWrite.of(entry, Map.of(
        Digest.of(output), output,
        Digest.of(diagnostics), diagnostics)));
if (cache.get(key) instanceof BuildCache.Hit hit) {
    final byte[] bytes = cache.blob(hit.entry().outputs().get(path));
    return bytes == null ? "missing" : new String(bytes, StandardCharsets.UTF_8);
}
return "miss";
