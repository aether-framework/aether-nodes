final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(2);
final EvaluationResult<Integer> result = Evaluations.run(limits, context -> {
    context.step();
    if (exhaust) {
        context.step(2);
    }
    return 42;
});
return switch (result) {
    case EvaluationResult.Completed<?> completed ->
            "value " + completed.value() + " after " + completed.stats().steps() + " step";
    case EvaluationResult.Aborted<?> aborted ->
            "aborted " + aborted.abort().kind() + " after " + aborted.stats().steps() + " step";
    case EvaluationResult.Failed<?> failed ->
            "failed " + failed.failure().getClass().getSimpleName();
    case EvaluationResult.Unresponsive<?> unresponsive ->
            "unresponsive " + unresponsive.reason();
};
