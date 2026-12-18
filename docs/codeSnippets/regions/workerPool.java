final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
try (WorkerPool pool = WorkerPool.builder(spec).maxWorkers(2).build()) {
    final IsolationResult<Integer> result = pool.submit(WordCount.class, "some input")
            .get(30, TimeUnit.SECONDS);
    if (result instanceof IsolationResult.Completed<Integer> completed) {
        return completed.value();
    }
    return -1;
}
