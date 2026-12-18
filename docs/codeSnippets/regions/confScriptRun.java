@NotNull
@Blocking
public static EvaluationResult<Map<String, Object>> run(@NotNull final Program program,
        @NotNull final ExecutionLimits limits,
        @NotNull final CapabilitySet capabilities,
        @NotNull final Cancellation cancellation) {
    Objects.requireNonNull(program, "program");
    Objects.requireNonNull(limits, "limits");
    Objects.requireNonNull(capabilities, "capabilities");
    Objects.requireNonNull(cancellation, "cancellation");
    try (Evaluator evaluator = Evaluator.builder()
            .limits(limits)
            .capabilities(capabilities)
            .rootName("<script>")
            .build()) {
        return evaluator.run(
                program::execute,
                Evaluator.Overrides.defaults().withCancellation(cancellation));
    }
}
