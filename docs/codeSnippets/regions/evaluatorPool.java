final ExecutionLimits defaults = ExecutionLimits.DEFAULTS.withMaxSteps(100);
final ExecutionLimits perRun = defaults.withMaxSteps(3);
try (Evaluator evaluator = Evaluator.builder()
        .limits(defaults)
        .maxThreads(2)
        .unresponsiveGrace(Duration.ofMillis(200))
        .build()) {
    final EvaluationResult<Integer> result = evaluator.run(
            context -> {
                context.step(exhaust ? 4 : 2);
                return 7;
            },
            Evaluator.Overrides.defaults().withLimits(perRun));
    try {
        return "value " + result.valueOrThrow();
    } catch (final EvaluationFailedException failed) {
        return failed.diagnostics().codeIds().toString();
    }
}
