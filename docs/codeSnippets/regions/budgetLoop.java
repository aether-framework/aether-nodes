final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1_000));
int iterations = 0;
try {
    while (true) {
        budget.step();
        iterations++;
    }
} catch (final BudgetExceededException exceeded) {
    return iterations + ": " + exceeded.getMessage();
}
