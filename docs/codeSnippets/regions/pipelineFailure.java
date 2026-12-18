final PipelineResult<Integer> result = Pipeline
        .<String, Integer>start("parse", (context, input) -> Integer.parseInt(input))
        .run("42");
final String summary = switch (result.status()) {
    case COMPLETED -> "value=" + result.output();
    case STOPPED_ON_ERRORS, ABORTED, FAILED -> "stopped=" + result.stoppedAt();
    case CANCELLED -> "cancelled=" + result.stoppedAt();
};
try {
    result.outputOrThrow();
} catch (final PipelineException exception) {
    return summary + ":" + exception.result().status();
}
return summary;
