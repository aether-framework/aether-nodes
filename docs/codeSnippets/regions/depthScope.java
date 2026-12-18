final Budget budget = Budget.create(BudgetLimits.defaults().withMaxDepth(3));
int entered = 0;
try {
    for (int level = 0; level < 5; level++) {
        budget.enter();
        entered++;
    }
    return "entered " + entered;
} catch (final BudgetExceededException exceeded) {
    return exceeded.getMessage();
} finally {
    for (int index = 0; index < entered; index++) {
        budget.exit();
    }
}
