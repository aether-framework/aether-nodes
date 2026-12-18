try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
    final Future<Integer> other = executor.submit(() -> evaluator.get(PARSE_FILE, "b.cfg"));
    final int own = evaluator.get(PARSE_FILE, "a.cfg");
    return own + other.get();
}
