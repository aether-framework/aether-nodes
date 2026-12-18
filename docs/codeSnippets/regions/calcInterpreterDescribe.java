@NotNull
public static String describe(@NotNull final EvaluationResult<Long> result) {
    Objects.requireNonNull(result, "result");
    return switch (result) {
        case EvaluationResult.Completed<Long> completed -> Long.toString(completed.value());
        case EvaluationResult.Aborted<Long> aborted -> aborted.abort().getMessage();
        case EvaluationResult.Failed<Long> failed ->
                "failed: " + failed.failure().getClass().getSimpleName();
        case EvaluationResult.Unresponsive<Long> _ -> "stuck";
    };
}
