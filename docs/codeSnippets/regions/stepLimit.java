final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.DEFAULTS.withMaxSteps(1_000))
        .build();
try {
    while (true) {
        context.step();
    }
} catch (final StepLimitExceeded exceeded) {
    return exceeded.kind() + " after " + context.stepsUsed() + " steps";
}
