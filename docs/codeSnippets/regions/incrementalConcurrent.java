final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().executor(executor).build()) {
    engine.update(writer -> {
        writer.set(TEXT, "a.cfg", "abc");
        writer.set(TEXT, "b.cfg", "de");
    });
    try (Snapshot snapshot = engine.snapshot()) {
        final Future<Integer> other = executor.submit(() -> snapshot.get(LENGTH, "b.cfg"));
        return snapshot.get(TOTAL_LENGTH, List.of("a.cfg", "b.cfg")) + other.get(2L, TimeUnit.SECONDS);
    }
} finally {
    executor.shutdown();
    try {
        if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
            executor.shutdownNow();
            if (!executor.awaitTermination(2L, TimeUnit.SECONDS)) {
                throw new IllegalStateException("the concurrent example executor did not stop");
            }
        }
    } catch (final InterruptedException failure) {
        executor.shutdownNow();
        Thread.currentThread().interrupt();
        throw failure;
    }
}
