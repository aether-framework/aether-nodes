final Duration deadline = evaluationDeadline(context.budget().remainingNanos(), context.deadline());
final IsolationBudget budget = context.isolationBudget();
final ExecutionLimits limits = ExecutionLimits.RESTRICTIVE
        .withMaxSteps(budget.steps())
        .withMaxCallDepth(Math.min(budget.callDepth(), ExecutionLimits.MAX_CALL_DEPTH))
        .withMaxAllocationUnits(budget.allocationUnits())
        .withMaxOutputChars(budget.outputChars())
        .withDeadline(deadline);
final CapabilitySet capabilities = CapabilitySet.builder()
        .grant(GuestOutput.class, GuestOutput.to(context.log()))
        .build();
final EvaluationResult<Map<String, Object>> result;
try (Evaluator evaluator = Evaluator.builder()
        .callerThread()
        .limits(limits)
        .capabilities(capabilities)
        .rootName("<script>")
        .build()) {
    result = evaluator.run(
            program::execute,
            Evaluator.Overrides.defaults().withCancellation(context.cancellation()));
}
