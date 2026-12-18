final Budget pool = Budget.create(BudgetLimits.defaults().withMaxSteps(10_000));
final boolean first = pool.tryChargeSteps(4_096);
final boolean second = pool.tryChargeSteps(8_192);
final BudgetExceededException exhausted = pool.exhaust(BudgetDimension.STEPS);
final BudgetExceededException observed;
try {
    pool.check();
    throw new AssertionError("exhausted budget returned normally");
} catch (final BudgetExceededException thrown) {
    observed = thrown;
}
return new boolean[]{first, second, observed == exhausted};
