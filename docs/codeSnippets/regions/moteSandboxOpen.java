public MoteSandbox(@NotNull final ExecutionLimits limits) {
    Objects.requireNonNull(limits, "limits");
    this.evaluator = Evaluator.builder()
            .limits(limits)
            .rootName("<script>")
            .maxThreads(2)
            .build();
}
