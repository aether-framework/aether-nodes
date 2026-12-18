final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.DEFAULTS.withCheckWindow(100))
        .budget(budget)
        .build();
try {
    while (true) {
        context.step();
    }
} catch (final StepLimitExceeded exceeded) {
    return exceeded.sharedBudget() + " " + Objects.requireNonNull(budget.exhaustion()).dimension();
}
