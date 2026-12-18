final Phase<List<String>, List<Integer>> measure =
        Phase.forEach("measure", (context, input) -> input.length());
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    final PipelineResult<List<Integer>> result = Pipeline.start(measure).run(
            List.of("a", "bbb", "cc"), RunOptions.defaults().withExecutor(executor));
    return result.status() + ":" + result.output();
}
