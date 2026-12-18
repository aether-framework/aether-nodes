final ControlException exception =
        new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
final AbortReason reason = AbortReason.of(exception);
return switch (reason) {
    case AbortReason.Cancelled ignored -> "cancelled";
    case AbortReason.LimitExceeded limit -> limit.limit() + ": " + limit.maximum();
};
